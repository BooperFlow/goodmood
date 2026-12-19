import { createClient } from '@supabase/supabase-js';

const url = import.meta.env.VITE_SUPABASE_URL;
const key = import.meta.env.VITE_SUPABASE_ANON_KEY;

export const configured = Boolean(url && key);

export const supabase = configured
  ? createClient(url, key, { auth: { persistSession: true, autoRefreshToken: true } })
  : null;

// Понятные сообщения вместо технических
export function humanError(e) {
  const msg = e?.message || String(e);
  if (/Invalid login credentials/i.test(msg)) return 'Неверный email или пароль';
  if (/already registered/i.test(msg)) return 'Этот email уже зарегистрирован';
  if (/Password should be/i.test(msg)) return 'Пароль слишком короткий (минимум 6 символов)';
  if (/Email not confirmed/i.test(msg)) return 'Подтверди email: письмо уже в почте';
  if (/Failed to fetch|NetworkError/i.test(msg)) return 'Нет связи с сервером. Проверь интернет';
  if (/rate limit/i.test(msg)) return 'Слишком много попыток, подожди немного';
  return msg;
}
