package dev.goodmood.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Синхронизация по изменениям (та же логика, что в вебе: src/lib/sync.js).
 * Кэш — строки как пришли с сервера (зашифрованные), в приватной папке приложения.
 * С сервера качается только новое/изменённое; удаления — по «надгробиям».
 */
class SyncCache(private val context: Context, private val sb: Supabase) {
    /** optional — таблица из новой миграции: если её ещё нет на сервере, просто пропускаем */
    private data class T(val name: String, val col: String, val key: String, val optional: Boolean = false)
    private val tables = listOf(
        T("entries", "updated_at", "id"),
        T("entry_details", "updated_at", "entry_id"),
        T("reactions", "created_at", "id"),
        T("daily_answers", "updated_at", "id"),
        T("sleep_reports", "updated_at", "id", optional = true),
    )
    private val overlapMs = 2 * 60 * 1000L
    private val maxAgeMs = 60L * 24 * 3600 * 1000
    private val epoch = "1970-01-01T00:00:00Z"

    private fun file(uid: String) = File(context.filesDir, "sync-$uid.json")
    fun clear() { context.filesDir.listFiles { f -> f.name.startsWith("sync-") }?.forEach { it.delete() } }

    private fun inst(s: String) = Dates.instant(s)
    private fun minus(s: String) = inst(s).minusMillis(overlapMs).toString()
    private fun later(a: String?, b: String?): String? = when {
        a == null -> b; b == null -> a; inst(a) >= inst(b) -> a; else -> b
    }

    private suspend fun fetch(table: String, col: String, key: String, since: String? = null, extraOr: String? = null): List<JSONObject> {
        val q = mutableMapOf("order" to "$col.asc,$key.asc")
        if (since != null && extraOr != null) q["or"] = "($col.gte.\"$since\",$extraOr)"
        else if (since != null) q[col] = "gte.$since"
        return sb.select(table, q).objects()
    }

    private suspend fun fetchT(t: T, since: String? = null, extraOr: String? = null): List<JSONObject> =
        if (!t.optional) fetch(t.name, t.col, t.key, since, extraOr)
        else runCatching { fetch(t.name, t.col, t.key, since, extraOr) }.getOrDefault(emptyList())

    class Raw(
        val entries: List<JSONObject>, val details: List<JSONObject>, val reactions: List<JSONObject>,
        val answers: List<JSONObject>, val sleep: List<JSONObject>,
    )

    suspend fun sync(uid: String, scope: String): Raw {
        val now = System.currentTimeMillis()
        var c = runCatching { JSONObject(file(uid).readText()) }.getOrNull()
        val cacheOk = c != null && c.optString("scope") == scope && now - c.optLong("syncedAt") <= maxAgeMs
        // Есть ли надгробия на сервере (миграция 003) — проверяем только при полной загрузке
        val latest = if (cacheOk) null else runCatching {
            sb.select("tombstones", mapOf("select" to "deleted_at", "order" to "deleted_at.desc", "limit" to "1"))
        }
        val incremental = cacheOk || latest?.isSuccess == true // нет миграции 003 — полная загрузка каждый раз

        if (!cacheOk || c == null) {
            val lastTomb = latest?.getOrNull()?.objects()?.firstOrNull()?.optString("deleted_at")?.ifBlank { null } ?: epoch
            c = JSONObject().put("scope", scope).put("rows", JSONObject()).put("cursor", JSONObject().put("tombstones", lastTomb))
            for (t in tables) {
                val rows = fetchT(t)
                c.getJSONObject("rows").put(t.name, JSONObject().apply { rows.forEach { put(it.getString(t.key), it) } })
                rows.fold(null as String?) { m, r -> later(m, r.optString(t.col)) }?.let { c.getJSONObject("cursor").put(t.name, it) }
            }
        } else {
            val rows = c.getJSONObject("rows")
            val cursor = c.getJSONObject("cursor")
            // 1) удаления и скрытия
            for (tb in fetch("tombstones", "deleted_at", "id", since = minus(cursor.getString("tombstones")))) {
                val tbl = tb.getString("tbl"); val id = tb.getString("row_id")
                rows.optJSONObject(tbl)?.remove(id)
                if (tbl == "entries") {
                    rows.getJSONObject("entry_details").remove(id)
                    val reac = rows.getJSONObject("reactions")
                    reac.keys().asSequence().toList().filter { reac.getJSONObject(it).optString("entry_id") == id }.forEach { reac.remove(it) }
                }
                cursor.put("tombstones", later(cursor.getString("tombstones"), tb.getString("deleted_at")))
            }
            // 2) новое и изменённое
            for (t in tables) {
                val since = cursor.optString(t.name).ifBlank { null }?.let(::minus) ?: epoch
                // Ответ партнёра виден только после своего — последние дни перепроверяем всегда
                val extraOr = if (t.name == "daily_answers") "day.gte.\"${Dates.addDays(Dates.today(), -2)}\"" else null
                val target = rows.optJSONObject(t.name) ?: JSONObject().also { rows.put(t.name, it) } // кэш старой версии
                for (r in fetchT(t, since, extraOr)) {
                    target.put(r.getString(t.key), r)
                    cursor.put(t.name, later(cursor.optString(t.name).ifBlank { null }, r.optString(t.col)))
                }
            }
        }
        c.put("syncedAt", now)
        if (incremental) runCatching { file(uid).writeText(c.toString()) }
        val rows = c.getJSONObject("rows")
        fun list(t: String) = rows.optJSONObject(t)?.let { o -> o.keys().asSequence().map { o.getJSONObject(it) }.toList() }.orEmpty()
        return Raw(list("entries"), list("entry_details"), list("reactions"), list("daily_answers"), list("sleep_reports"))
    }

    /** Сырые зашифрованные строки из кэша — для резервной копии */
    fun cachedRaw(uid: String): JSONObject? = runCatching { JSONObject(file(uid).readText()).getJSONObject("rows") }.getOrNull()
}
