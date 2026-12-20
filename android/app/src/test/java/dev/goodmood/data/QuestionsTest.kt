package dev.goodmood.data

import dev.goodmood.ui.QUESTIONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Вопрос дня на Android должен совпадать с вебом (src/lib/dates.js → questionIndex) */
class QuestionsTest {
    @Test
    fun sameIndexAsWeb() {
        // Значения посчитаны веб-версией
        val web = mapOf(
            "2026-12-19" to 6, "2026-12-20" to 7, "2026-12-21" to 211,
            "2026-12-22" to 57, "2027-06-01" to 184, "2028-02-29" to 262,
        )
        web.forEach { (day, idx) -> assertEquals(day, idx, Dates.questionIndex(day)) }
    }

    @Test
    fun noRepeatsWithinList() {
        assertEquals(351, QUESTIONS.size)
        var d = "2026-12-21"
        val seen = HashSet<Int>()
        repeat(QUESTIONS.size) { seen += Dates.questionIndex(d); d = Dates.addDays(d, 1) }
        assertEquals(QUESTIONS.size, seen.size)
        assertTrue(QUESTIONS.all { it.isNotBlank() })
    }
}
