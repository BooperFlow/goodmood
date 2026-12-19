package dev.goodmood.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import dev.goodmood.GoodMoodApp
import dev.goodmood.data.CoupleState
import dev.goodmood.data.Dates
import dev.goodmood.data.DiaryData
import org.json.JSONArray
import org.json.JSONObject

/**
 * Снимок данных для виджетов. Виджеты не ходят в сеть при отрисовке —
 * читают этот кэш (приватные настройки приложения). Кэш обновляют
 * приложение, фоновая проверка и сам виджет быстрой записи.
 */
data class WidgetSnapshot(
    val signedIn: Boolean,
    val paired: Boolean,
    val meId: String,
    val meName: String,
    val meColor: String,
    val partnerId: String?,
    val partnerName: String?,
    val partnerColor: String?,
    val defaultVisibility: String,
    val entries: List<WEntry>,
    val answers: List<Pair<String, String>>, // (userId, day)
    val savedAt: Long = 0,
) {
    fun moods(uid: String?, day: String) = entries.filter { it.userId == uid && it.day == day }.sortedBy { it.createdAt }.map { it.mood }
}

data class WEntry(val day: String, val userId: String, val mood: Int, val createdAt: String)

object WidgetData {
    private const val PREFS = "widget"

    fun save(ctx: Context, c: CoupleState, d: DiaryData) {
        // Храним только ~2 месяца и только цвета/время — без текста заметок
        val from = Dates.addDays(Dates.today(), -62)
        val o = JSONObject()
            .put("signedIn", true)
            .put("paired", c.me.coupleId != null)
            .put("meId", c.me.id).put("meName", c.me.name).put("meColor", c.me.color)
            .put("partnerId", c.partner?.id).put("partnerName", c.partner?.displayName).put("partnerColor", c.partner?.color)
            .put("vis", c.me.defaultVisibility)
            .put("savedAt", System.currentTimeMillis())
            .put("entries", JSONArray().apply {
                d.entries.filter { it.day >= from }.forEach {
                    put(JSONObject().put("d", it.day).put("u", it.userId).put("m", it.mood).put("t", it.createdAt))
                }
            })
            .put("answers", JSONArray().apply {
                d.answers.filter { it.day >= from }.forEach { put(JSONObject().put("u", it.userId).put("d", it.day)) }
            })
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("snap", o.toString()).apply()
    }

    fun clear(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()

    fun load(ctx: Context): WidgetSnapshot? {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("snap", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val es = o.getJSONArray("entries")
            val an = o.getJSONArray("answers")
            WidgetSnapshot(
                o.optBoolean("signedIn"), o.optBoolean("paired"),
                o.getString("meId"), o.optString("meName"), o.optString("meColor", "#8B7CF6"),
                o.optString("partnerId").ifBlank { null }, o.optString("partnerName").ifBlank { null },
                o.optString("partnerColor").ifBlank { null }, o.optString("vis", "shared"),
                (0 until es.length()).map { es.getJSONObject(it) }.map { WEntry(it.getString("d"), it.getString("u"), it.getInt("m"), it.getString("t")) },
                (0 until an.length()).map { an.getJSONObject(it) }.map { it.getString("u") to it.getString("d") },
                o.optLong("savedAt"),
            )
        }.getOrNull()
    }

    /** Загрузить свежие данные с сервера и перерисовать все виджеты */
    suspend fun refreshFromServer(ctx: Context) {
        val app = ctx.applicationContext as GoodMoodApp
        if (app.supabase.session == null) { clear(ctx); updateAll(ctx); return }
        val c = app.repo.loadCouple()
        val d = if (c.me.coupleId != null) app.repo.loadDiary() else DiaryData(emptyList(), emptyList())
        save(ctx, c, d)
        updateAll(ctx)
    }

    suspend fun updateAll(ctx: Context) {
        runCatching { QuickMoodWidget().updateAll(ctx) }
        runCatching { TodayWidget().updateAll(ctx) }
        runCatching { MonthWidget().updateAll(ctx) }
        runCatching { QuestionWidget().updateAll(ctx) }
    }
}
