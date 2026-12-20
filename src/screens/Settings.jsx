import { useEffect, useState } from 'react';
import { PROFILE_COLORS, VISIBILITY } from '../lib/constants.js';
import { updateProfile } from '../lib/data.js';
import { currentSubscription, disablePush, enablePush, pushSupport } from '../lib/push.js';
import { humanError } from '../lib/supabase.js';
import { emailToUsername } from '../lib/crypto.js';
import { helpPartnerRecover, leaveCouple } from '../lib/vault.js';
import { setTheme } from '../lib/theme.js';
import InviteBox from '../components/InviteBox.jsx';
import { backupFileName, makeBackup, restoreBackup } from '../lib/backup.js';
import { Segmented, useApp } from '../components/ui.jsx';
import { SamsungImport } from './Sleep.jsx';

function Toggle({ label, hint, checked, onChange, disabled }) {
  return (
    <label className="toggle-row">
      <span>{label}{hint && <small>{hint}</small>}</span>
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} disabled={disabled} />
    </label>
  );
}

function download(name, text, type) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([text], { type }));
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

export default function Settings() {
  const { user, profile, partner, entries, answers, toast, reloadProfiles, showAgreement, appVersion, keys, logout } = useApp();
  const [theme, setThemeState] = useState(() => localStorage.getItem('gm-theme') || 'system');
  const [recoveryCode, setRecoveryCode] = useState(null);
  const [name, setName] = useState(profile.name);
  const [pushOn, setPushOn] = useState(false);
  const [pushBusy, setPushBusy] = useState(false);
  const support = pushSupport();

  useEffect(() => { currentSubscription().then((s) => setPushOn(Boolean(s))).catch(() => {}); }, []);

  async function patch(p) {
    try {
      await updateProfile(user.id, p);
      await reloadProfiles();
    } catch (e) {
      toast(humanError(e), 'error');
    }
  }

  async function togglePush(on) {
    setPushBusy(true);
    try {
      if (on) await enablePush(); else await disablePush();
      setPushOn(on);
      toast(on ? 'Уведомления включены на этом устройстве' : 'Уведомления выключены');
    } catch (e) {
      toast(humanError(e), 'error');
    } finally {
      setPushBusy(false);
    }
  }

  async function leave() {
    if (!confirm(`Выйти из пары? Вы перестанете видеть записи друг друга. Твои записи останутся у тебя.`)) return;
    if (!confirm('Точно?')) return;
    try {
      await leaveCouple(keys, profile);
      reloadProfiles();
    } catch (e) {
      toast(humanError(e), 'error');
    }
  }

  async function signOut() {
    try { await disablePush(); } catch { /* ignore */ }
    await logout();
  }

  async function helpRecover() {
    if (!confirm(`Создать код восстановления для ${partner?.name || 'партнёра'}? Делай это, только если партнёр сам попросил: лично или по телефону.`)) return;
    try {
      setRecoveryCode(await helpPartnerRecover(keys));
    } catch (e) {
      toast(humanError(e), 'error');
    }
  }

  const scope = `${profile.couple_id}:${partner?.id ?? ''}`;

  async function backup(shareIt) {
    try {
      const text = await makeBackup(user.id, scope);
      const file = new File([text], backupFileName(), { type: 'application/json' });
      if (shareIt && navigator.canShare?.({ files: [file] })) {
        await navigator.share({ files: [file], text: 'Резервная копия GoodMood (зашифрована)' });
      } else {
        download(file.name, text, 'application/json');
      }
    } catch (e) {
      if (e?.name !== 'AbortError') toast(humanError(e), 'error');
    }
  }

  async function restore(e) {
    const f = e.target.files?.[0];
    e.target.value = '';
    if (!f) return;
    try {
      const r = await restoreBackup(user.id, await f.text());
      const n = r.entries + r.answers;
      toast(n ? `Восстановлено: записей ${r.entries}, ответов ${r.answers}` : 'Всё уже на месте, восстанавливать нечего');
      reloadProfiles();
    } catch (err) {
      toast(humanError(err), 'error');
    }
  }

  function exportJson() {
    const mine = entries.filter((e) => e.user_id === user.id).map(({ reactions, ...e }) => e);
    const myAnswers = answers.filter((a) => a.user_id === user.id);
    download(`goodmood-${new Date().toISOString().slice(0, 10)}.json`,
      JSON.stringify({ exported_at: new Date().toISOString(), entries: mine, answers: myAnswers }, null, 2), 'application/json');
  }

  function exportCsv() {
    const esc = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`;
    const rows = [['day', 'time', 'mood', 'visibility', 'emotions', 'tags', 'intensity', 'sleep_hours', 'note']];
    for (const e of entries.filter((x) => x.user_id === user.id)) {
      const d = e.details ?? {};
      rows.push([e.day, e.created_at, e.mood, e.visibility, (d.emotions ?? []).join('; '), (d.tags ?? []).join('; '),
        d.intensity, d.sleep_hours, d.note]);
    }
    download('goodmood.csv', '\ufeff' + rows.map((r) => r.map(esc).join(',')).join('\n'), 'text/csv');
  }

  return (
    <div className="screen">
      <header className="screen-head"><h1>Настройки</h1></header>

      <section className="card form">
        <h2>Профиль</h2>
        <label>Имя
          <input value={name} maxLength={40} onChange={(e) => setName(e.target.value)}
            onBlur={() => name.trim() !== profile.name && patch({ name: name.trim() })} />
        </label>
        <div>
          <span className="label-row">Мой цвет</span>
          <div className="color-row">
            {PROFILE_COLORS.map((c) => (
              <button key={c} className={`color-swatch ${profile.color === c ? 'active' : ''}`} style={{ background: c }}
                onClick={() => patch({ color: c })} aria-label={c} />
            ))}
          </div>
        </div>
        <label>Видимость новых записей по умолчанию
          <select value={profile.default_visibility} onChange={(e) => patch({ default_visibility: e.target.value })}>
            {VISIBILITY.map((v) => <option key={v.k} value={v.k}>{v.icon} {v.label}</option>)}
          </select>
        </label>
        <p className="muted small">Логин: <b>{emailToUsername(user.email)}</b></p>
      </section>

      <section className="card form">
        <h2>Оформление</h2>
        <Segmented value={theme} onChange={(t) => { setTheme(t); setThemeState(t); }}
          options={[{ k: 'system', label: 'Как в системе' }, { k: 'light', label: '☀️ Светлая' }, { k: 'dark', label: '🌙 Тёмная' }]} />
      </section>

      <section className="card form">
        <h2>Уведомления</h2>
        {support.ok ? (
          <Toggle label="Пуш-уведомления на этом устройстве" checked={pushOn} onChange={togglePush} disabled={pushBusy} />
        ) : <p className="hint">{support.reason}</p>}
        <Toggle label="Сообщать партнёру, когда мне тяжело" hint="Если ставишь «Плохо» или «Очень плохо» (кроме записей «Только мне»)"
          checked={profile.share_low_alerts} onChange={(v) => patch({ share_low_alerts: v })} />
        <Toggle label="Когда партнёру тяжело" checked={profile.notify_partner_low} onChange={(v) => patch({ notify_partner_low: v })} />
        <Toggle label="Реакции на мои записи" checked={profile.notify_reactions} onChange={(v) => patch({ notify_reactions: v })} />
        <Toggle label="Любая новая запись партнёра" checked={profile.notify_entries} onChange={(v) => patch({ notify_entries: v })} />
        <Toggle label="Партнёр ответил на вопрос дня" checked={profile.notify_answers} onChange={(v) => patch({ notify_answers: v })} />
        <label className="toggle-row">
          <span>Напоминание отметить настроение<small>Придёт, только если в этот день ещё нет записи</small></span>
          <input type="time" value={profile.reminder_time ?? ''} onChange={(e) => patch({ reminder_time: e.target.value || null })} />
        </label>
      </section>

      <section className="card form">
        <h2>Пара</h2>
        {partner ? <p>Вы с <b>{partner.name || 'партнёром'}</b> ведёте дневник вместе 💞</p> : <InviteBox />}
        {partner && (
          recoveryCode ? (
            <div className="form">
              <p>Код восстановления для {partner.name || 'партнёра'}, действует 30 минут:</p>
              <div className="recovery-code">{recoveryCode}</div>
              <p className="hint">Продиктуй его лично или по телефону. Партнёр вводит его на экране входа → «Забыл пароль».</p>
            </div>
          ) : (
            <button className="btn ghost" onClick={helpRecover}>🛟 Помочь партнёру восстановить доступ</button>
          )
        )}
        <button className="btn ghost" onClick={showAgreement}>Наши договорённости</button>
        <button className="btn danger ghost" onClick={leave}>Выйти из пары</button>
      </section>

      <SamsungImport />

      <section className="card form">
        <h2>Резервная копия</h2>
        <p className="muted small">Файл зашифрован — его можно хранить где угодно и отправлять партнёру. Если твои записи пропадут с сервера, открой свою копию или копию партнёра: твои записи вернутся.</p>
        <div className="btn-row">
          <button className="btn" onClick={() => backup(false)}>Сохранить копию</button>
          <button className="btn" onClick={() => backup(true)}>Отправить партнёру</button>
          <label className="btn">Восстановить из копии<input type="file" accept="application/json,.json" hidden onChange={restore} /></label>
        </div>
      </section>

      <section className="card form">
        <h2>Мои данные</h2>
        <div className="btn-row">
          <button className="btn" onClick={exportJson}>Экспорт JSON</button>
          <button className="btn" onClick={exportCsv}>Экспорт CSV</button>
        </div>
        <p className="muted small">Выгружаются только твои записи и ответы.</p>
      </section>

      <section className="card">
        <h2>Безопасность</h2>
        <p className="muted small">🔐 Настроение, эмоции, заметки и ответы шифруются на устройстве. Сервер видит только зашифрованные данные и даты записей.</p>
      </section>

      <button className="btn ghost wide" onClick={signOut}>Выйти из аккаунта</button>
      <p className="muted small center">GoodMood · версия {appVersion}</p>
    </div>
  );
}
