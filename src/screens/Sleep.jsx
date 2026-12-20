import { useMemo, useState } from 'react';
import { moodColor } from '../lib/constants.js';
import { formatDayShort } from '../lib/dates.js';
import { round1 } from '../lib/stats.js';
import { fmtClock, fmtMin, sleepStats } from '../lib/sleep.js';
import { nightsFromFile } from '../lib/healthImport.js';
import { saveSleepReports } from '../lib/data.js';
import { humanError } from '../lib/supabase.js';
import SleepCard from '../components/SleepCard.jsx';
import { Empty, Segmented, useApp } from '../components/ui.jsx';

function Bar({ value, max = 5, color }) {
  return <div className="bar"><div style={{ width: `${Math.max(0, (value / max) * 100)}%`, background: color ?? moodColor(value) }} /></div>;
}

export default function Sleep() {
  const { user, partner, entries, sleep } = useApp();
  const [who, setWho] = useState('me');
  const uid = who === 'me' ? user.id : partner?.id;
  const st = useMemo(() => sleepStats(sleep ?? [], entries, uid), [sleep, entries, uid]);
  const pname = partner?.name || 'Партнёр';
  const whoOptions = [{ k: 'me', label: 'Я' }];
  if (partner) whoOptions.push({ k: 'partner', label: pname });

  return (
    <div className="screen">
      <header className="screen-head"><h1>Сон</h1></header>
      <SleepCard />
      {partner && <Segmented value={who} onChange={setWho} options={whoOptions} />}

      {st.count === 0 ? (
        <Empty>{who === 'me'
          ? 'Данных о сне пока нет. Загрузи архив Samsung Health или Zepp Life: «Ещё» → «Данные о сне».'
          : `${pname} пока не делился(ась) сном.`}</Empty>
      ) : <SleepStatsView st={st} isMe={who === 'me'} />}

    </div>
  );
}

function SleepStatsView({ st, isMe }) {
  const maxMin = Math.max(600, ...st.last14.map((n) => n.min ?? 0));
  const buckets = st.buckets.filter((b) => b.n > 0);
  const insights = [];
  if (st.shortN >= 2 && st.enoughN >= 2) {
    const diff = st.enoughAvg - st.shortAvg;
    if (Math.abs(diff) >= 0.3) {
      insights.push(diff > 0
        ? `После ночей меньше 7 ч настроение в среднем на ${round1(diff)} ниже (${round1(st.shortAvg)} против ${round1(st.enoughAvg)}).`
        : `Интересно: после коротких ночей настроение даже выше на ${round1(-diff)}.`);
    } else insights.push('Длина сна пока почти не влияет на настроение.');
  }
  if (st.best) insights.push(`Лучшее настроение — после сна ${st.best.label} (${round1(st.best.avg)} из 5).`);
  if (st.deepLow != null && st.deepHigh != null && Math.abs(st.deepHigh - st.deepLow) >= 0.3) {
    insights.push(st.deepHigh > st.deepLow
      ? `Когда глубокого сна больше обычного, настроение выше на ${round1(st.deepHigh - st.deepLow)}.`
      : `Глубокий сон с настроением ${isMe ? 'у тебя' : ''} пока почти не связан.`);
  }

  return (
    <>
      <section className="card stat-hero">
        <div><b>{fmtMin(st.avg7 && Math.round(st.avg7))}</b><span>в среднем за 7 дн</span></div>
        <div><b>{fmtClock(st.bedtime)}</b><span>отбой</span></div>
        <div><b>{fmtClock(st.wake)}</b><span>подъём</span></div>
      </section>

      <section className="card">
        <h2>Последние 2 недели</h2>
        <div className="sleep-chart">
          {st.last14.map((n) => (
            <div key={n.day} className="sleep-col" title={`${formatDayShort(n.day)}: ${n.min != null ? fmtMin(n.min) : 'нет данных'}${n.mood != null ? `, настроение ${round1(n.mood)}` : ''}`}>
              <div className="sleep-bar" style={{ height: `${n.min ? (n.min / maxMin) * 100 : 0}%`, background: n.mood != null ? moodColor(n.mood) : 'var(--muted)' }} />
              <span>{Number(n.day.slice(8))}</span>
            </div>
          ))}
        </div>
        <p className="hint">Высота — сколько спал(а), цвет — настроение в тот день. Серый — настроение не отмечено.</p>
      </section>

      <section className="card">
        <h2>Сон и настроение</h2>
        {buckets.length ? buckets.map((b) => (
          <div key={b.label} className="stat-row">
            <span>{b.label}</span><Bar value={b.avg} /><span className="num">{round1(b.avg)} <small className="muted">· {b.n}</small></span>
          </div>
        )) : <p className="muted">Отмечай настроение по утрам и днём: когда наберётся несколько ночей с отметками, здесь будет видно, как сон влияет на настроение.</p>}
        {insights.map((t) => <p key={t}>{t}</p>)}
        {buckets.length > 0 && <p className="hint">Ночей с отметками настроения: {st.paired} из {st.count}. Это связь, а не причина.</p>}
      </section>
    </>
  );
}

export function SamsungImport() {
  const { user, keys, toast } = useApp();
  const [nights, setNights] = useState(null);
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState(0);

  async function onFile(e) {
    const f = e.target.files?.[0];
    e.target.value = '';
    if (!f) return;
    try {
      const n = nightsFromFile(f.name, await f.arrayBuffer());
      if (!n.length) throw new Error('В архиве не нашлось ни одной ночи');
      setNights(n);
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  async function upload() {
    setBusy(true);
    try {
      const n = await saveSleepReports(keys, user.id, nights, setProgress);
      toast(`Загружено ночей: ${n} 😴`);
      setNights(null);
    } catch (err) {
      toast(humanError(err), 'error');
    } finally {
      setBusy(false); setProgress(0);
    }
  }

  return (
    <section className="card">
      <h2>Данные о сне 😴</h2>
      <p className="muted small">Загрузи выгрузку из приложения часов — сон появится во вкладке «Сон» вместе со статистикой.</p>
      {!nights ? (
        <>
          <p><b>Samsung Health</b></p>
          <ol className="steps">
            <li>Samsung Health → ☰ или ⋮ → <b>Настройки</b> → <b>Скачать персональные данные</b>.</li>
            <li>Мои файлы → Загрузки → папка «Samsung Health»: долгое нажатие → ⋮ → <b>Сжать</b> (ZIP).</li>
          </ol>
          <p><b>Zepp Life</b></p>
          <ol className="steps">
            <li>Zepp Life → Профиль → <b>Настройки</b> → <b>Аккаунт</b> → <b>Экспорт данных</b>, отметь «Сон».</li>
            <li>Скачай архив. Если он под паролем — распакуй (пароль покажет Zepp Life) и выбери файл <b>SLEEP_….csv</b> из папки SLEEP.</li>
          </ol>
          <label className="btn primary wide">
            Выбрать ZIP или CSV
            <input type="file" accept=".zip,.csv,application/zip,text/csv" onChange={onFile} hidden />
          </label>
          <p className="hint">Архив читается прямо на устройстве, на сервер уходят только зашифрованные отчёты о сне. Повторная загрузка ничего не задвоит.</p>
        </>
      ) : (
        <>
          <p>Найдено ночей: <b>{nights.length}</b>, с {formatDayShort(nights[0].day)} по {formatDayShort(nights.at(-1).day)}.</p>
          <button className="btn primary wide" disabled={busy} onClick={upload}>
            {busy ? `Загружаю… ${progress}/${nights.length}` : 'Загрузить'}
          </button>
          <button className="btn ghost wide" disabled={busy} onClick={() => setNights(null)}>Отмена</button>
        </>
      )}
    </section>
  );
}
