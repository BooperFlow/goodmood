export const MOODS = [
  { v: 1, label: 'Очень плохо', color: '#6E7FB8' },
  { v: 2, label: 'Плохо', color: '#A3B6DA' },
  { v: 3, label: 'Нормально', color: '#E8DBB8' },
  { v: 4, label: 'Хорошо', color: '#F3B27A' },
  { v: 5, label: 'Отлично', color: '#E9735A' },
];

export const moodColor = (v) => (v ? MOODS[Math.min(5, Math.max(1, Math.round(v))) - 1].color : null);
export const moodLabel = (v) => (v ? MOODS[Math.min(5, Math.max(1, Math.round(v))) - 1].label : '');

export const EMOTIONS = {
  pleasant: ['Радость', 'Спокойствие', 'Благодарность', 'Любовь', 'Нежность', 'Интерес',
    'Вдохновение', 'Гордость', 'Облегчение', 'Надежда'],
  unpleasant: ['Усталость', 'Грусть', 'Тревога', 'Раздражение', 'Злость', 'Обида',
    'Одиночество', 'Страх', 'Вина', 'Стыд', 'Скука', 'Втыкаю', 'Растерянность'],
};

export const TAGS = ['Работа', 'Учёба', 'Спорт', 'Прогулка', 'Друзья', 'Семья', 'Здоровье',
  'Погода', 'Деньги', 'Хобби', 'Кофе', 'Алкоголь', 'Плохой сон'];

export const COUPLE_TAGS = ['Вместе весь день', 'Свидание', 'Близость', 'Поездка',
  'Поссорились', 'Помирились', 'Скучаю'];

export const TOGETHER_TAGS = ['Вместе весь день', 'Свидание', 'Поездка', 'Близость'];

export const REACTIONS = [
  { k: 'hug', e: '🤗', label: 'Обнять' },
  { k: 'heart', e: '❤️', label: 'Люблю' },
  { k: 'talk', e: '💬', label: 'Поговорим?' },
  { k: 'proud', e: '✨', label: 'Горжусь' },
  { k: 'tea', e: '☕', label: 'Чай?' },
];
export const reactionEmoji = (k) => REACTIONS.find((r) => r.k === k)?.e ?? '❤️';

export const VISIBILITY = [
  { k: 'shared', icon: '👀', label: 'Видно всё', hint: 'Партнёр видит настроение, эмоции и заметку' },
  { k: 'mood_only', icon: '🎨', label: 'Только цвет', hint: 'Партнёр видит лишь цвет настроения' },
  { k: 'private', icon: '🔒', label: 'Только мне', hint: 'Запись видишь только ты' },
];

export const PROFILE_COLORS = ['#8B7CF6', '#E8618C', '#2FA394', '#EE9234', '#4A8BE6', '#C8553D'];

/** Цвета людей для записей: если оба выбрали один цвет, партнёру — другой (та же логика на Android) */
export function personColors(me, partner) {
  const m = me?.color ?? PROFILE_COLORS[0];
  let p = partner?.color ?? '#999999';
  if (p.toLowerCase() === m.toLowerCase()) p = PROFILE_COLORS.find((c) => c.toLowerCase() !== m.toLowerCase());
  return { me: m, partner: p };
}

// Вопросы дня — общий список с Android: shared/questions.json
export { default as QUESTIONS } from '../../shared/questions.json';
