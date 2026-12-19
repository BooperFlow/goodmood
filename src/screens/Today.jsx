import { MOODS, moodColor, moodLabel } from '../lib/constants.js';
import { formatDayLong, formatTime, questionFor, todayStr } from '../lib/dates.js';
import { activeDays, needsSupport, weeklySummary, round1 } from '../lib/stats.js';
import EntryCard from '../components/EntryCard.jsx';
import { Empty, PersonDot, useApp } from '../components/ui.jsx';

function greeting() {
  const h = new Date().getHours();
  if (h < 5) return 'Доброй ночи';
  if (h < 12) return 'Доброе утро';
  if (h < 18) return 'Добрый день';
  return 'Добрый вечер';
}

export default function Today() {
  const { user, profile, partner, couple, entries, answers, openForm, setTab, installPrompt } = useApp();
  const today = todayStr();
  const todays = entries.filter((e) => e.day === today).sort((a, b) => b.created_at.localeCompare(a.created_at));
  const partnerToday = partner ? todays.filter((e) => e.user_id === partner.id) : [];
  const answeredToday = answers.some((a) => a.user_id === user.id && a.day === today);
  const week = weeklySummary(entries, user.id);
  const support = needsSupport(entries, user.id);

  return (
    <div className="screen">
      <header className="screen-head">
        <p className="muted">{formatDayLong(today)}</p>
        <h1>{greeting()}{profile.name ? `, ${profile.name}` : ''}</h1>
      </header>

      {!partner && couple?.invite_code && (
        <div className="card banner">
          <p>Ждём партнёра 💌 Отправь код приглашения:</p>
          <div className="invite-code">{couple.invite_code}</div>
          <button className="btn small" onClick={() => navigator.clipboard?.writeText(couple.invite_code)}>Скопировать</button>
        </div>
      )}

      {installPrompt && (
        <div className="card banner">
          <p>Установи GoodMood на телефон: так он будет открываться как приложение.</p>
          <button className="btn small primary" onClick={installPrompt}>Установить</button>
        </div>
      )}

      <section className="card quick">
        <h2>Как ты сейчас?</h2>
        <div className="quick-moods">
          {MOODS.map((m) => (
            <button key={m.v} className="quick-mood" style={{ '--c': m.color }} onClick={() => openForm({ day: today, mood: m.v })}>
              <span className="mood-circle" />
              <span>{m.label}</span>
            </button>
          ))}
        </div>
      </section>

      {partner && (
        <section className="card partner-card">
          <PersonDot color={partner.color} size={12} />
          {partnerToday.length ? (
            <p>
              <b>{partner.name || 'Партнёр'}</b> сегодня:{' '}
              {partnerToday.slice(0, 4).map((e) => (
                <span key={e.id} className="mini-mood" style={{ background: moodColor(e.mood) }} title={`${formatTime(e.created_at)} — ${moodLabel(e.mood)}`} />
              ))}
              <span className="muted"> {moodLabel(partnerToday[0].mood).toLowerCase()}, в {formatTime(partnerToday[0].created_at)}</span>
            </p>
          ) : (
            <p><b>{partner.name || 'Партнёр'}</b> <span className="muted">сегодня ещё ничего не отметил(а)</span></p>
          )}
        </section>
      )}

      {support && (
        <section className="card support">
          <h3>Похоже, последние дни даются тяжело 🫂</h3>
          <p>Ты не обязан(а) справляться в одиночку. Поговори с близким человеком{partner ? `, например с ${partner.name || 'партнёром'},` : ''} или со специалистом. Если совсем тяжело, позвони на телефон доверия в своей стране: там помогают бесплатно и анонимно.</p>
        </section>
      )}

      <button className="card question-teaser" onClick={() => setTab('question')}>
        <span className="muted">Вопрос дня</span>
        <b>{questionFor(today)}</b>
        <span className="muted">{answeredToday ? 'Ты уже ответил(а) ✓' : 'Ответить →'}</span>
      </button>

      <section>
        <h2 className="section-title">Сегодня</h2>
        {todays.length ? todays.map((e) => <EntryCard key={e.id} entry={e} />) : <Empty>Пока нет записей. Начни с одного нажатия выше 👆</Empty>}
      </section>

      {week && week.count >= 3 && (
        <section className="card">
          <h2>Твоя неделя</h2>
          <p>Среднее настроение: <b>{round1(week.avg)}</b> из 5 · записей: {week.count} · дней с записями за месяц: {activeDays(entries, user.id)}</p>
          {week.emotions.length > 0 && <p className="muted">Чаще всего: {week.emotions.map(([e]) => e.toLowerCase()).join(', ')}</p>}
        </section>
      )}
    </div>
  );
}
