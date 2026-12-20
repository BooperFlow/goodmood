package dev.goodmood.data

import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

/**
 * Импорт сна из архива Samsung Health (Настройки → Скачать персональные данные → папку в ZIP).
 * Нужны com.samsung.shealth.sleep.*.csv (ночи) и com.samsung.health.sleep_stage.*.csv (фазы).
 * Тот же разбор в вебе: src/lib/samsung.js
 */
object SamsungImport {
    private fun base(n: String) = n.substringAfterLast('/').lowercase()
    private val sessionsRe = Regex("""^com\.samsung\.(shealth|health)\.sleep\.\d+\.csv$""")
    private val stagesRe = Regex("""sleep_stage\.\d+\.csv$""")
    fun isSessions(n: String) = sessionsRe.matches(base(n))
    fun isStages(n: String) = stagesRe.containsMatchIn(base(n))

    class Csv(private val header: List<String>, val rows: List<List<String>>) {
        /** Колонки бывают с префиксом: com.samsung.health.sleep.start_time */
        fun col(name: String) = header.indexOfFirst { it == name || it.endsWith(".$name") }
    }

    fun parseCsv(text: String): Csv {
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
        val h = rows.indexOfFirst { r -> r.any { it.trim().endsWith("start_time") } }
        if (h < 0) return Csv(emptyList(), emptyList())
        return Csv(rows[h].map { it.trim() }, rows.drop(h + 1).filter { it.size > 1 })
    }

    /** "2024-01-15 23:40:00.000" — время в UTC */
    fun parseUtc(s: String?): Long? = runCatching {
        val t = s!!.trim().replace(' ', 'T')
        if (t.endsWith("Z") || Regex("""[+-]\d\d:?\d\d$""").containsMatchIn(t)) java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli()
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

    /** ZIP → ночи. Бросает понятную ошибку, если сна в архиве нет */
    fun nightsFromZip(input: InputStream): List<SleepReport> {
        val sessions = mutableListOf<String>()
        val stages = mutableListOf<String>()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    when {
                        isSessions(e.name) -> sessions += zip.readBytes().toString(Charsets.UTF_8)
                        isStages(e.name) -> stages += zip.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
        } catch (e: Exception) {
            throw ApiException("Не получилось открыть архив. Нужен ZIP с папкой из Samsung Health")
        }
        if (sessions.isEmpty()) throw ApiException("В архиве нет файла со сном (com.samsung.shealth.sleep…csv)")
        return nightsFromCsv(sessions, stages)
    }
}
