import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { configured, supabase, humanError } from './lib/supabase.js';
import { useDiary } from './lib/data.js';
import { useAutoUpdate } from './lib/updates.js';
import { reactionEmoji } from './lib/constants.js';
import { AppCtx, Sheet, Toasts } from './components/ui.jsx';
import Auth, { Unlock } from './screens/Auth.jsx';
import { forgetKeys, loadKeys, loadMaster } from './lib/vault.js';
import { useTheme } from './lib/theme.js';
import Pairing from './screens/Pairing.jsx';
import Today from './screens/Today.jsx';
import Calendar from './screens/Calendar.jsx';
import Question from './screens/Question.jsx';
import Stats from './screens/Stats.jsx';
import Settings from './screens/Settings.jsx';
import EntryForm from './screens/EntryForm.jsx';
import DayView from './screens/DayView.jsx';

const TABS = [
  { k: 'today', icon: '☀️', label: 'Сегодня' },
  { k: 'calendar', icon: '📅', label: 'Календарь' },
  { k: 'question', icon: '💬', label: 'Вопрос' },
  { k: 'stats', icon: '📊', label: 'Итоги' },
  { k: 'settings', icon: '⚙️', label: 'Ещё' },
];

export default function App() {
  const update = useAutoUpdate();
  useTheme();
  return (
    <>
      {configured ? <Root /> : <NotConfigured />}
      {update.updateReady && (
        <div className="update-bar">
          Вышла новая версия GoodMood
          <button className="btn small primary" onClick={update.applyUpdate}>Обновить</button>
        </div>
      )}
    </>
  );
}

function NotConfigured() {
  return (
    <div className="auth">
      <h1>GoodMood</h1>
      <div className="card">
        <p>Приложение ещё не подключено к базе.</p>
        <p className="muted">Создай файл <code>.env</code> по образцу <code>.env.example</code> и перезапусти. Подробно в README.</p>
      </div>
    </div>
  );
}

function Root() {
  const [session, setSession] = useState(undefined);
  const [master, setMaster] = useState(undefined); // undefined — грузим, null — нет ключа на устройстве

  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session));
    const { data } = supabase.auth.onAuthStateChange((_event, s) => setSession(s));
    return () => data.subscription.unsubscribe();
  }, []);

  const uid = session?.user?.id;
  const refreshMaster = useCallback(() => {
    if (uid) loadMaster(uid).then((k) => setMaster(k ?? null));
  }, [uid]);
  useEffect(() => { setMaster(undefined); refreshMaster(); }, [refreshMaster]);

  const logout = useCallback(async () => {
    await forgetKeys();
    await supabase.auth.signOut();
  }, []);

  if (session === undefined) return <div className="splash">🌤️</div>;
  if (!session) return <Auth />;
  if (master === undefined) return <div className="splash">🌤️</div>;
  if (master === null) return <Unlock user={session.user} onDone={refreshMaster} onLogout={logout} />;
  return <Main key={session.user.id} user={session.user} master={master} logout={logout} />;
}

function Main({ user, master, logout }) {
  const [profile, setProfile] = useState(null);
  const [partner, setPartner] = useState(null);
  const [couple, setCouple] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [tab, setTab] = useState(() => new URLSearchParams(location.search).get('tab') || 'today');
  const [form, setForm] = useState(null);
  const [day, setDay] = useState(null);
  const [toasts, setToasts] = useState([]);
  const [agreementOpen, setAgreementOpen] = useState(false);
  const [installEvt, setInstallEvt] = useState(null);
  const [keys, setKeys] = useState(null);
  const [keyError, setKeyError] = useState(null);
  const partnerRef = useRef(null);
  partnerRef.current = partner;

  const toast = useCallback((text, tone) => {
    const id = Math.random().toString(36).slice(2);
    setToasts((t) => [...t, { id, text, tone }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 3500);
  }, []);

  const reloadProfiles = useCallback(async () => {
    const { data: me, error } = await supabase.from('profiles').select('*').eq('id', user.id).single();
    if (error) { setLoadError(error); return; }
    let p = null;
    let c = null;
    if (me.couple_id) {
      const [r1, r2] = await Promise.all([
        supabase.from('profiles').select('*').eq('couple_id', me.couple_id).neq('id', user.id).maybeSingle(),
        supabase.from('couples').select('*').eq('id', me.couple_id).maybeSingle(),
      ]);
      p = r1.data;
      c = r2.data;
    }
    setProfile(me);
    setPartner(p);
    setCouple(c);
    setLoadError(null);
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (tz && me.tz !== tz) supabase.from('profiles').update({ tz }).eq('id', user.id).then(() => {});
  }, [user.id]);

  useEffect(() => { reloadProfiles(); }, [reloadProfiles]);

  // Ключи расшифровки: пересчитываем, когда в профиле меняются зашифрованные ключи
  useEffect(() => {
    if (!profile) return;
    let cancelled = false;
    loadKeys(profile, master)
      .then((k) => { if (!cancelled) { setKeys(k); setKeyError(null); } })
      .catch((e) => { if (!cancelled) setKeyError(e); });
    return () => { cancelled = true; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [master, profile?.id, profile?.wrapped_personal_key, profile?.wrapped_couple_key, profile?.wrapped_key_archive]);

  const onRemoteEvent = useCallback((table, rec) => {
    const name = partnerRef.current?.name || 'Партнёр';
    if (table === 'entries') toast(`${name}: новая запись`);
    if (table === 'reactions') toast(`${name} ${reactionEmoji(rec.kind)}`);
    if (table === 'daily_answers') toast(`${name} ответил(а) на вопрос дня`);
    if (table === 'sleep_reports') toast(`${name} поделился(ась) отчётом о сне 😴`);
  }, [toast]);

  const diary = useDiary(profile?.couple_id ? user.id : null, keys?.couple ? keys : null, {
    onRemoteEvent, onProfilesChange: reloadProfiles, scope: `${profile?.couple_id}:${partner?.id ?? ''}`,
  });

  // Договорённости показываем один раз, когда пара собрана
  useEffect(() => {
    if (couple && partner && !localStorage.getItem('gm-agreed-' + couple.id)) setAgreementOpen(true);
  }, [couple, partner]);

  useEffect(() => {
    const h = (e) => { e.preventDefault(); setInstallEvt(e); };
    window.addEventListener('beforeinstallprompt', h);
    return () => window.removeEventListener('beforeinstallprompt', h);
  }, []);

  const ctx = useMemo(() => ({
    user, profile, partner, couple, keys, logout,
    entries: diary.entries, answers: diary.answers, sleep: diary.sleep,
    toast, reloadProfiles, setTab,
    openForm: (f) => setForm(f),
    openDay: (d) => setDay(d),
    showAgreement: () => setAgreementOpen(true),
    installPrompt: installEvt ? async () => { installEvt.prompt(); await installEvt.userChoice; setInstallEvt(null); } : null,
    appVersion: __APP_VERSION__,
  }), [user, profile, partner, couple, keys, logout, diary.entries, diary.answers, diary.sleep, toast, reloadProfiles, installEvt]);

  if (loadError) {
    return (
      <div className="auth">
        <div className="card">
          <p className="error-text">Не удалось загрузить профиль: {humanError(loadError)}</p>
          <button className="btn" onClick={reloadProfiles}>Повторить</button>
          <button className="link" onClick={logout}>Выйти</button>
        </div>
      </div>
    );
  }
  if (keyError) {
    return (
      <div className="auth">
        <div className="card">
          <p className="error-text">Не удалось расшифровать ключи. Возможно, пароль меняли на другом устройстве.</p>
          <button className="btn" onClick={async () => { await forgetKeys(); location.reload(); }}>Ввести пароль заново</button>
          <button className="link" onClick={logout}>Выйти</button>
        </div>
      </div>
    );
  }
  if (!profile || !keys) return <div className="splash">🌤️</div>;
  if (!profile.couple_id) return <Pairing keys={keys} onPaired={reloadProfiles} onLogout={logout} />;

  const Screen = { today: Today, calendar: Calendar, question: Question, stats: Stats, settings: Settings }[tab] ?? Today;

  return (
    <AppCtx.Provider value={ctx}>
      <main className="app">
        {diary.error && <div className="card error-text">Ошибка загрузки: {humanError(diary.error)}</div>}
        {diary.failed > 0 && <div className="card hint">🔐 {diary.failed} записей не удалось расшифровать на этом устройстве.</div>}
        {diary.loading ? <div className="splash small">🌤️</div> : <Screen />}
      </main>

      <nav className="tabbar">
        {TABS.map((t) => (
          <button key={t.k} className={tab === t.k ? 'active' : ''} onClick={() => setTab(t.k)}>
            <span className="tab-icon">{t.icon}</span>
            <span>{t.label}</span>
          </button>
        ))}
      </nav>

      {day && <DayView day={day} onClose={() => setDay(null)} />}
      {form && <EntryForm {...form} onClose={() => setForm(null)} />}
      {agreementOpen && (
        <Agreement
          partnerName={partner?.name}
          onClose={() => {
            if (couple) localStorage.setItem('gm-agreed-' + couple.id, '1');
            setAgreementOpen(false);
          }}
        />
      )}
      <Toasts items={toasts} />
    </AppCtx.Provider>
  );
}

function Agreement({ partnerName, onClose }) {
  return (
    <Sheet title="Наши договорённости" onClose={onClose}
      footer={<button className="btn primary grow" onClick={onClose}>Договорились 🤝</button>}>
      <p>Дневник работает, только когда в нём можно быть честными. Поэтому мы{partnerName ? ` с ${partnerName}` : ''} договариваемся:</p>
      <ol className="agreement">
        <li><b>Не используем записи как аргумент в споре.</b> «Ты же сам(а) написал(а), что злился(ась)» — нельзя.</li>
        <li><b>Никакого давления.</b> Не отметил(а) настроение? Ничего страшного. Не спрашиваем «почему не записал(а)?».</li>
        <li><b>Не сравниваем, кому хуже.</b> Тяжело может быть обоим сразу, и это нормально.</li>
        <li><b>Уважаем приватность.</b> Запись «Только мне» — это нормально, не выясняем, что там.</li>
        <li><b>Реагируем бережно.</b> Видишь тяжёлый день партнёра — лучше обнять, чем расспрашивать.</li>
      </ol>
    </Sheet>
  );
}
