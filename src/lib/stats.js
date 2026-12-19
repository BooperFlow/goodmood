import { addDays, todayStr, weekdayIndex } from './dates.js';
import { TOGETHER_TAGS } from './constants.js';

export const avg = (xs) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null);
export const round1 = (x) => (x == null ? null : Math.round(x * 10) / 10);

/** day → { [userId]: средний балл } */
export function dayAverages(entries) {
  const acc = new Map();
  for (const e of entries) {
    if (!acc.has(e.day)) acc.set(e.day, {});
    const d = acc.get(e.day);
    (d[e.user_id] ??= []).push(e.mood);
  }
  const out = new Map();
  for (const [day, byUser] of acc) {
    const o = {};
    for (const [u, ms] of Object.entries(byUser)) o[u] = avg(ms);
    out.set(day, o);
  }
  return out;
}

export function inPeriod(entries, days) {
  if (!days) return entries;
  const from = addDays(todayStr(), -(days - 1));
  return entries.filter((e) => e.day >= from);
}

export function topCounts(lists, limit = 6) {
  const m = new Map();
  for (const list of lists) for (const x of list) m.set(x, (m.get(x) ?? 0) + 1);
  return [...m.entries()].sort((a, b) => b[1] - a[1]).slice(0, limit);
}

export function distribution(entries) {
  const d = [0, 0, 0, 0, 0];
  for (const e of entries) d[e.mood - 1]++;
  return d;
}

/** Влияние тегов: среднее настроение в дни с тегом и без */
export function tagImpact(entries, minDays = 3) {
  const days = new Map(); // day -> { moods: [], tags: Set }
  for (const e of entries) {
    if (!days.has(e.day)) days.set(e.day, { moods: [], tags: new Set() });
    const d = days.get(e.day);
    d.moods.push(e.mood);
    for (const t of e.details?.tags ?? []) d.tags.add(t);
  }
  const all = [...days.values()].map((d) => ({ m: avg(d.moods), tags: d.tags }));
  const tags = new Set(all.flatMap((d) => [...d.tags]));
  const out = [];
  for (const t of tags) {
    const withT = all.filter((d) => d.tags.has(t)).map((d) => d.m);
    const without = all.filter((d) => !d.tags.has(t)).map((d) => d.m);
    if (withT.length >= minDays && without.length >= minDays) {
      out.push({ tag: t, with: avg(withT), without: avg(without), diff: avg(withT) - avg(without), n: withT.length });
    }
  }
  return out.sort((a, b) => Math.abs(b.diff) - Math.abs(a.diff));
}

export function sleepBuckets(entries) {
  const buckets = [
    { label: 'меньше 6 ч', test: (h) => h < 6, moods: [] },
    { label: '6–8 ч', test: (h) => h >= 6 && h < 8, moods: [] },
    { label: '8 ч и больше', test: (h) => h >= 8, moods: [] },
  ];
  for (const e of entries) {
    const h = e.details?.sleep_hours;
    if (h == null) continue;
    buckets.find((b) => b.test(Number(h))).moods.push(e.mood);
  }
  return buckets.map((b) => ({ label: b.label, avg: avg(b.moods), n: b.moods.length }));
}

export function weekdayPattern(entries) {
  const w = Array.from({ length: 7 }, () => []);
  for (const e of entries) w[weekdayIndex(e.day)].push(e.mood);
  return w.map((ms) => ({ avg: avg(ms), n: ms.length }));
}

export function pearson(xs, ys) {
  const n = xs.length;
  if (n < 7) return null;
  const mx = avg(xs);
  const my = avg(ys);
  let num = 0;
  let dx = 0;
  let dy = 0;
  for (let i = 0; i < n; i++) {
    num += (xs[i] - mx) * (ys[i] - my);
    dx += (xs[i] - mx) ** 2;
    dy += (ys[i] - my) ** 2;
  }
  if (!dx || !dy) return null;
  return num / Math.sqrt(dx * dy);
}

/** Статистика пары */
export function coupleStats(entries, meId, partnerId) {
  const byDay = dayAverages(entries);
  const xs = [];
  const ys = [];
  let bothLow = 0;
  let bothGood = 0;
  for (const v of byDay.values()) {
    if (v[meId] != null && v[partnerId] != null) {
      xs.push(v[meId]);
      ys.push(v[partnerId]);
      if (v[meId] <= 2 && v[partnerId] <= 2) bothLow++;
      if (v[meId] >= 4 && v[partnerId] >= 4) bothGood++;
    }
  }
  // «вместе» — если хоть один отметил совместный тег в этот день
  const togetherDays = new Set(
    entries.filter((e) => (e.details?.tags ?? []).some((t) => TOGETHER_TAGS.includes(t))).map((e) => e.day),
  );
  const effect = (uid) => {
    const mine = entries.filter((e) => e.user_id === uid);
    const t = mine.filter((e) => togetherDays.has(e.day)).map((e) => e.mood);
    const o = mine.filter((e) => !togetherDays.has(e.day)).map((e) => e.mood);
    return t.length >= 2 && o.length >= 2 ? { together: avg(t), apart: avg(o) } : null;
  };
  return {
    commonDays: xs.length,
    correlation: pearson(xs, ys),
    bothLow,
    bothGood,
    togetherDays: togetherDays.size,
    together: { me: effect(meId), partner: effect(partnerId) },
  };
}

/** Сколько дней из последних N есть записи (без «штрафных» серий) */
export function activeDays(entries, userId, n = 30) {
  const from = addDays(todayStr(), -(n - 1));
  return new Set(entries.filter((e) => e.user_id === userId && e.day >= from).map((e) => e.day)).size;
}

export function weeklySummary(entries, userId) {
  const mine = inPeriod(entries.filter((e) => e.user_id === userId), 7);
  if (!mine.length) return null;
  const byDay = new Map();
  for (const e of mine) (byDay.get(e.day) ?? byDay.set(e.day, []).get(e.day)).push(e.mood);
  const days = [...byDay.entries()].map(([day, ms]) => ({ day, avg: avg(ms) }));
  days.sort((a, b) => b.avg - a.avg);
  return {
    avg: avg(mine.map((e) => e.mood)),
    best: days[0],
    worst: days.length > 1 ? days[days.length - 1] : null,
    emotions: topCounts(mine.map((e) => e.details?.emotions ?? []), 3),
    count: mine.length,
  };
}

/** Мягкий сигнал: долго тяжело */
export function needsSupport(entries, userId) {
  const recent = inPeriod(entries.filter((e) => e.user_id === userId), 10);
  const days = new Set(recent.map((e) => e.day));
  return days.size >= 5 && avg(recent.map((e) => e.mood)) <= 1.8;
}
