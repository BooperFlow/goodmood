import { formatDayLong, questionFor } from '../lib/dates.js';
import EntryCard from '../components/EntryCard.jsx';
import { Empty, Sheet, useApp } from '../components/ui.jsx';

export default function DayView({ day, onClose }) {
  const { user, partner, entries, answers, openForm } = useApp();
  const list = entries.filter((e) => e.day === day).sort((a, b) => a.created_at.localeCompare(b.created_at));
  const myAnswer = answers.find((a) => a.day === day && a.user_id === user.id);
  const partnerAnswer = partner && answers.find((a) => a.day === day && a.user_id === partner.id);

  return (
    <Sheet
      title={formatDayLong(day)}
      onClose={onClose}
      footer={<button className="btn primary grow" onClick={() => openForm({ day })}>+ Запись за этот день</button>}
    >
      {list.length ? list.map((e) => <EntryCard key={e.id} entry={e} />) : <Empty>В этот день записей нет</Empty>}
      {(myAnswer || partnerAnswer) && (
        <div className="card answer-block">
          <p className="muted">Вопрос дня: {questionFor(day)}</p>
          {myAnswer && <p><b>Я:</b> {myAnswer.answer}</p>}
          {partnerAnswer && <p><b>{partner.name || 'Партнёр'}:</b> {partnerAnswer.answer}</p>}
        </div>
      )}
    </Sheet>
  );
}
