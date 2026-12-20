package dev.goodmood.data

import java.time.Instant
import java.time.ZoneId

/** Статистика «сон и настроение» (та же логика в вебе: src/lib/sleep.js → sleepStats) */
object SleepStats {
    data class Night(val day: String, val min: Int?, val report: SleepReport?, val mood: Double?)
    data class Bucket(val label: String, val n: Int, val avg: Double?)
    class Result(
        val count: Int, val paired: Int, val avg7: Double?, val avg30: Double?,
        val bedtime: Double?, val wake: Double?, val buckets: List<Bucket>, val best: Bucket?,
        val shortAvg: Double?, val shortN: Int, val enoughAvg: Double?, val enoughN: Int,
        val deepLow: Double?, val deepHigh: Double?, val last14: List<Night>,
    )

    private val BUCKETS = listOf(
        Triple("меньше 6 ч", 0, 360), Triple("6–7 ч", 360, 420), Triple("7–8 ч", 420, 480),
        Triple("8–9 ч", 480, 540), Triple("9 ч и больше", 540, Int.MAX_VALUE),
    )

    private fun avg(xs: List<Number>) = if (xs.isEmpty()) null else xs.sumOf { it.toDouble() } / xs.size

    /** Минуты от полуночи; fromNoon — для отбоя, чтобы 23:30 и 00:30 усреднялись правильно */
    private fun clockMin(iso: String, fromNoon: Boolean): Int {
        val t = Instant.parse(iso).atZone(ZoneId.systemDefault())
        var m = t.hour * 60 + t.minute
        if (fromNoon && m < 720) m += 1440
        return m
    }

    fun fmtClock(m: Double?): String = if (m == null) "—" else {
        val x = Math.round(m).toInt()
        "%02d:%02d".format((x / 60) % 24, x % 60)
    }

    fun compute(sleep: List<SleepReport>, entries: List<Entry>, userId: String): Result {
        val moods = entries.filter { it.userId == userId }.groupBy { it.day }.mapValues { (_, l) -> l.map { it.mood }.average() }
        val manual = entries.filter { it.userId == userId && it.details?.sleepHours != null }
            .groupBy { it.day }.mapValues { (_, l) -> Math.round(l.first().details!!.sleepHours!! * 60).toInt() }
        val nights = sleep.filter { it.userId == userId }.associate { it.day to Night(it.day, it.asleepMin, it, moods[it.day]) }.toMutableMap()
        manual.forEach { (d, m) -> if (d !in nights) nights[d] = Night(d, m, null, moods[d]) }
        val list = nights.values.sortedBy { it.day }
        val today = Dates.today()
        fun inLast(days: Long) = list.filter { it.day > Dates.addDays(today, -days) }
        val paired = list.filter { it.mood != null && it.min != null }
        val buckets = BUCKETS.map { (label, lo, hi) ->
            val b = paired.filter { it.min!! in lo until hi }
            Bucket(label, b.size, avg(b.map { it.mood!! }))
        }
        val withTimes = inLast(30).mapNotNull { it.report }
        val short = paired.filter { it.min!! < 420 }
        val enough = paired.filter { it.min!! >= 420 }
        val deep = paired.filter { it.report?.deepMin != null }
        val med = deep.map { it.report!!.deepMin!! }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
        return Result(
            count = list.size, paired = paired.size,
            avg7 = avg(inLast(7).mapNotNull { it.min }), avg30 = avg(inLast(30).mapNotNull { it.min }),
            bedtime = avg(withTimes.map { clockMin(it.start, true) }), wake = avg(withTimes.map { clockMin(it.end, false) }),
            buckets = buckets, best = buckets.filter { it.n >= 2 }.maxByOrNull { it.avg ?: 0.0 },
            shortAvg = avg(short.map { it.mood!! }), shortN = short.size,
            enoughAvg = avg(enough.map { it.mood!! }), enoughN = enough.size,
            deepLow = if (deep.size >= 6) avg(deep.filter { it.report!!.deepMin!! < med }.map { it.mood!! }) else null,
            deepHigh = if (deep.size >= 6) avg(deep.filter { it.report!!.deepMin!! >= med }.map { it.mood!! }) else null,
            last14 = (13 downTo 0).map { i ->
                val d = Dates.addDays(today, -i.toLong())
                nights[d] ?: Night(d, null, null, moods[d])
            },
        )
    }
}
