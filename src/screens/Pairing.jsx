import { useState } from 'react';
import { humanError } from '../lib/supabase.js';
import { createCouple, joinCouple } from '../lib/vault.js';

export default function Pairing({ keys, onPaired, onLogout }) {
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);

  async function run(fn) {
    setBusy(true);
    setErr(null);
    try {
      await fn();
      onPaired();
    } catch (e) {
      setErr(humanError(e));
      setBusy(false);
    }
  }

  return (
    <div className="auth">
      <div className="auth-logo">💞</div>
      <h1>Соединим дневники</h1>
      <p className="muted center">Один из вас создаёт пару и отправляет код, второй вводит его.</p>
      <div className="card form">
        <button className="btn primary" onClick={() => run(() => createCouple(keys))} disabled={busy}>
          Создать пару и получить код
        </button>
      </div>
      <p className="muted center">или</p>
      <form className="card form" onSubmit={(e) => { e.preventDefault(); run(() => joinCouple(keys, code)); }}>
        <label>Код приглашения
          <input value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} placeholder="ABC234-ABCD-EFGH-JKLM-NPQR"
            className="code-input small" required autoCapitalize="characters" autoCorrect="off" spellCheck={false} />
        </label>
        <button className="btn" disabled={busy || code.replace(/[^A-Z0-9]/gi, '').length < 22}>Присоединиться</button>
      </form>
      {err && <p className="error-text center">{err}</p>}
      <button className="link" onClick={onLogout}>Выйти из аккаунта</button>
    </div>
  );
}
