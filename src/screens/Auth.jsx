import { useState } from 'react';
import { supabase, humanError } from '../lib/supabase.js';

export default function Auth() {
  const [mode, setMode] = useState('login'); // login | signup | reset
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setMsg(null);
    try {
      if (mode === 'login') {
        const { error } = await supabase.auth.signInWithPassword({ email, password });
        if (error) throw error;
      } else if (mode === 'signup') {
        const { data, error } = await supabase.auth.signUp({
          email, password, options: { data: { name: name.trim() }, emailRedirectTo: window.location.origin + import.meta.env.BASE_URL },
        });
        if (error) throw error;
        if (!data.session) setMsg({ ok: true, text: 'Готово! Подтверди email по ссылке из письма и войди.' });
      } else {
        const { error } = await supabase.auth.resetPasswordForEmail(email, {
          redirectTo: window.location.origin + import.meta.env.BASE_URL,
        });
        if (error) throw error;
        setMsg({ ok: true, text: 'Письмо со ссылкой для смены пароля отправлено.' });
      }
    } catch (err) {
      setMsg({ ok: false, text: humanError(err) });
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="auth">
      <div className="auth-logo">🌤️</div>
      <h1>GoodMood</h1>
      <p className="muted center">Дневник эмоций на двоих</p>
      <form onSubmit={submit} className="card form">
        {mode === 'signup' && (
          <label>Как тебя зовут
            <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={40} autoComplete="given-name" />
          </label>
        )}
        <label>Email
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="email" />
        </label>
        {mode !== 'reset' && (
          <label>Пароль
            <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required minLength={6}
              autoComplete={mode === 'signup' ? 'new-password' : 'current-password'} />
          </label>
        )}
        {msg && <p className={msg.ok ? 'ok-text' : 'error-text'}>{msg.text}</p>}
        <button className="btn primary" disabled={busy}>
          {busy ? '…' : mode === 'login' ? 'Войти' : mode === 'signup' ? 'Создать аккаунт' : 'Отправить письмо'}
        </button>
      </form>
      <div className="auth-links">
        {mode !== 'login' && <button className="link" onClick={() => setMode('login')}>У меня есть аккаунт</button>}
        {mode !== 'signup' && <button className="link" onClick={() => setMode('signup')}>Регистрация</button>}
        {mode === 'login' && <button className="link" onClick={() => setMode('reset')}>Забыли пароль?</button>}
      </div>
    </div>
  );
}

export function NewPassword({ onDone }) {
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    const { error } = await supabase.auth.updateUser({ password });
    setBusy(false);
    if (error) setErr(humanError(error));
    else onDone();
  }
  return (
    <div className="auth">
      <h1>Новый пароль</h1>
      <form onSubmit={submit} className="card form">
        <label>Пароль
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} minLength={6} required autoComplete="new-password" />
        </label>
        {err && <p className="error-text">{err}</p>}
        <button className="btn primary" disabled={busy}>Сохранить</button>
      </form>
    </div>
  );
}
