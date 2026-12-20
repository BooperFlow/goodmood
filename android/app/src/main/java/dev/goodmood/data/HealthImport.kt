package dev.goodmood.data

import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

/**
 * Импорт сна из выгрузок приложений здоровья (всё разбирается на телефоне):
 * • Samsung Health — com.samsung.shealth.sleep.*.csv (ночи) и com.samsung.health.sleep_stage.*.csv (фазы);
 * • Zepp Life / Mi Fit — SLEEP/SLEEP_*.csv: date,deepSleepTime,shallowSleepTime,wakeTime,start,stop,REMTime,naps.
 * Тот же разбор в вебе: src/lib/healthImport.js
 */
object HealthImport {
    private fun base(n: String) = n.substringAfterLast('/').lowercase()
    private val sessionsRe = Regex("""^com\.samsung\.(shealth|health)\.sleep\.\d+\.csv$""")
    private val stagesRe = Regex("""sleep_stage\.\d+\.csv$""")
    fun isSessions(n: String) = sessionsRe.matches(base(n))
    fun isStages(n: String) = stagesRe.containsMatchIn(base(n))

    class Csv(private val header: List<String>, val rows: List<List<String>>) {
        /** Колонки бывают с префиксом: com.samsung.health.sleep.start_time */
        fun col(name: String) = header.indexOfFirst { it == name || it.endsWith(".$name") }
    }

    fun parseCsv(text: String, marker: String = "start_time"): Csv {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cur = StringBuilder()
        var q = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (q) {
                if (ch == '"' && i + 1 < text.length && text[i + 1] == '"') { cur.append('"'); i++ }
                else if (ch == '"') q = false else cur.append(ch)
            } else when (ch) {
                '"' -> q = true
                ',' -> { row += cur.toString(); cur.clear() }
                '\n', '\r' -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += cur.toString(); cur.clear(); rows += row; row = mutableListOf()
                }
                else -> cur.append(ch)
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row += cur.toString(); rows += row }
        val h = rows.indexOfFirst { r -> r.any { it.trim().endsWith(marker) } }
        if (h < 0) return Csv(emptyList(), emptyList())
        return Csv(rows[h].map { it.trim() }, rows.drop(h + 1).filter { it.size > 1 })
    }

    /** "2024-01-15 23:40:00.000" — время в UTC; "2023-01-01 07:15:00+0000" — со смещением */
    fun parseUtc(s: String?): Long? = runCatching {
        var t = s!!.trim().replace(' ', 'T')
        if (Regex("""[+-]\d{4}$""").containsMatchIn(t)) t = t.dropLast(2) + ":" + t.takeLast(2)
        if (t.endsWith("Z") || Regex("""[+-]\d\d:\d\d$""").containsMatchIn(t)) java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli()
        else LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toEpochMilli()
    }.getOrNull()

    /** "UTC+0300" → 180 */
    fun parseOffset(s: String?): Int? = Regex("""([+-])(\d\d):?(\d\d)""").find(s ?: "")?.let { m ->
        (if (m.groupValues[1] == "-") -1 else 1) * (m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt())
    }

    private val STAGE = mapOf(40001 to StageType.Awake, 40002 to StageType.Light, 40003 to StageType.Deep, 40004 to StageType.Rem)

    fun nightsFromCsv(sessionTexts: List<String>, stageTexts: List<String>,
                      fallbackOffset: Int = ZoneId.systemDefault().rules.getOffset(java.time.Instant.now()).totalSeconds / 60): List<SleepReport> {
        val stages = HashMap<String, MutableList<SleepStage>>()
        for (t in stageTexts) {
            val csv = parseCsv(t)
            val cs = csv.col("start_time"); val ce = csv.col("end_time"); val ct = csv.col("stage"); val ci = csv.col("sleep_id")
            for (r in csv.rows) {
                val type = r.getOrNull(ct)?.trim()?.toIntOrNull()?.let(STAGE::get) ?: continue
                val start = parseUtc(r.getOrNull(cs)) ?: continue
                val end = parseUtc(r.getOrNull(ce)) ?: continue
                stages.getOrPut(r.getOrNull(ci).orEmpty()) { mutableListOf() } += SleepStage(start, end, type)
            }
        }
        val sessions = mutableListOf<SleepSession>()
        val seen = HashSet<String>()
        for (t in sessionTexts) {
            val csv = parseCsv(t)
            val cs = csv.col("start_time"); val ce = csv.col("end_time"); val co = csv.col("time_offset")
            val cid = csv.col("datauuid"); val csc = csv.col("sleep_score")
            for (r in csv.rows) {
                val start = parseUtc(r.getOrNull(cs)) ?: continue
                val end = parseUtc(r.getOrNull(ce)) ?: continue
                if (end <= start || end - start > 20 * 3600_000L) continue
                if (!seen.add("$start-$end")) continue // дубли с разных устройств
                val score = r.getOrNull(csc)?.trim()?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
                sessions += SleepSession(start, end, parseOffset(r.getOrNull(co)) ?: fallbackOffset,
                    stages[r.getOrNull(cid).orEmpty()].orEmpty(), "Samsung Health", score)
            }
        }
        return buildNights(sessions)
    }

    // ---------- Zepp Life ----------

    private fun isZeppSleep(n: String) = Regex("""^sleep_.*\.csv$""").matches(base(n)) ||
        Regex("""(^|/)sleep/[^/]+\.csv$""", RegexOption.IGNORE_CASE).containsMatchIn(n)

    /** CSV Zepp Life: одна строка — одна ночь (минуты фаз, время отбоя и подъёма) */
    fun nightsFromZeppCsv(texts: List<String>): List<SleepReport> {
        val out = LinkedHashMap<String, SleepReport>()
        for (t in texts) {
            val csv = parseCsv(t, "deepSleepTime")
            val cd = csv.col("date"); val cdeep = csv.col("deepSleepTime"); val clight = csv.col("shallowSleepTime")
            val cwake = csv.col("wakeTime"); val cs = csv.col("start"); val ce = csv.col("stop"); val crem = csv.col("REMTime")
            for (r in csv.rows) {
                fun num(i: Int) = r.getOrNull(i)?.trim()?.toDoubleOrNull()?.toInt()
                val deep = num(cdeep) ?: 0; val light = num(clight) ?: 0; val rem = num(crem)
                val asleep = deep + light + (rem ?: 0)
                val start = parseUtc(r.getOrNull(cs)); val end = parseUtc(r.getOrNull(ce))
                val day = r.getOrNull(cd)?.trim()?.takeIf { Regex("""^\d{4}-\d\d-\d\d$""").matches(it) }
                if (day == null || asleep <= 0 || start == null || end == null || end <= start) continue
                out[day] = SleepReport(
                    day = day, start = java.time.Instant.ofEpochMilli(start).toString(), end = java.time.Instant.ofEpochMilli(end).toString(),
                    asleepMin = asleep, deepMin = deep, lightMin = light, remMin = if (crem >= 0) rem ?: 0 else null,
                    awakeMin = num(cwake), source = "Zepp Life",
                )
            }
        }
        return out.values.sortedBy { it.day }
    }

    private const val NO_SLEEP = "В файле не нашлось сна. Нужен архив Samsung Health или Zepp Life (или файл SLEEP_….csv из него)"

    /** Любой файл: ZIP (Samsung Health / Zepp Life) или CSV. Бросает понятную ошибку */
    fun nightsFromFile(input: InputStream): List<SleepReport> {
        val bytes = input.readBytes()
        val isZip = bytes.size > 7 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()
        if (!isZip) {
            val text = bytes.toString(Charsets.UTF_8)
            val head = text.take(2000)
            return when {
                "deepSleepTime" in head -> nightsFromZeppCsv(listOf(text))
                Regex("""com\.samsung\.(shealth|health)\.sleep""").containsMatchIn(head) && "sleep_stage" !in head -> nightsFromCsv(listOf(text), emptyList())
                else -> throw ApiException(NO_SLEEP)
            }
        }
        // Флаг шифрования в первой записи (Zepp Life отдаёт архив под паролем)
        if (bytes[6].toInt() and 1 == 1) throw ApiException("Архив под паролем. Распакуй его (пароль Zepp Life показывает при экспорте) и выбери файл SLEEP_….csv из папки SLEEP")
        val sessions = mutableListOf<String>(); val stages = mutableListOf<String>(); val zepp = mutableListOf<String>()
        try {
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    when {
                        isSessions(e.name) -> sessions += zip.readBytes().toString(Charsets.UTF_8)
                        isStages(e.name) -> stages += zip.readBytes().toString(Charsets.UTF_8)
                        isZeppSleep(e.name) -> zepp += zip.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
        } catch (e: Exception) {
            throw ApiException("Не получилось открыть архив")
        }
        if (sessions.isEmpty() && zepp.isEmpty()) throw ApiException(NO_SLEEP)
        val nights = LinkedHashMap<String, SleepReport>()
        if (sessions.isNotEmpty()) nightsFromCsv(sessions, stages).forEach { nights[it.day] = it }
        nightsFromZeppCsv(zepp).forEach { nights[it.day] = it }
        return nights.values.sortedBy { it.day }
    }

    /** Для совместимости: только ZIP */
    fun nightsFromZip(input: InputStream): List<SleepReport> = nightsFromFile(input)
}
