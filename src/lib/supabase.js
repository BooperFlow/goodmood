import { createClient } from '@supabase/supabase-js';

const url = import.meta.env.VITE_SUPABASE_URL;
const key = import.meta.env.VITE_SUPABASE_ANON_KEY;

export const configured = Boolean(url && key);

export const supabase = configured
  ? createClient(url, key, {
    auth: { persistSession: true, autoRefreshToken: true },
    // Не ждём сервер бесконечно: через 25 секунд — понятная ошибка
    global: { fetch: (input, init = {}) => fetch(input, { ...init, signal: init.signal ?? AbortSignal.timeout(25000) }) },
  })
  : null;

// Понятные сообщения вместо технических
export function humanError(e) {
  const msg = e?.message || String(e);
  const CONFIRM = 'В Supabase включено подтверждение почты. Выключи: Authentication → Sign In / Providers → Email → Confirm email → Save';
  if (/sending confirmation|confirmation email|not authorized|Email not confirmed/i.test(msg)) return CONFIRM;
  if (/email rate limit/i.test(msg)) return CONFIRM + ' (а пока Supabase временно ограничил регистрации — подожди час)';
  if (/TimeoutError|AbortError|signal timed out|aborted/i.test(msg)) return 'Сервер не отвечает. Проверь интернет и что проект Supabase не на паузе';
  if (/column .* does not exist|Could not find the .* (column|function|table)|schema cache/i.test(msg)) return 'База данных устарела: выполни в Supabase supabase/reset.sql, затем supabase/schema.sql';
  if (/Signups not allowed/i.test(msg)) return 'Регистрация выключена в Supabase (Authentication → Sign In / Providers → Allow new users to sign up)';
  if (/Invalid login credentials/i.test(msg)) return 'Неверный логин или пароль';
  if (/already registered|already exists/i.test(msg)) return 'Такой логин уже занят';
  if (/email.*invalid|invalid.*email/i.test(msg)) return 'Сервер отклонил логин. Проверь настройку VITE_LOGIN_DOMAIN (см. README)';
  if (/OperationError|decrypt/i.test(msg)) return 'Не удалось расшифровать: неверный ключ или код';
  if (/Password should be/i.test(msg)) return 'Пароль слишком короткий (минимум 6 символов)';
  if (/Failed to fetch|NetworkError/i.test(msg)) return 'Нет связи с сервером. Проверь интернет';
  if (/rate limit/i.test(msg)) return 'Слишком много попыток, подожди немного';
  return msg;
}
