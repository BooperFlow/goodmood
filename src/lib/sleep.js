// Отчёты о сне. Источники: архивы Samsung Health / Zepp Life (src/lib/healthImport.js) и Health Connect на Android.
// Формат отчёта (тот же на Android: data/Sleep.kt):
// {start, end, asleep_min, deep_min, light_min, rem_min, awake_min, source, score}
// day — дата пробуждения.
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
  const time = s.start && s.end ? `${formatTime(s.start)}–${formatTime(s.end)}` : '';
  const stages = [['глубокий', s.deep_min], ['лёгкий', s.light_min], ['REM', s.rem_min], ['пробуждения', s.awake_min]]
    .filter(([, v]) => v != null && v > 0).map(([k, v]) => `${k} ${fmtMin(v)}`).join(' · ');
  return { time, stages };
}

/** Короткая оценка: 7–9,5 ч — норма */
export const sleepMark = (m) => (m == null ? '' : m < 6 * 60 ? '😪' : m < 7 * 60 ? '🙂' : m <= 9.5 * 60 ? '😌' : '🛌');

// ---------- Ночи из отдельных отрезков сна ----------
const HOUR = 3600 * 1000;
const isoDay = (ms, offsetMin) => new Date(ms + offsetMin * 60000).toISOString().slice(0, 10);
const mins = (a, b) => Math.round((b - a) / 60000);

/**
 * sessions: [{start, end (мс), offsetMin, stages: [{start, end, type: deep|light|rem|awake|sleep}], source, score}]
 * Группируем по дате пробуждения; ночь = самый длинный отрезок + соседние (разрыв до часа).
 * Та же логика на Android: data/Sleep.kt → buildNights.
 */
export function buildNights(sessions) {
  const byDay = new Map();
  for (const s of sessions) {
    if (!(s.end > s.start)) continue;
    const d = isoDay(s.end, s.offsetMin);
    if (!byDay.has(d)) byDay.set(d, []);
    byDay.get(d).push(s);
  }
  const out = [];
  for (const [day, list] of byDay) {
    const main = list.reduce((a, b) => (b.end - b.start > a.end - a.start ? b : a));
    const night = [main];
    let from = main.start, to = main.end, grew = true;
    while (grew) {
      grew = false;
      for (const r of list) {
        if (night.includes(r) || r.end + HOUR < from || r.start - HOUR > to) continue;
        night.push(r); grew = true;
        from = Math.min(from, r.start); to = Math.max(to, r.end);
      }
    }
    const sum = (types) => night.reduce((n, s) => n + (s.stages ?? [])
      .filter((st) => types.includes(st.type)).reduce((m, st) => m + mins(st.start, st.end), 0), 0);
    const deep = sum(['deep']), light = sum(['light']), rem = sum(['rem']), plain = sum(['sleep']), awake = sum(['awake']);
    const hasStages = night.some((s) => s.stages?.length);
    const total = night.reduce((n, s) => n + mins(s.start, s.end), 0);
    const asleep = deep + light + rem + plain || Math.max(0, total - awake);
    const detailed = hasStages && deep + light + rem > 0;
    const scores = night.map((s) => s.score).filter((v) => v != null);
    out.push({
      day, start: new Date(from).toISOString(), end: new Date(to).toISOString(), asleep_min: asleep,
      deep_min: detailed ? deep : null, light_min: detailed ? light : null, rem_min: detailed ? rem : null,
      awake_min: hasStages ? awake : null, source: main.source ?? null,
      score: scores.length ? Math.max(...scores) : null,
    });
  }
  return out.sort((a, b) => a.day.localeCompare(b.day));
}

// ---------- Статистика «сон и настроение» ----------
const avg = (a) => (a.length ? a.reduce((s, x) => s + x, 0) / a.length : null);

export const SLEEP_BUCKETS = [
  ['меньше 6 ч', 0, 360], ['6–7 ч', 360, 420], ['7–8 ч', 420, 480], ['8–9 ч', 480, 540], ['9 ч и больше', 540, 1e9],
];

/** Минуты от полудня — чтобы среднее время отбоя не ломалось на полуночи */
function clockMin(iso, fromNoon) {
  const d = new Date(iso);
  let m = d.getHours() * 60 + d.getMinutes();
  if (fromNoon && m < 12 * 60) m += 24 * 60;
  return m;
}
export const fmtClock = (m) => (m == null ? '—' : `${String(Math.floor(m / 60) % 24).padStart(2, '0')}:${String(Math.round(m % 60)).padStart(2, '0')}`);

/**
 * Ночи человека (отчёты + сон, указанный вручную в записях, если отчёта за день нет)
 * и среднее настроение в день пробуждения.
 */
export function sleepStats(sleep, entries, userId) {
  const reports = sleep.filter((s) => s.user_id === userId);
  const moods = new Map();
  const manual = new Map();
  for (const e of entries) {
    if (e.user_id !== userId) continue;
    if (!moods.has(e.day)) moods.set(e.day, []);
    moods.get(e.day).push(e.mood);
    const h = e.details?.sleep_hours;
    if (h != null && !manual.has(e.day)) manual.set(e.day, Math.round(Number(h) * 60));
  }
  const nights = new Map(reports.map((r) => [r.day, { day: r.day, min: r.asleep_min, r }]));
  for (const [day, min] of manual) if (!nights.has(day)) nights.set(day, { day, min, r: null });
  const list = [...nights.values()].sort((a, b) => a.day.localeCompare(b.day));
  for (const n of list) n.mood = avg(moods.get(n.day) ?? []);

  const today = todayStr();
  const inLast = (days) => list.filter((n) => n.day > addDays(today, -days));
  const paired = list.filter((n) => n.mood != null);
  const buckets = SLEEP_BUCKETS.map(([label, lo, hi]) => {
    const b = paired.filter((n) => n.min >= lo && n.min < hi);
    return { label, n: b.length, avg: avg(b.map((x) => x.mood)) };
  });
  const withTimes = inLast(30).filter((n) => n.r?.start);
  const short = paired.filter((n) => n.min < 420), enough = paired.filter((n) => n.min >= 420);
  const best = buckets.filter((b) => b.n >= 2).sort((a, b) => b.avg - a.avg)[0] ?? null;
  const deepNights = paired.filter((n) => n.r?.deep_min != null);
  const deepMed = deepNights.map((n) => n.r.deep_min).sort((a, b) => a - b)[Math.floor(deepNights.length / 2)];
  return {
    list,
    count: list.length,
    paired: paired.length,
    avg7: avg(inLast(7).map((n) => n.min)),
    avg30: avg(inLast(30).map((n) => n.min)),
    bedtime: avg(withTimes.map((n) => clockMin(n.r.start, true))),
    wake: avg(withTimes.map((n) => clockMin(n.r.end, false))),
    buckets,
    best,
    shortAvg: avg(short.map((n) => n.mood)), shortN: short.length,
    enoughAvg: avg(enough.map((n) => n.mood)), enoughN: enough.length,
    deepLow: deepNights.length >= 6 ? avg(deepNights.filter((n) => n.r.deep_min < deepMed).map((n) => n.mood)) : null,
    deepHigh: deepNights.length >= 6 ? avg(deepNights.filter((n) => n.r.deep_min >= deepMed).map((n) => n.mood)) : null,
    last14: Array.from({ length: 14 }, (_, i) => {
      const day = addDays(today, i - 13);
      return nights.get(day) ? { ...nights.get(day), mood: avg(moods.get(day) ?? []) } : { day, min: null, mood: avg(moods.get(day) ?? []) };
    }),
  };
}
