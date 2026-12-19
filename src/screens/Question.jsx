import { useEffect, useState } from 'react';
import { formatDayShort, questionFor, todayStr } from '../lib/dates.js';
import { saveAnswer } from '../lib/data.js';
import { supabase, humanError } from '../lib/supabase.js';
import { Empty, useApp } from '../components/ui.jsx';

export default function Question() {
  const { user, partner, answers, toast, keys } = useApp();
  const today = todayStr();
  const mine = answers.find((a) => a.user_id === user.id && a.day === today);
  const theirs = partner && answers.find((a) => a.user_id === partner.id && a.day === today);
  const [text, setText] = useState(mine?.answer ?? '');
  const [editing, setEditing] = useState(!mine);
  const [busy, setBusy] = useState(false);
  const [partnerDone, setPartnerDone] = useState(false);
  const pname = partner?.name || 'Партнёр';

  useEffect(() => {
    if (!partner || theirs) return;
    supabase.rpc('partner_answered', { d: today }).then(({ data }) => setPartnerDone(Boolean(data)));
  }, [partner, theirs, today, answers]);

  async function submit(e) {
    e.preventDefault();
    if (!text.trim()) return;
    setBusy(true);
    try {
      await saveAnswer(keys, today, text.trim(), mine?.id);
      setEditing(false);
    } catch (err) {
      toast(humanError(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  // История: дни, где есть хотя бы один ответ (кроме сегодня)
  const days = [...new Set(answers.map((a) => a.day))].filter((d) => d !== today).sort().reverse();

  return (
    <div className="screen">
      <header className="screen-head"><h1>Вопрос дня</h1></header>

      <section className="card question-card">
        <p className="question-text">{questionFor(today)}</p>
        {editing ? (
          <form onSubmit={submit} className="form">
            <textarea rows={4} value={text} onChange={(e) => setText(e.target.value)} maxLength={2000}
              placeholder="Твой ответ…" />
            <button className="btn primary" disabled={busy || !text.trim()}>{busy ? '…' : 'Ответить'}</button>
          </form>
        ) : (
          <div className="answer">
            <p><b>Я:</b> {mine?.answer}</p>
            <button className="link" onClick={() => { setText(mine?.answer ?? ''); setEditing(true); }}>изменить</button>
          </div>
        )}

        {partner && (
          <div className="answer partner">
            {theirs ? (
              <p><b>{pname}:</b> {theirs.answer}</p>
            ) : partnerDone ? (
              <p className="muted">🔒 {pname} уже ответил(а). Ответь сам(а), чтобы увидеть ответ.</p>
            ) : (
              <p className="muted">{pname} ещё не ответил(а)</p>
            )}
          </div>
        )}
      </section>

      <h2 className="section-title">Раньше</h2>
      {days.length ? days.map((d) => {
        const a = answers.find((x) => x.day === d && x.user_id === user.id);
        const b = partner && answers.find((x) => x.day === d && x.user_id === partner.id);
        return (
          <div key={d} className="card answer-block">
            <p className="muted">{formatDayShort(d)} · {questionFor(d)}</p>
            {a && <p><b>Я:</b> {a.answer}</p>}
            {b && <p><b>{pname}:</b> {b.answer}</p>}
          </div>
        );
      }) : <Empty>Здесь будут ваши прошлые ответы</Empty>}
    </div>
  );
}
