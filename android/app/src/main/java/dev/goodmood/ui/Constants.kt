package dev.goodmood.ui

import androidx.compose.ui.graphics.Color

data class Mood(val v: Int, val label: String, val color: Color)

val MOODS = listOf(
    Mood(1, "Очень плохо", Color(0xFF6E7FB8)),
    Mood(2, "Плохо", Color(0xFFA3B6DA)),
    Mood(3, "Нормально", Color(0xFFE8DBB8)),
    Mood(4, "Хорошо", Color(0xFFF3B27A)),
    Mood(5, "Отлично", Color(0xFFE9735A)),
)

fun moodOf(v: Double): Mood = MOODS[(Math.round(v).toInt().coerceIn(1, 5)) - 1]
fun moodColor(v: Double) = moodOf(v).color
fun moodColor(v: Int) = moodOf(v.toDouble()).color

val EMOTIONS_PLEASANT = listOf("Радость", "Спокойствие", "Благодарность", "Любовь", "Нежность", "Интерес",
    "Вдохновение", "Гордость", "Облегчение", "Надежда")
val EMOTIONS_UNPLEASANT = listOf("Усталость", "Грусть", "Тревога", "Раздражение", "Злость", "Обида",
    "Одиночество", "Страх", "Вина", "Стыд", "Скука", "Втыкаю", "Растерянность")

val TAGS = listOf("Работа", "Учёба", "Спорт", "Прогулка", "Друзья", "Семья", "Здоровье",
    "Погода", "Деньги", "Хобби", "Кофе", "Алкоголь", "Плохой сон")
val COUPLE_TAGS = listOf("Вместе весь день", "Свидание", "Близость", "Поездка", "Поссорились", "Помирились", "Скучаю")
val TOGETHER_TAGS = setOf("Вместе весь день", "Свидание", "Поездка", "Близость")

data class ReactionKind(val k: String, val emoji: String, val label: String)

val REACTIONS = listOf(
    ReactionKind("hug", "🤗", "Обнять"),
    ReactionKind("heart", "❤️", "Люблю"),
    ReactionKind("talk", "💬", "Поговорим?"),
    ReactionKind("proud", "✨", "Горжусь"),
    ReactionKind("tea", "☕", "Чай?"),
)

fun reactionEmoji(k: String) = REACTIONS.firstOrNull { it.k == k }?.emoji ?: "❤️"

data class Visibility(val k: String, val icon: String, val label: String, val hint: String)

val VISIBILITY = listOf(
    Visibility("shared", "👀", "Видно всё", "Партнёр видит настроение, эмоции и заметку"),
    Visibility("mood_only", "🎨", "Только цвет", "Партнёр видит лишь цвет настроения"),
    Visibility("private", "🔒", "Только мне", "Запись видишь только ты"),
)

val PROFILE_COLORS = listOf("#8B7CF6", "#E8618C", "#2FA394", "#EE9234", "#4A8BE6", "#C8553D")

fun parseHex(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(Color(0xFF8B7CF6))

// Тот же список и порядок, что в вебе (src/lib/constants.js) — вопрос дня совпадает
val QUESTIONS = listOf(
    "Что сегодня было приятного друг в друге?",
    "За что ты благодарен(на) партнёру на этой неделе?",
    "Какой момент сегодня хотелось бы повторить?",
    "Что тебя сегодня удивило?",
    "Что помогло тебе сегодня почувствовать себя лучше?",
    "Чего тебе сейчас больше всего хочется?",
    "О чём ты сегодня думал(а) чаще всего?",
    "Что из сказанного партнёром тебе запомнилось?",
    "Как бы ты описал(а) свой день одним словом?",
    "Что тебя сегодня порадовало, хоть немного?",
    "Чем ты гордишься за последнее время?",
    "Какую маленькую вещь партнёр может сделать, чтобы тебе стало теплее?",
    "Где бы ты хотел(а) оказаться вдвоём прямо сейчас?",
    "Что сегодня забрало больше всего сил?",
    "Какое воспоминание о нас всплыло недавно?",
    "Что ты хотел(а) бы попробовать вместе в ближайший месяц?",
    "Что тебе сейчас нужно от партнёра: совет, поддержка или просто послушать?",
    "Какая песня описывает твоё настроение сегодня?",
    "Что ты сделал(а) сегодня для себя?",
    "Какой была лучшая часть твоего дня?",
    "Что бы ты сказал(а) себе утреннему(ей)?",
    "Что в наших отношениях сейчас особенно радует?",
    "О чём ты давно хотел(а) поговорить?",
    "Что заставило тебя улыбнуться?",
    "Что тебя беспокоит и о чём партнёр может не знать?",
    "Какой маленький ритуал сделал бы наши дни лучше?",
    "Что новое ты узнал(а) сегодня?",
    "За что ты можешь похвалить себя сегодня?",
    "Какое у тебя желание на завтра?",
    "Когда ты в последний раз чувствовал(а) себя по-настоящему спокойно?",
    "Что ты ценишь в том, как мы решаем трудности?",
    "Какую черту партнёра ты бы хотел(а) перенять?",
    "Что сегодня было сложнее, чем казалось?",
    "Опиши идеальный выходной вдвоём",
    "Что тебя вдохновляет сейчас?",
    "Какую заботу ты сегодня почувствовал(а)?",
    "Что ты хотел(а) бы отпустить?",
    "Чего ты ждёшь с нетерпением?",
    "Какой момент этой недели хочется запомнить?",
    "Что для тебя значит «хороший день»?",
)

// ---------- Смешивание цветов (OKLab) ----------
// Цвет дня = смесь цветов всех записей за день. В OKLab смесь выглядит
// естественно (в RGB получилась бы грязно-серой). Та же формула в вебе: src/lib/colors.js

private fun toLinear(c: Float) = if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
private fun toSrgb(c: Float) = (if (c <= 0.0031308f) 12.92f * c else (1.055 * Math.pow(c.toDouble(), 1 / 2.4) - 0.055).toFloat()).coerceIn(0f, 1f)

private fun toOklab(c: Color): FloatArray {
    val r = toLinear(c.red); val g = toLinear(c.green); val b = toLinear(c.blue)
    val l = Math.cbrt((0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b))
    val m = Math.cbrt((0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b))
    val s = Math.cbrt((0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b))
    return floatArrayOf(
        (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s).toFloat(),
        (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s).toFloat(),
        (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s).toFloat(),
    )
}

private fun fromOklab(L: Float, A: Float, B: Float): Color {
    val l = Math.pow((L + 0.3963377774 * A + 0.2158037573 * B), 3.0)
    val m = Math.pow((L - 0.1055613458 * A - 0.0638541728 * B), 3.0)
    val s = Math.pow((L - 0.0894841775 * A - 1.2914855480 * B), 3.0)
    return Color(
        toSrgb((4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s).toFloat()),
        toSrgb((-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s).toFloat()),
        toSrgb((-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s).toFloat()),
    )
}

fun blendColors(colors: List<Color>): Color? {
    if (colors.isEmpty()) return null
    if (colors.size == 1) return colors[0]
    val labs = colors.map(::toOklab)
    return fromOklab(labs.map { it[0] }.average().toFloat(), labs.map { it[1] }.average().toFloat(), labs.map { it[2] }.average().toFloat())
}

/** Цвет дня из всех настроений за день (null — записей нет) */
fun blendMoods(moods: List<Int>): Color? = blendColors(moods.map { moodColor(it) })
