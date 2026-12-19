import { useState } from 'react';
import { humanError } from '../lib/supabase.js';
import { newInvite, savedInvite } from '../lib/vault.js';
import { useApp } from './ui.jsx';

/** Код приглашения. Секретная часть хранится только на этом устройстве. */
export default function InviteBox() {
  const { couple, keys, toast, reloadProfiles } = useApp();
  const [busy, setBusy] = useState(false);
  const full = savedInvite(couple?.invite_code);

  async function make() {
    setBusy(true);
    try {
      await newInvite(keys);
      await reloadProfiles();
    } catch (e) {
      toast(humanError(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function share() {
    const text = `Присоединяйся ко мне в GoodMood 💞 Код: ${full}`;
    if (navigator.share) navigator.share({ text }).catch(() => {});
    else { await navigator.clipboard?.writeText(full); toast('Код скопирован'); }
  }

  if (!full) {
    return (
      <>
        <p>Ждём партнёра 💌 Создай код приглашения и отправь его.</p>
        <button className="btn small primary" onClick={make} disabled={busy}>Создать код</button>
      </>
    );
  }
  return (
    <>
      <p>Ждём партнёра 💌 Отправь этот код (он одноразовый):</p>
      <div className="invite-code long">{full}</div>
      <div className="btn-row">
        <button className="btn small primary" onClick={share}>Отправить</button>
        <button className="btn small" onClick={make} disabled={busy}>Новый код</button>
      </div>
      <p className="hint">После того как партнёр войдёт, удали сообщение с кодом из переписки.</p>
    </>
  );
}
