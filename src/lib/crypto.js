/**
 * Сквозное шифрование GoodMood. Та же схема реализована на Android
 * (android/.../data/Crypto.kt) — менять только синхронно, см. docs/CRYPTO.md.
 *
 *  base      = PBKDF2-SHA256(пароль, "goodmood/v1/" + логин, 600 000, 32 байта)
 *  auth      = HKDF(base, "goodmood/auth")  → пароль для входа в Supabase
 *  master    = HKDF(base, "goodmood/enc")   → ключ шифрования (на сервер НЕ уходит)
 *  seal(k,m) = "v1." + base64url(iv(12) ‖ AES-256-GCM(k, m))
 */

const enc = new TextEncoder();
const dec = new TextDecoder();
const subtle = globalThis.crypto.subtle;
const ZERO_SALT = new Uint8Array(32);
export const PBKDF2_ITERATIONS = 600_000;
const ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
export const LOGIN_DOMAIN = (typeof import.meta !== 'undefined' && import.meta.env?.VITE_LOGIN_DOMAIN) || 'users.goodmood.invalid';

// ---------- base64url / hex ----------

export function b64url(bytes) {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
export function unb64url(str) {
  const b64 = str.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (str.length % 4)) % 4);
  return Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
}
const hex = (bytes) => [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('');

// ---------- Логин ----------

export const normalizeUsername = (u) => u.trim().normalize('NFC').toLowerCase();

export function usernameError(u) {
  const n = normalizeUsername(u);
  const bytes = enc.encode(n).length;
  if (bytes < 3) return 'Логин слишком короткий (минимум 3 символа)';
  if (bytes > 32) return 'Логин слишком длинный';
  if (/[\s@]/.test(n)) return 'В логине не должно быть пробелов и @';
  return null;
}

/** Логин → технический email для Supabase (почта не нужна и не используется) */
export const usernameToEmail = (u) => `${hex(enc.encode(normalizeUsername(u)))}@${LOGIN_DOMAIN}`;

export function emailToUsername(email) {
  const h = (email || '').split('@')[0];
  if (!/^([0-9a-f]{2})+$/.test(h)) return email;
  return dec.decode(Uint8Array.from(h.match(/../g).map((x) => parseInt(x, 16))));
}

// ---------- Примитивы ----------

async function hkdf(ikm, info) {
  const key = await subtle.importKey('raw', ikm, 'HKDF', false, ['deriveBits']);
  const bits = await subtle.deriveBits({ name: 'HKDF', hash: 'SHA-256', salt: ZERO_SALT, info: enc.encode(info) }, key, 256);
  return new Uint8Array(bits);
}

export const importAes = (raw, extractable = false) =>
  subtle.importKey('raw', raw, { name: 'AES-GCM' }, extractable, ['encrypt', 'decrypt']);

export const randomBytes = (n = 32) => globalThis.crypto.getRandomValues(new Uint8Array(n));

/** Зашифровать байты или строку */
export async function seal(key, data) {
  const k = key instanceof Uint8Array ? await importAes(key) : key;
  const iv = randomBytes(12);
  const bytes = typeof data === 'string' ? enc.encode(data) : data;
  const ct = new Uint8Array(await subtle.encrypt({ name: 'AES-GCM', iv }, k, bytes));
  const out = new Uint8Array(12 + ct.length);
  out.set(iv);
  out.set(ct, 12);
  return 'v1.' + b64url(out);
}

/** Расшифровать в байты (бросает ошибку при неверном ключе или подмене) */
export async function openBytes(key, sealed) {
  if (typeof sealed !== 'string' || !sealed.startsWith('v1.')) throw new Error('Неизвестный формат шифротекста');
  const k = key instanceof Uint8Array ? await importAes(key) : key;
  const raw = unb64url(sealed.slice(3));
  return new Uint8Array(await subtle.decrypt({ name: 'AES-GCM', iv: raw.slice(0, 12) }, k, raw.slice(12)));
}
export const openText = async (key, sealed) => dec.decode(await openBytes(key, sealed));

// ---------- Ключи из пароля ----------

export async function deriveFromPassword(username, password) {
  const pwKey = await subtle.importKey('raw', enc.encode(password.normalize('NFC')), 'PBKDF2', false, ['deriveBits']);
  const base = new Uint8Array(await subtle.deriveBits(
    { name: 'PBKDF2', hash: 'SHA-256', salt: enc.encode('goodmood/v1/' + normalizeUsername(username)), iterations: PBKDF2_ITERATIONS },
    pwKey, 256,
  ));
  const [auth, master] = await Promise.all([hkdf(base, 'goodmood/auth'), hkdf(base, 'goodmood/enc')]);
  return { authPassword: b64url(auth), masterRaw: master };
}

// ---------- Коды (приглашение, восстановление) ----------

export function randomCode(len = 16) {
  let out = '';
  while (out.length < len) {
    for (const b of randomBytes(len * 2)) {
      if (b < 248 && out.length < len) out += ALPHABET[b % 31]; // без смещения: 248 = 8·31
    }
  }
  return out;
}
const groups = (s) => s.match(/.{1,4}/g).join('-');
export const cleanCode = (s) => s.toUpperCase().replace(/[^A-Z0-9]/g, '');

/** Приглашение: 6 символов для сервера + 16 секретных (сервер их не видит) */
export async function makeInvite(coupleRaw) {
  const secret = randomCode(16);
  const inviteKeyEnc = await seal(await hkdf(enc.encode(secret), 'goodmood/invite'), coupleRaw);
  return { secret, inviteKeyEnc };
}
export const formatInvite = (code, secret) => `${code}-${groups(secret)}`;
export function parseInvite(text) {
  const c = cleanCode(text);
  if (c.length !== 22) return null;
  return { code: c.slice(0, 6), secret: c.slice(6) };
}
export async function openInvite(secret, inviteKeyEnc) {
  return openBytes(await hkdf(enc.encode(secret), 'goodmood/invite'), inviteKeyEnc);
}

/** Восстановление через партнёра */
export async function makeRecovery(coupleRaw) {
  const secret = randomCode(16);
  const authToken = b64url(await hkdf(enc.encode(secret), 'goodmood/recovery-auth'));
  const tokenHash = hex(new Uint8Array(await subtle.digest('SHA-256', enc.encode(authToken))));
  const payload = await seal(await hkdf(enc.encode(secret), 'goodmood/recovery-key'), coupleRaw);
  return { code: groups(secret), tokenHash, payload };
}
export async function recoveryParts(codeText) {
  const secret = cleanCode(codeText);
  if (secret.length !== 16) return null;
  return {
    authToken: b64url(await hkdf(enc.encode(secret), 'goodmood/recovery-auth')),
    openPayload: async (payload) => openBytes(await hkdf(enc.encode(secret), 'goodmood/recovery-key'), payload),
  };
}

/** Резервная копия личного ключа под ключом пары (её видит только владелец) */
export const sealEscrow = async (coupleRaw, personalRaw) => seal(await hkdf(coupleRaw, 'goodmood/escrow'), personalRaw);
export const openEscrow = async (coupleRaw, blob) => openBytes(await hkdf(coupleRaw, 'goodmood/escrow'), blob);
