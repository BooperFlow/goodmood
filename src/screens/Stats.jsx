import { useMemo, useState } from 'react';
import { MOODS, moodColor } from '../lib/constants.js';
import { WEEKDAYS } from '../lib/dates.js';
import {
  avg, coupleStats, distribution, inPeriod, round1, sleepBuckets, tagImpact, topCounts, weekdayPattern,
} from '../lib/stats.js';
import { Empty, Segmented, useApp } from '../components/ui.jsx';
import Calendar from './Calendar.jsx';

const PERIODS = [{ k: 7, label: '7 дн' }, { k: 30, label: '30 дн' }, { k: 90, label: '90 дн' }, { k: 0, label: 'Всё' }];

const signed = (x) => (x > 0 ? '+' : '') + round1(x);

function Bar({ value, max = 5, color }) {
  return (
    <div className="bar"><div style={{ width: `${Math.max(0, (value / max) * 100)}%`, background: color ?? moodColor(value) }} /></div>
  );
}

// «Итоги»: календарь и статистика в одной вкладке
export default function Stats() {
  const [view, setView] = useState(() => localStorage.getItem('gm-stats-view') || 'calendar');
  const pick = (v) => { setView(v); localStorage.setItem('gm-stats-view', v); };
  return (
    <>
      <div className="view-switch">
        <Segmented value={view} onChange={pick} options={[{ k: 'calendar', label: '📅 Календарь' }, { k: 'stats', label: '📊 Статистика' }]} />
      </div>
      {view === 'calendar' ? <Calendar /> : <StatsView />}
    </>
  );
}

function StatsView() {
  const { user, partner, entries } = useApp();
  const [who, setWho] = useState('me');
  const [period, setPeriod] = useState(30);
  const scoped = useMemo(() => inPeriod(entries, period), [entries, period]);
  const pname = partner?.name || 'Партнёр';

  const whoOptions = [{ k: 'me', label: 'Я' }];
  if (partner) whoOptions.push({ k: 'partner', label: pname }, { k: 'us', label: 'Мы' });

  return (
    <div className="screen">
      <header className="screen-head"><h1>Статистика</h1></header>
      <Segmented value={who} onChange={setWho} options={whoOptions} />
      <Segmented value={period} onChange={setPeriod} options={PERIODS} />
      {who === 'us'
        ? <CoupleStats entries={scoped} meId={user.id} partner={partner} />
        : <PersonStats entries={scoped.filter((e) => e.user_id === (who === 'me' ? user.id : partner.id))} isMe={who === 'me'} />}
    </div>
  );
}

function PersonStats({ entries, isMe }) {
  if (entries.length < 2) return <Empty>Пока мало записей для статистики. Отмечай настроение несколько дней, и здесь появятся закономерности.</Empty>;
  const withDetails = entries.filter((e) => e.details);
  const dist = distribution(entries);
  const maxDist = Math.max(...dist);
  const emotions = topCounts(withDetails.map((e) => e.details.emotions ?? []), 8);
  const tags = tagImpact(withDetails).slice(0, 8);
  const sleep = sleepBuckets(withDetails).filter((b) => b.n > 0);
  const weekdays = weekdayPattern(entries);
  const days = new Set(entries.map((e) => e.day)).size;

  return (
    <>
      <section className="card stat-hero">
        <div><b style={{ color: moodColor(avg(entries.map((e) => e.mood))) }}>{round1(avg(entries.map((e) => e.mood)))}</b><span>среднее</span></div>
        <div><b>{entries.length}</b><span>записей</span></div>
        <div><b>{days}</b><span>дней</span></div>
      </section>

      <section className="card">
        <h2>Распределение</h2>
        {MOODS.map((m, i) => (
          <div key={m.v} className="stat-row">
            <span>{m.label}</span>
            <Bar value={dist[i]} max={maxDist} color={m.color} />
            <span className="num">{dist[i]}</span>
          </div>
        ))}
      </section>

      {emotions.length > 0 && (
        <section className="card">
          <h2>Частые эмоции</h2>
          <div className="chips">{emotions.map(([e, n]) => <span key={e} className="tag emotion">{e} · {n}</span>)}</div>
        </section>
      )}

      <section className="card">
        <h2>Что влияет на настроение</h2>
        {tags.length ? tags.map((t) => (
          <div key={t.tag} className="stat-row">
            <span>#{t.tag}</span>
            <span className={`diff ${t.diff >= 0 ? 'up' : 'down'}`}>{signed(t.diff)}</span>
            <span className="muted small">{round1(t.with)} vs {round1(t.without)} · {t.n} дн</span>
          </div>
        )) : <p className="muted">Отмечай теги в записях. Когда у тега наберётся хотя бы 3 дня, здесь будет видно, как он связан с настроением{isMe ? '' : ' партнёра'}.</p>}
        {tags.length > 0 && <p className="hint">Это связь, а не причина: просто так совпадало.</p>}
      </section>

      {sleep.length > 0 && (
        <section className="card">
          <h2>Сон и настроение</h2>
          {sleep.map((b) => (
            <div key={b.label} className="stat-row">
              <span>{b.label}</span><Bar value={b.avg} /><span className="num">{round1(b.avg)}</span>
            </div>
          ))}
        </section>
      )}

      <section className="card">
        <h2>По дням недели</h2>
        <div className="weekday-chart">
          {weekdays.map((w, i) => (
            <div key={i} className="wd-col">
              <div className="wd-bar" style={{ height: w.avg ? `${(w.avg / 5) * 100}%` : 0, background: moodColor(w.avg) }} />
              <span>{WEEKDAYS[i]}</span>
            </div>
          ))}
        </div>
      </section>
    </>
  );
}

function CoupleStats({ entries, meId, partner }) {
  const s = coupleStats(entries, meId, partner.id);
  const pname = partner.name || 'Партнёр';
  const mine = entries.filter((e) => e.user_id === meId).map((e) => e.mood);
  const theirs = entries.filter((e) => e.user_id === partner.id).map((e) => e.mood);
  if (!mine.length && !theirs.length) return <Empty>Пока нет записей за этот период</Empty>;

  let corrText = 'Нужно хотя бы 7 общих дней с записями у обоих';
  if (s.correlation != null) {
    const c = s.correlation;
    corrText = c > 0.5 ? 'Ваши настроения сильно связаны: когда одному хорошо, обычно и второму 💞'
      : c > 0.2 ? 'Настроения заметно связаны' : c > -0.2 ? 'Настроения почти независимы: у каждого свой ритм'
        : 'Интересно: когда одному хуже, другому часто лучше. Может, вы поддерживаете друг друга по очереди';
  }

  return (
    <>
      <section className="card">
        <h2>Среднее настроение</h2>
        <div className="stat-row"><span>Я</span><Bar value={avg(mine) ?? 0} /><span className="num">{round1(avg(mine)) ?? '—'}</span></div>
        <div className="stat-row"><span>{pname}</span><Bar value={avg(theirs) ?? 0} /><span className="num">{round1(avg(theirs)) ?? '—'}</span></div>
      </section>

      <section className="card">
        <h2>Синхронность</h2>
        <p>{corrText}</p>
        {s.correlation != null && <p className="muted small">Коэффициент: {round1(s.correlation)} · общих дней: {s.commonDays}</p>}
        <p>☀️ Хороших дней у обоих: <b>{s.bothGood}</b></p>
        <p>🌧 Тяжёлых дней у обоих: <b>{s.bothLow}</b>{s.bothLow > 0 && <span className="muted">. В такие дни особенно важно быть бережными друг к другу</span>}</p>
      </section>

      <section className="card">
        <h2>Время вместе</h2>
        {s.together.me || s.together.partner ? (
          <>
            {s.together.me && <p>Я: вместе <b>{round1(s.together.me.together)}</b>, порознь <b>{round1(s.together.me.apart)}</b></p>}
            {s.together.partner && <p>{pname}: вместе <b>{round1(s.together.partner.together)}</b>, порознь <b>{round1(s.together.partner.apart)}</b></p>}
            <p className="muted small">«Вместе» — дни с тегами «Вместе весь день», «Свидание», «Поездка», «Близость» ({s.togetherDays} дн)</p>
          </>
        ) : <p className="muted">Отмечайте тег 💞 «Вместе весь день» или «Свидание», и здесь будет видно, как совместное время влияет на настроение каждого.</p>}
      </section>
    </>
  );
}
