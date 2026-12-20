package dev.goodmood.data

import android.content.Context
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Автоматический разбор сна. Всегда работает по правилам (на телефоне, мгновенно).
 * Если на телефоне есть Gemini Nano (Galaxy S24/S25, Pixel 8/9 и др.), он поверх этого
 * пишет живой разбор. Всё считается на устройстве: данные о сне никуда не отправляются.
 */
object SleepAnalysis {
    private const val TARGET = 450 // 7,5 ч — ориентир для «недосыпа»

    /** Факты о сне человека: из них и правила, и подсказка для Gemini Nano */
    class Facts(
        val last: SleepReport?, val lastMood: Double?,
        val avg30: Double?, val avg7: Double?, val nights7: Int,
        val debt7: Int?, val bedSpread: Int?, val bedtime: Double?, val wake: Double?,
        val deepPct: Int?, val remPct: Int?, val awake: Int?,
        val shortAvg: Double?, val enoughAvg: Double?, val bestBucket: String?,
        val trend: Int?, // разница средних: последние 7 ночей минус предыдущие 7, мин
    )

    private fun clock(iso: String, fromNoon: Boolean): Int {
        val t = Instant.parse(iso).atZone(ZoneId.systemDefault())
        var m = t.hour * 60 + t.minute
        if (fromNoon && m < 720) m += 1440
        return m
    }

    fun facts(sleep: List<SleepReport>, entries: List<Entry>, userId: String): Facts? {
        val mine = sleep.filter { it.userId == userId }.sortedBy { it.day }
        if (mine.isEmpty()) return null
        val st = SleepStats.compute(sleep, entries, userId)
        val today = Dates.today()
        val last = mine.lastOrNull { it.day >= Dates.addDays(today, -1) }
        val week = mine.filter { it.day > Dates.addDays(today, -7) }
        val prevWeek = mine.filter { it.day > Dates.addDays(today, -14) && it.day <= Dates.addDays(today, -7) }
        val beds = mine.filter { it.day > Dates.addDays(today, -30) }.map { clock(it.start, true) }
        val spread = if (beds.size >= 4) beds.average().let { m -> sqrt(beds.sumOf { (it - m) * (it - m) } / beds.size).roundToInt() } else null
        val staged = last?.takeIf { it.deepMin != null && it.asleepMin > 0 }
        val mood = entries.filter { it.userId == userId && it.day == last?.day }.map { it.mood }.takeIf { it.isNotEmpty() }?.average()
        return Facts(
            last = last, lastMood = mood, avg30 = st.avg30, avg7 = st.avg7, nights7 = week.size,
            debt7 = if (week.size >= 3) week.sumOf { TARGET - it.asleepMin } else null,
            bedSpread = spread, bedtime = st.bedtime, wake = st.wake,
            deepPct = staged?.let { 100 * it.deepMin!! / it.asleepMin }, remPct = staged?.remMin?.let { 100 * it / staged.asleepMin },
            awake = last?.awakeMin,
            shortAvg = st.shortAvg.takeIf { st.shortN >= 2 && st.enoughN >= 2 }, enoughAvg = st.enoughAvg.takeIf { st.shortN >= 2 && st.enoughN >= 2 },
            bestBucket = st.best?.label,
            trend = if (week.size >= 3 && prevWeek.size >= 3) (week.map { it.asleepMin }.average() - prevWeek.map { it.asleepMin }.average()).roundToInt() else null,
        )
    }

    /** Разбор по правилам: короткие понятные пункты */
    fun rules(f: Facts): List<String> = buildList {
        f.last?.let { l ->
            val vs = f.avg30?.let { (l.asleepMin - it).roundToInt() }
            add(when {
                vs == null || abs(vs) < 20 -> "Прошлой ночью ${fmtMinutes(l.asleepMin)} сна — как обычно."
                vs > 0 -> "Прошлой ночью ${fmtMinutes(l.asleepMin)} — на ${fmtMinutes(vs)} больше обычного 👍"
                else -> "Прошлой ночью ${fmtMinutes(l.asleepMin)} — на ${fmtMinutes(-vs)} меньше обычного."
            })
            if (f.deepPct != null) add(when {
                f.deepPct < 10 -> "Глубокого сна мало (${f.deepPct}%, норма около 13–23%). Помогают прохлада в спальне и меньше экрана перед сном."
                f.deepPct > 25 -> "Много глубокого сна (${f.deepPct}%) — тело хорошо восстанавливалось."
                else -> "Глубокий сон в норме (${f.deepPct}%)."
            })
            if ((f.awake ?: 0) >= 45) add("Пробуждения заняли ${fmtMinutes(f.awake)} — сон был беспокойным.")
        }
        f.debt7?.let { d ->
            if (d >= 120) add("За неделю недосып около ${fmtMinutes(d)} (если ориентироваться на 7,5 ч). Пара ранних отбоев его сгладит.")
            else if (d <= -120) add("За неделю ты спал(а) с запасом — отлично.")
        }
        f.bedSpread?.let { s ->
            if (s >= 60) add("Время отбоя гуляет примерно на ±${fmtMinutes(s)}. Ровный режим обычно даёт более бодрые утра.")
            else if (s <= 30) add("Режим стабильный: отбой почти всегда в одно время (около ${SleepStats.fmtClock(f.bedtime)}).")
        }
        f.trend?.let { t ->
            if (t >= 30) add("За последнюю неделю сна стало больше на ${fmtMinutes(t)} в среднем.")
            else if (t <= -30) add("За последнюю неделю сна стало меньше на ${fmtMinutes(-t)} в среднем.")
        }
        if (f.shortAvg != null && f.enoughAvg != null && f.enoughAvg - f.shortAvg >= 0.3)
            add("После ночей короче 7 ч настроение ниже (${Stats.r1(f.shortAvg)} против ${Stats.r1(f.enoughAvg)}). Сон заметно влияет на твой день.")
    }

    /** Факты текстом — для Gemini Nano */
    private fun describe(f: Facts, name: String): String = buildString {
        appendLine("Человек: $name.")
        f.last?.let { l ->
            append("Прошлая ночь: сон ${fmtMinutes(l.asleepMin)}, ${Dates.time(l.start)}–${Dates.time(l.end)}")
            l.deepMin?.let { append(", глубокий ${fmtMinutes(it)}") }
            l.remMin?.let { append(", REM ${fmtMinutes(it)}") }
            l.awakeMin?.let { append(", пробуждения ${fmtMinutes(it)}") }
            l.score?.let { append(", оценка сна $it из 100") }
            appendLine(".")
        }
        f.lastMood?.let { appendLine("Настроение в этот день: ${Stats.r1(it)} из 5.") }
        f.avg30?.let { appendLine("Средний сон за 30 дней: ${fmtMinutes(it.roundToInt())}.") }
        f.avg7?.let { appendLine("Средний сон за 7 дней: ${fmtMinutes(it.roundToInt())} (${f.nights7} ночей).") }
        f.bedtime?.let { appendLine("Обычный отбой ${SleepStats.fmtClock(it)}, подъём ${SleepStats.fmtClock(f.wake)}.") }
        f.bedSpread?.let { appendLine("Разброс времени отбоя: ±${fmtMinutes(it)}.") }
        f.debt7?.let { appendLine("Недосып за неделю относительно 7,5 ч: ${fmtMinutes(it)}" + if (it < 0) " (то есть спал больше)." else ".") }
        if (f.shortAvg != null && f.enoughAvg != null)
            appendLine("Среднее настроение после ночей короче 7 ч: ${Stats.r1(f.shortAvg)}, после 7 ч и больше: ${Stats.r1(f.enoughAvg)}.")
        f.bestBucket?.let { appendLine("Лучшее настроение бывает после сна $it.") }
    }

    // ---------- Gemini Nano ----------

    enum class Nano { Ready, Downloadable, Downloading, Unavailable }

    suspend fun nanoStatus(): Nano = runCatching {
        Generation.getClient().use { m ->
            when (m.checkStatus()) {
                FeatureStatus.AVAILABLE -> Nano.Ready
                FeatureStatus.DOWNLOADABLE -> Nano.Downloadable
                FeatureStatus.DOWNLOADING -> Nano.Downloading
                else -> Nano.Unavailable
            }
        }
    }.getOrDefault(Nano.Unavailable)

    /** Скачать модель (через системный AICore). @return true — готово */
    suspend fun downloadNano(onProgress: (Long) -> Unit = {}): Boolean = runCatching {
        var ok = false
        Generation.getClient().use { m ->
            m.download().collect { s ->
                when (s) {
                    is DownloadStatus.DownloadProgress -> onProgress(s.totalBytesDownloaded)
                    is DownloadStatus.DownloadCompleted -> ok = true
                    is DownloadStatus.DownloadFailed -> ok = false
                    else -> {}
                }
            }
        }
        ok
    }.getOrDefault(false)

    private inline fun <T> com.google.mlkit.genai.prompt.GenerativeModel.use(block: (com.google.mlkit.genai.prompt.GenerativeModel) -> T): T =
        try { block(this) } finally { runCatching { close() } }

    /** Живой разбор от Gemini Nano. null — модели нет или ответ не годится (тогда показываем правила) */
    suspend fun nano(f: Facts, name: String): String? {
        if (nanoStatus() != Nano.Ready) return null
        val prompt = """
Ты — заботливый помощник в дневнике настроения для пары. По данным о сне напиши короткий разбор на русском языке:
2–3 предложения о том, как человек спит и как сон связан с его настроением, и один конкретный мягкий совет.
Обращайся на «ты», тепло и без лишних слов. Не ставь диагнозов и не придумывай цифр, которых нет в данных. Без markdown и списков.

Данные:
${describe(f, name)}
""".trim()
        return runCatching {
            Generation.getClient().use { m ->
                withTimeout(45_000) { m.generateContent(prompt) }.candidates.firstOrNull()?.text?.trim()
            }
        }.getOrNull()?.takeIf { t ->
            // Модель иногда отвечает не по-русски — тогда лучше правила
            t.length in 40..1200 && t.count { it in 'а'..'я' || it in 'А'..'Я' } > t.count { it in 'a'..'z' || it in 'A'..'Z' } * 3
        }
    }

    // ---------- Кэш: разбор от Nano пересчитываем, только когда данные поменялись ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sleep_ai", Context.MODE_PRIVATE)

    fun cached(ctx: Context, key: String): String? = prefs(ctx).getString("text_$key", null)

    fun store(ctx: Context, key: String, text: String) = prefs(ctx).edit().putString("text_$key", text).apply()

    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()

    /** Ключ кэша: человек + отпечаток фактов */
    fun cacheKey(userId: String, f: Facts) = "$userId:${(describe(f, "") + Dates.today()).hashCode()}"
}
