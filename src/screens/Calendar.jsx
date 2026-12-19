import { useMemo, useState } from 'react';
import { MOODS, moodColor } from '../lib/constants.js';
import { MONTHS, MONTHS_SHORT, WEEKDAYS, monthMatrix, todayStr, toDayStr } from '../lib/dates.js';
import { blendMoods } from '../lib/colors.js';
import { PersonDot, Segmented, useApp } from '../components/ui.jsx';

const EMPTY = 'var(--empty)';

/** Цвет дня — смесь всех настроений за день (у каждого свой) */
export function cellBackground(moods, meId, partnerId, who) {
  const a = moods?.[meId] ? blendMoods(moods[meId]) : null;
  const b = partnerId && moods?.[partnerId] ? blendMoods(moods[partnerId]) : null;
  if (who === 'me') return a ?? EMPTY;
  if (who === 'partner') return b ?? EMPTY;
  if (!a && !b) return EMPTY;
  if (!partnerId) return a;
  return `linear-gradient(135deg, ${a ?? EMPTY} 0 50%, ${b ?? EMPTY} 50% 100%)`;
}

export default function Calendar() {
  const { user, profile, partner, entries, openDay } = useApp();
  const now = new Date();
  const [ym, setYm] = useState({ y: now.getFullYear(), m: now.getMonth() });
  const [view, setView] = useState('month');
  const [who, setWho] = useState('both');
  const avgs = useMemo(() => {
    const m = new Map();
    for (const e of entries) {
      if (!m.has(e.day)) m.set(e.day, {});
      (m.get(e.day)[e.user_id] ??= []).push(e.mood);
    }
    return m;
  }, [entries]);
  const today = todayStr();
  const pid = partner?.id;

  const shift = (delta) => setYm(({ y, m }) => {
    const d = new Date(y, m + delta, 1);
    return { y: d.getFullYear(), m: d.getMonth() };
  });

  const whoOptions = partner
    ? [{ k: 'both', label: 'Оба' }, { k: 'me', label: 'Я' }, { k: 'partner', label: partner.name || 'Партнёр' }]
    : null;

  return (
    <div className="screen">
      <header className="screen-head row">
        <h1>Календарь</h1>
        <Segmented value={view} onChange={setView} options={[{ k: 'month', label: 'Месяц' }, { k: 'year', label: 'Год' }]} />
      </header>

      {whoOptions && <Segmented value={who} onChange={setWho} options={whoOptions} />}

      {view === 'month' ? (
        <section className="card">
          <div className="month-nav">
            <button className="icon-btn" onClick={() => shift(-1)} aria-label="Предыдущий месяц">‹</button>
            <h2>{MONTHS[ym.m]} {ym.y}</h2>
            <button className="icon-btn" onClick={() => shift(1)} aria-label="Следующий месяц">›</button>
          </div>
          <div className="month-grid">
            {WEEKDAYS.map((w) => <div key={w} className="wd">{w}</div>)}
            {monthMatrix(ym.y, ym.m).map((day, i) => day ? (
              <button
                key={day}
                className={`day-cell ${day === today ? 'today' : ''} ${day > today ? 'future' : ''}`}
                style={{ background: cellBackground(avgs.get(day), user.id, pid, who) }}
                onClick={() => day <= today && openDay(day)}
                disabled={day > today}
              >
                <span>{Number(day.slice(8))}</span>
              </button>
            ) : <div key={'x' + i} />)}
          </div>
        </section>
      ) : (
        <YearPixels year={ym.y} setYear={(y) => setYm({ ...ym, y })} avgs={avgs} who={who} />
      )}

      <section className="legend card">
        <div className="legend-moods">
          {MOODS.map((m) => (
            <span key={m.v}><i style={{ background: m.color }} />{m.label}</span>
          ))}
        </div>
        {partner && who === 'both' && (
          <p className="muted small">
            <span className="legend-split" /> Левый верхний угол — <PersonDot color={profile.color} /> ты,
            правый нижний — <PersonDot color={partner.color} /> {partner.name || 'партнёр'}
          </p>
        )}
      </section>
    </div>
  );
}

function YearPixels({ year, setYear, avgs, who }) {
  const { user, partner, openDay } = useApp();
  const today = todayStr();
  return (
    <section className="card">
      <div className="month-nav">
        <button className="icon-btn" onClick={() => setYear(year - 1)} aria-label="Предыдущий год">‹</button>
        <h2>{year}</h2>
        <button className="icon-btn" onClick={() => setYear(year + 1)} aria-label="Следующий год">›</button>
      </div>
      <div className="year-grid">
        {MONTHS_SHORT.map((label, m) => {
          const days = new Date(year, m + 1, 0).getDate();
          return (
            <div key={m} className="year-row">
              <span className="year-label">{label}</span>
              {Array.from({ length: 31 }, (_, i) => {
                if (i >= days) return <span key={i} className="pixel none" />;
                const day = toDayStr(new Date(year, m, i + 1));
                return (
                  <button
                    key={i}
                    className={`pixel ${day > today ? 'future' : ''}`}
                    style={{ background: cellBackground(avgs.get(day), user.id, partner?.id, who) }}
                    onClick={() => day <= today && openDay(day)}
                    aria-label={day}
                  />
                );
              })}
            </div>
          );
        })}
      </div>
    </section>
  );
}
