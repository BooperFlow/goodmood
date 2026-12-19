import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { configured, supabase, humanError } from './lib/supabase.js';
import { useDiary } from './lib/data.js';
import { useAutoUpdate } from './lib/updates.js';
import { reactionEmoji } from './lib/constants.js';
import { AppCtx, Sheet, Toasts } from './components/ui.jsx';
import Auth, { NewPassword } from './screens/Auth.jsx';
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
  const [recovery, setRecovery] = useState(false);

  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session));
    const { data } = supabase.auth.onAuthStateChange((event, s) => {
      setSession(s);
      if (event === 'PASSWORD_RECOVERY') setRecovery(true);
    });
    return () => data.subscription.unsubscribe();
  }, []);

  if (session === undefined) return <div className="splash">🌤️</div>;
  if (recovery) return <NewPassword onDone={() => setRecovery(false)} />;
  if (!session) return <Auth />;
  return <Main key={session.user.id} user={session.user} />;
}

function Main({ user }) {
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

  const onRemoteEvent = useCallback((table, rec) => {
    const name = partnerRef.current?.name || 'Партнёр';
    if (table === 'entries') toast(`${name}: новая запись`);
    if (table === 'reactions') toast(`${name} ${reactionEmoji(rec.kind)}`);
    if (table === 'daily_answers') toast(`${name} ответил(а) на вопрос дня`);
  }, [toast]);

  const diary = useDiary(profile?.couple_id !== undefined ? user.id : null, { onRemoteEvent, onProfilesChange: reloadProfiles });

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
    user, profile, partner, couple,
    entries: diary.entries, answers: diary.answers,
    toast, reloadProfiles, setTab,
    openForm: (f) => setForm(f),
    openDay: (d) => setDay(d),
    showAgreement: () => setAgreementOpen(true),
    installPrompt: installEvt ? async () => { installEvt.prompt(); await installEvt.userChoice; setInstallEvt(null); } : null,
    appVersion: __APP_VERSION__,
  }), [user, profile, partner, couple, diary.entries, diary.answers, toast, reloadProfiles, installEvt]);

  if (loadError) {
    return (
      <div className="auth">
        <div className="card">
          <p className="error-text">Не удалось загрузить профиль: {humanError(loadError)}</p>
          <button className="btn" onClick={reloadProfiles}>Повторить</button>
          <button className="link" onClick={() => supabase.auth.signOut()}>Выйти</button>
        </div>
      </div>
    );
  }
  if (!profile) return <div className="splash">🌤️</div>;
  if (!profile.couple_id) return <Pairing onPaired={reloadProfiles} onLogout={() => supabase.auth.signOut()} />;

  const Screen = { today: Today, calendar: Calendar, question: Question, stats: Stats, settings: Settings }[tab] ?? Today;

  return (
    <AppCtx.Provider value={ctx}>
      <main className="app">
        {diary.error && <div className="card error-text">Ошибка загрузки: {humanError(diary.error)}</div>}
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
