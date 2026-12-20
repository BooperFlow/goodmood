package dev.goodmood.ui

import dev.goodmood.data.Dates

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

/** Цвета людей для записей: если оба выбрали один цвет, партнёру — другой (та же логика в вебе) */
fun personColors(me: dev.goodmood.data.Profile, partner: dev.goodmood.data.Profile?): Pair<String, String> {
    val m = me.color
    var p = partner?.color ?: "#999999"
    if (p.equals(m, ignoreCase = true)) p = PROFILE_COLORS.first { !it.equals(m, ignoreCase = true) }
    return m to p
}

/** Вопросы дня — общий список с вебом: shared/questions.json (кладётся в APK как ресурс) */
val QUESTIONS: List<String> by lazy {
    val txt = Dates::class.java.getResourceAsStream("/questions.json")!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
    org.json.JSONArray(txt).let { arr -> (0 until arr.length()).map { arr.getString(it) } }
}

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
