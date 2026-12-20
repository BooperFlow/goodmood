import { fmtMin, lastNight, sleepMark, sleepSummary } from '../lib/sleep.js';
import { PersonDot, useApp } from './ui.jsx';

function Row({ who, color, s }) {
  if (!s) return null;
  const { time, stages } = sleepSummary(s);
  return (
    <div className="sleep-row">
      <PersonDot color={color} size={10} />
      <div>
        <p><b>{who}</b>: {sleepMark(s.asleep_min)} <b>{fmtMin(s.asleep_min)}</b> <span className="muted">{time}</span></p>
        {stages && <p className="muted small">{stages}</p>}
      </div>
    </div>
  );
}

export default function SleepCard() {
  const { user, profile, partner, sleep } = useApp();
  if (!sleep?.length) return null;
  const mine = lastNight(sleep, user.id);
  const theirs = partner ? lastNight(sleep, partner.id) : null;
  if (!mine && !theirs) return null;
  return (
    <section className="card sleep-card">
      <h2>Сон 😴</h2>
      <Row who="Я" color={profile.color} s={mine} />
      <Row who={partner?.name || 'Партнёр'} color={partner?.color} s={theirs} />
    </section>
  );
}
