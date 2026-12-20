package dev.goodmood.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Отчёт о сне за ночь. Тот же JSON, что читает веб (src/lib/sleep.js):
 * {start, end, asleep_min, deep_min, light_min, rem_min, awake_min, source, score}
 * day — дата пробуждения.
 */
data class SleepReport(
    val id: String? = null,
    val userId: String? = null,
    val day: String,
    val start: String,
    val end: String,
    val asleepMin: Int,
    val deepMin: Int? = null,
    val lightMin: Int? = null,
    val remMin: Int? = null,
    val awakeMin: Int? = null,
    val source: String? = null,
    val score: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("start", start).put("end", end).put("asleep_min", asleepMin)
        .put("deep_min", deepMin ?: JSONObject.NULL).put("light_min", lightMin ?: JSONObject.NULL)
        .put("rem_min", remMin ?: JSONObject.NULL).put("awake_min", awakeMin ?: JSONObject.NULL)
        .put("source", source ?: JSONObject.NULL)
        .put("score", score ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject, id: String?, userId: String?, day: String): SleepReport? = runCatching {
            fun int(k: String) = if (!o.has(k) || o.isNull(k)) null else o.getInt(k)
            SleepReport(id, userId, day, o.getString("start"), o.getString("end"), o.getInt("asleep_min"),
                int("deep_min"), int("light_min"), int("rem_min"), int("awake_min"), o.optStringOrNull("source"), int("score"))
        }.getOrNull()
    }
}

fun fmtMinutes(m: Int?): String {
    if (m == null) return "—"
    val h = m / 60; val mm = m % 60
    return when { h == 0 -> "$mm мин"; mm == 0 -> "$h ч"; else -> "$h ч $mm мин" }
}

fun sleepMark(m: Int): String = when { m < 360 -> "😪"; m < 420 -> "🙂"; m <= 570 -> "😌"; else -> "🛌" }

/**
 * Сон из Health Connect. Туда его пишут приложения часов и браслетов:
 * Mi Fitness, Samsung Health, Zepp, Huawei Health (через Health Sync), Google Fit и др.
 */
object HealthSleep {
    const val PROVIDER = "com.google.android.apps.healthdata"
    val READ_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
    const val READ_BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    const val READ_HISTORY = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    val PERMISSIONS = setOf(READ_SLEEP, READ_BACKGROUND, READ_HISTORY)

    enum class Status { Ready, NeedsInstall, Unsupported }

    fun status(ctx: Context): Status = when (HealthConnectClient.getSdkStatus(ctx, PROVIDER)) {
        HealthConnectClient.SDK_AVAILABLE -> Status.Ready
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.NeedsInstall
        else -> Status.Unsupported
    }

    private fun client(ctx: Context) = HealthConnectClient.getOrCreate(ctx)

    suspend fun granted(ctx: Context): Set<String> =
        if (status(ctx) != Status.Ready) emptySet()
        else runCatching { client(ctx).permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

    /** Страница Health Connect в Play (на Android 13 и старше он ставится отдельно) */
    fun installIntent(): Intent = Intent(Intent.ACTION_VIEW,
        Uri.parse("market://details?id=$PROVIDER&url=healthconnect%3A%2F%2Fonboarding")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun settingsIntent(): Intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private val SOURCES = mapOf(
        "com.mi.health" to "Mi Fitness",
        "com.xiaomi.wearable" to "Mi Fitness",
        "com.xiaomi.hm.health" to "Zepp Life",
        "com.huami.watch.hmwatchmanager" to "Zepp",
        "com.sec.android.app.shealth" to "Samsung Health",
        "com.google.android.apps.fitness" to "Google Fit",
        "com.fitbit.FitbitMobile" to "Fitbit",
        "com.garmin.android.apps.connectmobile" to "Garmin Connect",
        "com.huawei.health" to "Huawei Health",
        "nl.appyhapps.healthsync" to "Health Sync",
        "com.urbandroid.sleep" to "Sleep as Android",
        "com.ouraring.oura" to "Oura",
        "com.withings.wiscale2" to "Withings",
    )

    private fun stageType(t: Int) = when (t) {
        SleepSessionRecord.STAGE_TYPE_DEEP -> StageType.Deep
        SleepSessionRecord.STAGE_TYPE_LIGHT -> StageType.Light
        SleepSessionRecord.STAGE_TYPE_REM -> StageType.Rem
        SleepSessionRecord.STAGE_TYPE_SLEEPING -> StageType.Sleep
        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> StageType.Awake
        else -> null
    }

    /** Ночи за последние days дней (по дате пробуждения) */
    suspend fun readNights(ctx: Context, days: Long): List<SleepReport> {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val out = mutableListOf<SleepSession>()
        var pageToken: String? = null
        do {
            val res = client(ctx).readRecords(ReadRecordsRequest(
                SleepSessionRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(days)).minus(Duration.ofHours(12)), now),
                pageSize = 1000, pageToken = pageToken,
            ))
            res.records.forEach { r ->
                val pkg = r.metadata.dataOrigin.packageName
                out += SleepSession(
                    r.startTime.toEpochMilli(), r.endTime.toEpochMilli(),
                    (r.endZoneOffset ?: zone.rules.getOffset(r.endTime)).totalSeconds / 60,
                    r.stages.mapNotNull { st -> stageType(st.stage)?.let { SleepStage(st.startTime.toEpochMilli(), st.endTime.toEpochMilli(), it) } },
                    SOURCES[pkg] ?: pkg,
                )
            }
            pageToken = res.pageToken
        } while (pageToken != null)
        return buildNights(out)
    }

    /** Сон, закончившийся сегодня. null — данных нет */
    suspend fun readLastNight(ctx: Context): SleepReport? = readNights(ctx, 2).lastOrNull { it.day == Dates.today() }
}

// ---------- Ночи из отдельных отрезков сна (та же логика в вебе: src/lib/sleep.js → buildNights) ----------

enum class StageType { Deep, Light, Rem, Awake, Sleep }
data class SleepStage(val start: Long, val end: Long, val type: StageType)
data class SleepSession(
    val start: Long, val end: Long, val offsetMin: Int,
    val stages: List<SleepStage> = emptyList(), val source: String? = null, val score: Int? = null,
)

/** Группируем по дате пробуждения; ночь = самый длинный отрезок + соседние (разрыв до часа) */
fun buildNights(sessions: List<SleepSession>): List<SleepReport> {
    val hour = 3600_000L
    fun mins(a: Long, b: Long) = Math.round((b - a) / 60000.0).toInt()
    val byDay = sessions.filter { it.end > it.start }.groupBy {
        Instant.ofEpochMilli(it.end + it.offsetMin * 60_000L).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
    }
    return byDay.map { (day, list) ->
        val main = list.maxBy { it.end - it.start }
        val night = mutableListOf(main)
        var from = main.start; var to = main.end; var grew = true
        while (grew) {
            grew = false
            for (r in list) if (r !in night && r.end + hour >= from && r.start - hour <= to) {
                night += r; grew = true
                from = minOf(from, r.start); to = maxOf(to, r.end)
            }
        }
        fun sum(t: StageType) = night.sumOf { s -> s.stages.filter { it.type == t }.sumOf { mins(it.start, it.end) } }
        val deep = sum(StageType.Deep); val light = sum(StageType.Light); val rem = sum(StageType.Rem)
        val plain = sum(StageType.Sleep); val awake = sum(StageType.Awake)
        val hasStages = night.any { it.stages.isNotEmpty() }
        val total = night.sumOf { mins(it.start, it.end) }
        val asleep = (deep + light + rem + plain).takeIf { it > 0 } ?: (total - awake).coerceAtLeast(0)
        val detailed = hasStages && deep + light + rem > 0
        SleepReport(
            day = day, start = Instant.ofEpochMilli(from).toString(), end = Instant.ofEpochMilli(to).toString(),
            asleepMin = asleep, deepMin = if (detailed) deep else null, lightMin = if (detailed) light else null,
            remMin = if (detailed) rem else null, awakeMin = if (hasStages) awake else null,
            source = main.source, score = night.mapNotNull { it.score }.maxOrNull(),
        )
    }.sortedBy { it.day }
}

/** Отправка отчёта о сне партнёру: включается в настройках, работает и в фоне */
object SleepSync {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("health", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("sleep_enabled", false)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("sleep_enabled", on).apply()
    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()
    /** Уведомлять, когда партнёр прислал отчёт о сне (хранится на телефоне) */
    fun notifyPartner(ctx: Context) = prefs(ctx).getBoolean("notify_partner", true)
    fun setNotifyPartner(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("notify_partner", on).apply()

    /**
     * Прочитать сон и отправить, если он новый или изменился (часы иногда досинхронизируют позже).
     * background = true — из фоновой проверки (нужно разрешение на чтение в фоне).
     * @return отправленный отчёт или null
     */
    suspend fun run(ctx: Context, repo: Repo, background: Boolean = false): SleepReport? {
        if (!enabled(ctx) || HealthSleep.status(ctx) != HealthSleep.Status.Ready) return null
        val granted = HealthSleep.granted(ctx)
        if (HealthSleep.READ_SLEEP !in granted) return null
        if (background && HealthSleep.READ_BACKGROUND !in granted) return null
        val report = runCatching { HealthSleep.readLastNight(ctx) }.getOrNull() ?: return null
        val hash = report.toJson().toString()
        val p = prefs(ctx)
        if (p.getString("last_sent", null) == "${report.day}|$hash") return null
        repo.saveSleep(report)
        p.edit().putString("last_sent", "${report.day}|$hash").apply()
        return report
    }

    /** Отправить заново, даже если уже отправляли (кнопка в настройках) */
    suspend fun sendNow(ctx: Context, repo: Repo): SleepReport? {
        prefs(ctx).edit().remove("last_sent").apply()
        return run(ctx, repo)
    }
}
