package dev.goodmood.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate

/**
 * Резервная копия: строки дневника как на сервере (зашифрованные). Формат общий
 * с вебом (src/lib/backup.js). Восстановление возвращает на сервер ТВОИ записи,
 * которых там нет — из своей копии или из копии партнёра.
 */
object Backup {
    suspend fun make(repo: Repo): String {
        val uid = repo.sb.userId ?: throw ApiException("Нужно войти", 401)
        val raw = repo.cache.sync(uid, repo.currentScope())
        return JSONObject()
            .put("app", "goodmood-backup").put("version", 1)
            .put("created_at", Instant.now().toString()).put("made_by", uid)
            .put("rows", JSONObject()
                .put("entries", JSONArray(raw.entries)).put("entry_details", JSONArray(raw.details))
                .put("reactions", JSONArray(raw.reactions)).put("daily_answers", JSONArray(raw.answers)))
            .toString()
    }

    /** Отправить файл копии через любое приложение (мессенджер, диск, почта) */
    fun share(ctx: Context, text: String) {
        val dir = File(ctx.cacheDir, "backups").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "goodmood-backup-${LocalDate.now()}.json").apply { writeText(text) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        ctx.startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_TEXT, "Резервная копия GoodMood (зашифрована)")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "Сохранить или отправить копию",
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    data class Result(val entries: Int, val answers: Int)

    suspend fun restore(ctx: Context, repo: Repo, uri: Uri): Result {
        val uid = repo.sb.userId ?: throw ApiException("Нужно войти", 401)
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw ApiException("Не удалось открыть файл")
        val data = runCatching { JSONObject(text) }.getOrNull()
        if (data?.optString("app") != "goodmood-backup") throw ApiException("Это не файл резервной копии GoodMood")
        val rows = data.getJSONObject("rows")
        fun mine(t: String, keys: List<String>): List<JSONObject> {
            val arr = rows.optJSONArray(t) ?: return emptyList()
            return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString("user_id") == uid }.map { r ->
                JSONObject().apply { keys.forEach { k -> if (r.has(k)) put(k, r.get(k)) } }
            }
        }
        val entries = repo.sb.insertIgnoringDuplicates("entries",
            mine("entries", listOf("id", "user_id", "day", "created_at", "mood_enc", "low_alert", "visibility")), "id")
        repo.sb.insertIgnoringDuplicates("entry_details", mine("entry_details", listOf("entry_id", "user_id", "data_enc")), "entry_id")
        val answers = repo.sb.insertIgnoringDuplicates("daily_answers",
            mine("daily_answers", listOf("id", "user_id", "day", "answer_enc", "created_at")), "user_id,day")
        return Result(entries, answers)
    }
}
