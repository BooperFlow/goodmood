package dev.goodmood.data

import dev.goodmood.ui.QUESTIONS
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Dates {
    val MONTHS = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август",
        "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
    val MONTHS_GEN = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа",
        "сентября", "октября", "ноября", "декабря")
    val MONTHS_SHORT = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
    val WEEKDAYS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    private val WEEKDAYS_FULL = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun today(): String = LocalDate.now().toString()
    fun parse(s: String): LocalDate = LocalDate.parse(s)
    fun addDays(s: String, n: Long) = parse(s).plusDays(n).toString()

    fun long(s: String): String {
        val d = parse(s)
        val t = LocalDate.now()
        val prefix = when (d) { t -> "Сегодня, "; t.minusDays(1) -> "Вчера, "; else -> "" }
        return "$prefix${d.dayOfMonth} ${MONTHS_GEN[d.monthValue - 1]}, ${WEEKDAYS_FULL[d.dayOfWeek.value - 1]}"
    }

    fun short(s: String): String = parse(s).let { "${it.dayOfMonth} ${MONTHS_GEN[it.monthValue - 1]}" }

    fun time(iso: String): String = runCatching {
        Instant.parse(normalizeIso(iso)).atZone(ZoneId.systemDefault()).format(timeFmt)
    }.getOrDefault("")

    fun instant(iso: String): Instant = runCatching { Instant.parse(normalizeIso(iso)) }.getOrDefault(Instant.EPOCH)

    // PostgREST отдаёт "2026-12-19T18:30:00.123456+00:00" — приводим к виду, понятному Instant
    private fun normalizeIso(iso: String) = iso.replace(" ", "T").let {
        if (it.endsWith("+00:00")) it.dropLast(6) + "Z" else it
    }

    /**
     * Вопрос дня — та же формула, что в вебе (src/lib/dates.js → questionIndex).
     * Эпохи: с какого дня, сколько первых вопросов, перемешивать ли. До 21.12.2026 —
     * 40 вопросов по кругу (история не меняется), дальше — все вперемешку без повторов.
     */
    private data class Era(val from: Long, val count: Int, val shuffle: Boolean)
    private val ERAS = listOf(Era(Long.MIN_VALUE, 40, false), Era(20808, 351, true))

    fun questionIndex(day: String): Int {
        val e = parse(day).toEpochDay()
        val era = ERAS.last { e >= it.from }
        return if (era.shuffle) Math.floorMod(e * 7919 + 13, era.count.toLong()).toInt()
        else Math.floorMod(e, era.count.toLong()).toInt()
    }

    fun question(day: String): String = QUESTIONS[questionIndex(day)]
}
