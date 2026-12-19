import { useState } from 'react';
import { supabase, humanError } from '../lib/supabase.js';

export default function Pairing({ onPaired, onLogout }) {
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);

  async function create() {
    setBusy(true);
    setErr(null);
    const { error } = await supabase.rpc('create_couple');
    setBusy(false);
    if (error) setErr(humanError(error));
    else onPaired();
  }

  async function join(e) {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    const { error } = await supabase.rpc('join_couple', { code });
    setBusy(false);
    if (error) setErr(humanError(error));
    else onPaired();
  }

  return (
    <div className="auth">
      <div className="auth-logo">💞</div>
      <h1>Соединим дневники</h1>
      <p className="muted center">Один из вас создаёт пару и отправляет код, второй вводит его.</p>
      <div className="card form">
        <button className="btn primary" onClick={create} disabled={busy}>Создать пару и получить код</button>
      </div>
      <p className="muted center">или</p>
      <form className="card form" onSubmit={join}>
        <label>Код приглашения
          <input value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} maxLength={6}
            placeholder="ABC234" className="code-input" required autoCapitalize="characters" />
        </label>
        <button className="btn" disabled={busy || code.trim().length < 6}>Присоединиться</button>
      </form>
      {err && <p className="error-text center">{err}</p>}
      <button className="link" onClick={onLogout}>Выйти из аккаунта</button>
    </div>
  );
}
