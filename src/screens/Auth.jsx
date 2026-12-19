import { useState } from 'react';
import { humanError } from '../lib/supabase.js';
import { emailToUsername } from '../lib/crypto.js';
import { recoverAccount, signIn, signUp, unlock } from '../lib/vault.js';

function Field({ label, ...props }) {
  return <label>{label}<input {...props} /></label>;
}

export default function Auth() {
  const [mode, setMode] = useState('login'); // login | signup | recover
  const [f, setF] = useState({ name: '', username: '', password: '', password2: '', code: '' });
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const go = (m) => { setMode(m); setMsg(null); };

  async function submit(e) {
    e.preventDefault();
    if (mode !== 'login' && f.password !== f.password2) { setMsg({ ok: false, text: 'Пароли не совпадают' }); return; }
    setBusy(true);
    setMsg(null);
    try {
      if (mode === 'login') await signIn(f.username, f.password);
      else if (mode === 'signup') await signUp(f.username, f.password, f.name);
      else {
        const r = await recoverAccount(f.username, f.code, f.password);
        if (!r.personalRestored) alert('Доступ восстановлен. Записи «Только мне» восстановить не удалось: резервной копии ключа не было.');
      }
    } catch (err) {
      setMsg({ ok: false, text: humanError(err) });
      setBusy(false);
    }
  }

  const pwOk = f.password.length >= 8;
  return (
    <div className="auth">
      <div className="auth-logo">🌤️</div>
      <h1>GoodMood</h1>
      <p className="muted center">Дневник эмоций на двоих</p>
      <form onSubmit={submit} className="card form">
        {mode === 'recover' && (
          <p className="hint">Попроси партнёра: «Ещё → Помочь партнёру восстановить доступ». Он получит код на 30 минут.</p>
        )}
        {mode === 'signup' && <Field label="Как тебя зовут" value={f.name} onChange={set('name')} required maxLength={40} />}
        <Field label="Логин" value={f.username} onChange={set('username')} required autoComplete="username"
          autoCapitalize="none" autoCorrect="off" spellCheck={false} />
        {mode === 'recover' && (
          <Field label="Код от партнёра" value={f.code} onChange={set('code')} required placeholder="ABCD-EFGH-JKLM-NPQR"
            autoCapitalize="characters" className="code-input small" />
        )}
        <Field label={mode === 'recover' ? 'Новый пароль' : 'Пароль'} type="password" value={f.password} onChange={set('password')}
          required minLength={mode === 'login' ? 1 : 8} autoComplete={mode === 'login' ? 'current-password' : 'new-password'} />
        {mode !== 'login' && (
          <Field label="Пароль ещё раз" type="password" value={f.password2} onChange={set('password2')} required autoComplete="new-password" />
        )}
        {mode === 'signup' && (
          <p className="hint">
            🔐 Записи шифруются твоим паролем прямо на устройстве. Сервер их прочитать не может.
            Если забудешь пароль, доступ можно вернуть только с помощью партнёра. Сохрани пароль в надёжном месте.
          </p>
        )}
        {msg && <p className={msg.ok ? 'ok-text' : 'error-text'}>{msg.text}</p>}
        <button className="btn primary" disabled={busy || (mode !== 'login' && !pwOk)}>
          {busy ? 'Минутку…' : mode === 'login' ? 'Войти' : mode === 'signup' ? 'Создать аккаунт' : 'Восстановить доступ'}
        </button>
        {mode !== 'login' && !pwOk && f.password && <p className="hint">Пароль — минимум 8 символов</p>}
      </form>
      <div className="auth-links">
        {mode !== 'login' && <button className="link" onClick={() => go('login')}>У меня есть аккаунт</button>}
        {mode !== 'signup' && <button className="link" onClick={() => go('signup')}>Регистрация</button>}
        {mode === 'login' && <button className="link" onClick={() => go('recover')}>Забыл пароль</button>}
      </div>
    </div>
  );
}

/** Сессия есть, а ключа на устройстве нет — просим пароль ещё раз */
export function Unlock({ user, onDone, onLogout }) {
  const username = emailToUsername(user.email);
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    try {
      await unlock(user.id, username, password);
      onDone();
    } catch (x) {
      setErr(humanError(x));
      setBusy(false);
    }
  }
  return (
    <div className="auth">
      <div className="auth-logo">🔐</div>
      <h1>Разблокировать</h1>
      <p className="muted center">Введи пароль, чтобы расшифровать дневник на этом устройстве</p>
      <form onSubmit={submit} className="card form">
        <p><b>{username}</b></p>
        <label>Пароль<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" /></label>
        {err && <p className="error-text">{err}</p>}
        <button className="btn primary" disabled={busy}>{busy ? 'Минутку…' : 'Разблокировать'}</button>
      </form>
      <button className="link" onClick={onLogout}>Выйти</button>
    </div>
  );
}
