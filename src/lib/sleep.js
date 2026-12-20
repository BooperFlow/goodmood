// Отчёты о сне. Присылает Android-приложение (Health Connect ← Mi Fitness, Samsung Health и др.).
// Формат (тот же на Android: data/Sleep.kt):
// {start, end, asleep_min, deep_min, light_min, rem_min, awake_min, source}
import { addDays, formatTime, todayStr } from './dates.js';

export const fmtMin = (m) => {
  if (m == null) return '—';
  const h = Math.floor(m / 60), mm = Math.round(m % 60);
  return h ? (mm ? `${h} ч ${mm} мин` : `${h} ч`) : `${mm} мин`;
};

/** Последний отчёт человека: за сегодня, иначе за вчера */
export function lastNight(sleep, userId) {
  const t = todayStr(), y = addDays(t, -1);
  return sleep.find((s) => s.user_id === userId && s.day === t) ?? sleep.find((s) => s.user_id === userId && s.day === y) ?? null;
}

export function sleepSummary(s) {
  const parts = [];
  if (s.start && s.end) parts.push(`${formatTime(s.start)}–${formatTime(s.end)}`);
  const st = [['глубокий', s.deep_min], ['лёгкий', s.light_min], ['REM', s.rem_min], ['пробуждения', s.awake_min]]
    .filter(([, v]) => v != null && v > 0).map(([k, v]) => `${k} ${fmtMin(v)}`);
  return { time: parts.join(''), stages: st.join(' · ') };
}

/** Короткая оценка: 7–9 ч — норма */
export const sleepMark = (m) => (m == null ? '' : m < 6 * 60 ? '😪' : m < 7 * 60 ? '🙂' : m <= 9.5 * 60 ? '😌' : '🛌');
