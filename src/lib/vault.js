/**
 * Ключи пользователя и всё, что с ними связано: вход, регистрация,
 * разблокировка, пара, восстановление через партнёра.
 * Мастер-ключ хранится только в IndexedDB этого браузера (неизвлекаемый CryptoKey).
 */
import { supabase } from './supabase.js';
import { clearCache } from './sync.js';
import {
  b64url, deriveFromPassword, formatInvite, importAes, makeInvite, makeRecovery, openBytes, openEscrow,
  openInvite, parseInvite, randomBytes, recoveryParts, seal, sealEscrow, usernameError, usernameToEmail,
} from './crypto.js';

// ---------- Хранилище мастер-ключа на устройстве ----------

const DB = 'goodmood-keys';
function idb(mode, fn) {
  return new Promise((resolve, reject) => {
    const open = indexedDB.open(DB, 1);
    open.onupgradeneeded = () => open.result.createObjectStore('keys');
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const tx = open.result.transaction('keys', mode);
      const req = fn(tx.objectStore('keys'));
      tx.oncomplete = () => { resolve(req?.result); open.result.close(); };
      tx.onerror = () => reject(tx.error);
    };
  });
}
export const loadMaster = (userId) => idb('readonly', (s) => s.get(userId)).catch(() => null);
const saveMaster = async (userId, masterRaw) => {
  const key = await importAes(masterRaw, false); // неизвлекаемый: даже скрипт на странице не прочитает байты
  await idb('readwrite', (s) => s.put(key, userId));
  return key;
};
export const forgetKeys = () => Promise.all([idb('readwrite', (s) => s.clear()).catch(() => {}), clearCache()]);

// ---------- Вход / регистрация ----------

export async function signUp(username, password, name) {
  const err = usernameError(username);
  if (err) throw new Error(err);
  const { authPassword, masterRaw } = await deriveFromPassword(username, password);
  const { data, error } = await supabase.auth.signUp({
    email: usernameToEmail(username), password: authPassword, options: { data: { name: name.trim() } },
  });
  if (error) throw error;
  if (!data.session) {
    throw new Error('В Supabase включено подтверждение email. Выключи его: Authentication → Providers → Email → Confirm email');
  }
  await saveMaster(data.user.id, masterRaw);
}

export async function signIn(username, password) {
  const err = usernameError(username);
  if (err) throw new Error(err);
  const { authPassword, masterRaw } = await deriveFromPassword(username, password);
  const { data, error } = await supabase.auth.signInWithPassword({ email: usernameToEmail(username), password: authPassword });
  if (error) throw error;
  await saveMaster(data.user.id, masterRaw);
}

/** Сессия есть, а ключа на устройстве нет (очистили данные сайта) */
export async function unlock(userId, username, password) {
  const { masterRaw } = await deriveFromPassword(username, password);
  const { data: p, error } = await supabase.from('profiles').select('wrapped_personal_key').eq('id', userId).single();
  if (error) throw error;
  if (p.wrapped_personal_key) {
    try { await openBytes(masterRaw, p.wrapped_personal_key); } catch { throw new Error('Неверный пароль'); }
  }
  await saveMaster(userId, masterRaw);
}

// ---------- Ключи из профиля ----------

async function archiveKeys(master, archive) {
  if (!archive) return [];
  try { return JSON.parse(new TextDecoder().decode(await openBytes(master, archive))).map((k) => Uint8Array.from(atob(k), (c) => c.charCodeAt(0))); }
  catch { return []; }
}

/** Получить ключи; при необходимости создать личный ключ и резервную копию */
export async function loadKeys(profile, master) {
  let personalRaw;
  if (profile.wrapped_personal_key) {
    personalRaw = await openBytes(master, profile.wrapped_personal_key);
  } else {
    personalRaw = randomBytes(32);
    const { error } = await supabase.from('profiles').update({ wrapped_personal_key: await seal(master, personalRaw) }).eq('id', profile.id);
    if (error) throw error;
  }
  const coupleRaw = profile.wrapped_couple_key ? await openBytes(master, profile.wrapped_couple_key) : null;
  if (coupleRaw) {
    // Резервная копия личного ключа для восстановления через партнёра
    const { data } = await supabase.from('key_escrow').select('user_id').eq('user_id', profile.id).maybeSingle();
    if (!data) await supabase.from('key_escrow').upsert({ blob: await sealEscrow(coupleRaw, personalRaw) });
  }
  const old = await archiveKeys(master, profile.wrapped_key_archive);
  return {
    master,
    personalRaw,
    coupleRaw,
    personal: await importAes(personalRaw),
    couple: coupleRaw ? await importAes(coupleRaw) : null,
    archive: await Promise.all(old.map((k) => importAes(k))),
  };
}

// ---------- Пара ----------

const INVITES = 'gm-invites';
const invites = () => JSON.parse(localStorage.getItem(INVITES) || '{}');
export const savedInvite = (code) => (code ? invites()[code] ?? null : null);
const rememberInvite = (code, secret) => localStorage.setItem(INVITES, JSON.stringify({ [code]: formatInvite(code, secret) }));

export async function createCouple(keys) {
  const coupleRaw = randomBytes(32);
  const { secret, inviteKeyEnc } = await makeInvite(coupleRaw);
  const { data: code, error } = await supabase.rpc('create_couple', {
    invite_key_enc: inviteKeyEnc, wrapped_key: await seal(keys.master, coupleRaw),
  });
  if (error) throw error;
  rememberInvite(code, secret);
}

export async function newInvite(keys) {
  const { secret, inviteKeyEnc } = await makeInvite(keys.coupleRaw);
  const { data: code, error } = await supabase.rpc('set_invite', { invite_key_enc: inviteKeyEnc });
  if (error) throw error;
  rememberInvite(code, secret);
}

export async function joinCouple(keys, text) {
  const parsed = parseInvite(text);
  if (!parsed) throw new Error('Код должен состоять из 22 символов, например ABC234-ABCD-EFGH-JKLM-NPQR');
  const { data: enc, error } = await supabase.rpc('peek_invite', { code: parsed.code });
  if (error) throw error;
  if (!enc) throw new Error('Код не найден или уже использован');
  let coupleRaw;
  try { coupleRaw = await openInvite(parsed.secret, enc); } catch { throw new Error('Неверный код приглашения'); }
  const { error: e2 } = await supabase.rpc('join_couple', { code: parsed.code, wrapped_key: await seal(keys.master, coupleRaw) });
  if (e2) throw e2;
}

export async function leaveCouple(keys, profile) {
  if (keys.coupleRaw) {
    // Сохраняем старый ключ пары в архив, чтобы своя история оставалась читаемой
    const old = await archiveKeys(keys.master, profile.wrapped_key_archive);
    const list = [...old, keys.coupleRaw].slice(-20).map((k) => btoa(String.fromCharCode(...k)));
    const { error } = await supabase.from('profiles')
      .update({ wrapped_key_archive: await seal(keys.master, JSON.stringify(list)) }).eq('id', profile.id);
    if (error) throw error;
  }
  const { error } = await supabase.rpc('leave_couple');
  if (error) throw error;
}

// ---------- Восстановление через партнёра ----------

/** Партнёр: создать одноразовый код восстановления (30 минут) */
export async function helpPartnerRecover(keys) {
  if (!keys.coupleRaw) throw new Error('Нет ключа пары');
  const r = await makeRecovery(keys.coupleRaw);
  const { error } = await supabase.rpc('start_partner_recovery', { token_hash: r.tokenHash, payload_enc: r.payload });
  if (error) throw error;
  return r.code;
}

/** Забывший пароль: логин + код от партнёра + новый пароль */
export async function recoverAccount(username, codeText, newPassword) {
  const err = usernameError(username);
  if (err) throw new Error(err);
  const parts = await recoveryParts(codeText);
  if (!parts) throw new Error('Код восстановления — 16 символов, например ABCD-EFGH-JKLM-NPQR');
  const { authPassword, masterRaw } = await deriveFromPassword(username, newPassword);
  const { data, error } = await supabase.rpc('recover_account', {
    login_email: usernameToEmail(username), auth_token: parts.authToken, new_password: authPassword,
  });
  if (error) throw error;
  const coupleRaw = await parts.openPayload(data.payload);
  const { data: s, error: e2 } = await supabase.auth.signInWithPassword({ email: usernameToEmail(username), password: authPassword });
  if (e2) throw e2;
  const patch = {};
  if (data.escrow) {
    patch.wrapped_personal_key = await seal(masterRaw, await openEscrow(coupleRaw, data.escrow));
  } else {
    patch.wrapped_personal_key = null; // копии не было — личные записи «Только мне» не восстановить
  }
  const { error: e3 } = await supabase.from('profiles').update(patch).eq('id', s.user.id);
  if (e3) throw e3;
  const { error: e4 } = await supabase.rpc('rewrap_couple_key', { wrapped_key: await seal(masterRaw, coupleRaw) });
  if (e4) throw e4;
  await saveMaster(s.user.id, masterRaw);
  return { personalRestored: Boolean(data.escrow) };
}

export { b64url };
