import { QUESTIONS } from './constants.js';

const pad = (n) => String(n).padStart(2, '0');

export const toDayStr = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
export const todayStr = () => toDayStr(new Date());
export const parseDay = (s) => {
  const [y, m, d] = s.split('-').map(Number);
  return new Date(y, m - 1, d);
};
export const addDays = (s, n) => {
  const d = parseDay(s);
  d.setDate(d.getDate() + n);
  return toDayStr(d);
};
export const daysBetween = (a, b) => Math.round((parseDay(b) - parseDay(a)) / 86400000);

export const MONTHS = ['Январь', 'Февраль', 'Март', 'Апрель', 'Май', 'Июнь', 'Июль', 'Август',
  'Сентябрь', 'Октябрь', 'Ноябрь', 'Декабрь'];
export const MONTHS_GEN = ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа',
  'сентября', 'октября', 'ноября', 'декабря'];
export const MONTHS_SHORT = ['янв', 'фев', 'мар', 'апр', 'май', 'июн', 'июл', 'авг', 'сен', 'окт', 'ноя', 'дек'];
export const WEEKDAYS = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс'];
export const WEEKDAYS_FULL = ['понедельник', 'вторник', 'среда', 'четверг', 'пятница', 'суббота', 'воскресенье'];

// 0 = понедельник
export const weekdayIndex = (s) => (parseDay(s).getDay() + 6) % 7;

export function formatDayLong(s) {
  const d = parseDay(s);
  const t = todayStr();
  const prefix = s === t ? 'Сегодня, ' : s === addDays(t, -1) ? 'Вчера, ' : '';
  return `${prefix}${d.getDate()} ${MONTHS_GEN[d.getMonth()]}, ${WEEKDAYS_FULL[weekdayIndex(s)]}`;
}

export const formatDayShort = (s) => {
  const d = parseDay(s);
  return `${d.getDate()} ${MONTHS_GEN[d.getMonth()]}`;
};

export const formatTime = (iso) => {
  const d = new Date(iso);
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

// Матрица месяца, неделя с понедельника; null — пустые клетки
export function monthMatrix(year, month) {
  const first = new Date(year, month, 1);
  const offset = (first.getDay() + 6) % 7;
  const daysInMonth = new Date(year, month + 1, 0).getDate();
  const cells = Array(offset).fill(null);
  for (let d = 1; d <= daysInMonth; d++) cells.push(toDayStr(new Date(year, month, d)));
  while (cells.length % 7) cells.push(null);
  return cells;
}

/**
 * Вопрос дня. «Эпохи»: [с какого дня (дни с 1970-01-01), сколько первых вопросов, перемешивать ли].
 * До 21.12.2026 — 40 вопросов по кругу (так история ответов показывает те же вопросы).
 * С 21.12.2026 — все вопросы в перемешанном порядке, без повторов, пока список не кончится.
 * Добавляя вопросы: дописывать в КОНЕЦ shared/questions.json и добавлять новую эпоху с завтрашнего дня.
 * Та же формула на Android: data/Dates.kt → question.
 */
export const QUESTION_ERAS = [[-1e9, 40, false], [20808, 351, true]];
const mod = (a, n) => ((a % n) + n) % n;
export const questionIndex = (day) => {
  const e = Math.floor(parseDay(day).getTime() / 86400000 + 0.5); // дни с эпохи (как toEpochDay)
  let era = QUESTION_ERAS[0];
  for (const x of QUESTION_ERAS) if (e >= x[0]) era = x;
  const [, n, shuffle] = era;
  return shuffle ? mod(e * 7919 + 13, n) : mod(e, n);
};
export const questionFor = (day) => QUESTIONS[questionIndex(day)];
