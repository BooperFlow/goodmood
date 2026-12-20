import { useState } from 'react';
import { moodColor, moodLabel, personColors, REACTIONS, VISIBILITY } from '../lib/constants.js';
import { formatTime } from '../lib/dates.js';
import { toggleReaction } from '../lib/data.js';
import { humanError } from '../lib/supabase.js';
import { PersonDot, useApp } from './ui.jsx';

export default function EntryCard({ entry, showDate }) {
  const { user, profile, partner, openForm, toast } = useApp();
  const [busy, setBusy] = useState(false);
  const mine = entry.user_id === user.id;
  const who = mine ? profile : partner;
  const d = entry.details;
  const vis = VISIBILITY.find((v) => v.k === entry.visibility);
  const colors = personColors(profile, partner);
  const whoColor = mine ? colors.me : colors.partner;

  async function react(kind) {
    if (busy) return;
    setBusy(true);
    try {
      await toggleReaction(entry, user.id, kind);
    } catch (e) {
      toast(humanError(e), 'error');
    } finally {
      setBusy(false);
    }
  }

  return (
    <article className="entry-card" style={{ '--mood': moodColor(entry.mood), '--who': whoColor }}>
      <header>
        <span className="mood-badge">{moodLabel(entry.mood)}</span>
        <span className="entry-who">
          <PersonDot color={whoColor} />
          {mine ? 'Я' : who?.name || 'Партнёр'}
        </span>
        <span className="entry-time">
          {showDate && `${entry.day.slice(8)}.${entry.day.slice(5, 7)} · `}
          {formatTime(entry.created_at)}
        </span>
        {mine && <span className="entry-vis" title={vis?.hint}>{vis?.icon}</span>}
        {mine && (
          <button className="icon-btn small" onClick={() => openForm({ entry })} aria-label="Изменить">✎</button>
        )}
      </header>

      {d ? (
        <>
          {(d.emotions?.length > 0 || d.intensity) && (
            <div className="entry-line">
              {d.emotions?.map((x) => <span key={x} className="tag emotion">{x}</span>)}
              {d.intensity && <span className="tag muted">сила {d.intensity}/10</span>}
            </div>
          )}
          {(d.tags?.length > 0 || d.sleep_hours != null) && (
            <div className="entry-line">
              {d.tags?.map((x) => <span key={x} className="tag">#{x}</span>)}
              {d.sleep_hours != null && <span className="tag muted">сон {Number(d.sleep_hours)} ч</span>}
            </div>
          )}
          {d.note && <p className="entry-note">{d.note}</p>}
        </>
      ) : (
        !mine && <p className="entry-hidden">🎨 Детали скрыты, виден только цвет</p>
      )}

      {(entry.reactions.length > 0 || !mine) && (
        <footer className="reactions">
          {mine
            ? entry.reactions.map((r) => (
              <span key={r.id} className="reaction-got" title={partner?.name}>
                {REACTIONS.find((x) => x.k === r.kind)?.e}
              </span>
            ))
            : REACTIONS.map((r) => {
              const on = entry.reactions.some((x) => x.user_id === user.id && x.kind === r.k);
              return (
                <button
                  key={r.k}
                  className={`reaction-btn ${on ? 'on' : ''}`}
                  onClick={() => react(r.k)}
                  title={r.label}
                  aria-pressed={on}
                >
                  {r.e}
                </button>
              );
            })}
        </footer>
      )}
    </article>
  );
}
