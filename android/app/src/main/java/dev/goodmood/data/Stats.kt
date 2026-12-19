package dev.goodmood.data

import dev.goodmood.ui.TOGETHER_TAGS
import kotlin.math.abs
import kotlin.math.sqrt

object Stats {
    fun avg(xs: Collection<Number>): Double? = if (xs.isEmpty()) null else xs.sumOf { it.toDouble() } / xs.size
    fun r1(x: Double?): String = if (x == null) "—" else String.format(java.util.Locale.US, "%.1f", x)

    /** day → (userId → средний балл) */
    fun dayAverages(entries: List<Entry>): Map<String, Map<String, Double>> =
        entries.groupBy { it.day }.mapValues { (_, list) ->
            list.groupBy { it.userId }.mapValues { (_, es) -> es.map { it.mood }.average() }
        }

    fun inPeriod(entries: List<Entry>, days: Int): List<Entry> {
        if (days == 0) return entries
        val from = Dates.addDays(Dates.today(), -(days - 1).toLong())
        return entries.filter { it.day >= from }
    }

    fun distribution(entries: List<Entry>): IntArray = IntArray(5).also { d -> entries.forEach { d[it.mood - 1]++ } }

    fun topCounts(lists: List<List<String>>, limit: Int): List<Pair<String, Int>> =
        lists.flatten().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }

    data class TagImpact(val tag: String, val with: Double, val without: Double, val n: Int) {
        val diff get() = with - without
    }

    fun tagImpact(entries: List<Entry>, minDays: Int = 3): List<TagImpact> {
        val days = entries.groupBy { it.day }.map { (_, es) ->
            es.map { it.mood }.average() to es.flatMap { it.details?.tags.orEmpty() }.toSet()
        }
        val tags = days.flatMap { it.second }.toSet()
        return tags.mapNotNull { t ->
            val w = days.filter { t in it.second }.map { it.first }
            val wo = days.filter { t !in it.second }.map { it.first }
            if (w.size >= minDays && wo.size >= minDays) TagImpact(t, w.average(), wo.average(), w.size) else null
        }.sortedByDescending { abs(it.diff) }
    }

    data class Bucket(val label: String, val avg: Double?, val n: Int)

    fun sleepBuckets(entries: List<Entry>): List<Bucket> {
        val b = listOf("меньше 6 ч" to mutableListOf<Int>(), "6–8 ч" to mutableListOf(), "8 ч и больше" to mutableListOf())
        for (e in entries) {
            val h = e.details?.sleepHours ?: continue
            b[if (h < 6) 0 else if (h < 8) 1 else 2].second.add(e.mood)
        }
        return b.map { Bucket(it.first, avg(it.second), it.second.size) }
    }

    fun weekdayPattern(entries: List<Entry>): List<Double?> {
        val w = List(7) { mutableListOf<Int>() }
        entries.forEach { w[Dates.parse(it.day).dayOfWeek.value - 1].add(it.mood) }
        return w.map { avg(it) }
    }

    private fun pearson(xs: List<Double>, ys: List<Double>): Double? {
        if (xs.size < 7) return null
        val mx = xs.average(); val my = ys.average()
        var num = 0.0; var dx = 0.0; var dy = 0.0
        for (i in xs.indices) {
            num += (xs[i] - mx) * (ys[i] - my)
            dx += (xs[i] - mx) * (xs[i] - mx)
            dy += (ys[i] - my) * (ys[i] - my)
        }
        if (dx == 0.0 || dy == 0.0) return null
        return num / sqrt(dx * dy)
    }

    data class Effect(val together: Double, val apart: Double)
    data class Couple(
        val commonDays: Int, val correlation: Double?, val bothLow: Int, val bothGood: Int,
        val togetherDays: Int, val me: Effect?, val partner: Effect?,
    )

    fun couple(entries: List<Entry>, meId: String, partnerId: String): Couple {
        val xs = mutableListOf<Double>(); val ys = mutableListOf<Double>()
        var low = 0; var good = 0
        for (v in dayAverages(entries).values) {
            val a = v[meId] ?: continue
            val b = v[partnerId] ?: continue
            xs += a; ys += b
            if (a <= 2 && b <= 2) low++
            if (a >= 4 && b >= 4) good++
        }
        val together = entries.filter { e -> e.details?.tags.orEmpty().any { it in TOGETHER_TAGS } }.map { it.day }.toSet()
        fun effect(uid: String): Effect? {
            val mine = entries.filter { it.userId == uid }
            val t = mine.filter { it.day in together }.map { it.mood }
            val o = mine.filter { it.day !in together }.map { it.mood }
            return if (t.size >= 2 && o.size >= 2) Effect(t.average(), o.average()) else null
        }
        return Couple(xs.size, pearson(xs, ys), low, good, together.size, effect(meId), effect(partnerId))
    }

    fun activeDays(entries: List<Entry>, uid: String, n: Int = 30): Int {
        val from = Dates.addDays(Dates.today(), -(n - 1).toLong())
        return entries.filter { it.userId == uid && it.day >= from }.map { it.day }.toSet().size
    }

    fun needsSupport(entries: List<Entry>, uid: String): Boolean {
        val recent = inPeriod(entries.filter { it.userId == uid }, 10)
        return recent.map { it.day }.toSet().size >= 5 && (avg(recent.map { it.mood }) ?: 5.0) <= 1.8
    }
}
