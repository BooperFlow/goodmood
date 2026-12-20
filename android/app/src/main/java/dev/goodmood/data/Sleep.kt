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
 * {start, end, asleep_min, deep_min, light_min, rem_min, awake_min, source}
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
) {
    fun toJson(): JSONObject = JSONObject()
        .put("start", start).put("end", end).put("asleep_min", asleepMin)
        .put("deep_min", deepMin ?: JSONObject.NULL).put("light_min", lightMin ?: JSONObject.NULL)
        .put("rem_min", remMin ?: JSONObject.NULL).put("awake_min", awakeMin ?: JSONObject.NULL)
        .put("source", source ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject, id: String?, userId: String?, day: String): SleepReport? = runCatching {
            fun int(k: String) = if (!o.has(k) || o.isNull(k)) null else o.getInt(k)
            SleepReport(id, userId, day, o.getString("start"), o.getString("end"), o.getInt("asleep_min"),
                int("deep_min"), int("light_min"), int("rem_min"), int("awake_min"), o.optStringOrNull("source"))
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
    val PERMISSIONS = setOf(READ_SLEEP, READ_BACKGROUND)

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

    /**
     * Сон, закончившийся сегодня (главный — самый длинный; соседние куски
     * той же ночи с разрывом до часа приклеиваются). null — данных нет.
     */
    suspend fun readLastNight(ctx: Context): SleepReport? {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val today = Dates.today()
        val records = client(ctx).readRecords(
            ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(now.minus(Duration.ofHours(36)), now))
        ).records.filter { it.endTime.atZone(zone).toLocalDate().toString() == today }
        val main = records.maxByOrNull { Duration.between(it.startTime, it.endTime) } ?: return null
        var from = main.startTime
        var to = main.endTime
        val night = mutableListOf(main)
        var grew = true
        while (grew) {
            grew = false
            for (r in records) if (r !in night &&
                r.endTime.plus(Duration.ofHours(1)) >= from && r.startTime.minus(Duration.ofHours(1)) <= to
            ) {
                night += r; grew = true
                if (r.startTime < from) from = r.startTime
                if (r.endTime > to) to = r.endTime
            }
        }

        fun minutes(types: Set<Int>) = night.sumOf { s ->
            s.stages.filter { it.stage in types }.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
        }.toInt()
        val deep = minutes(setOf(SleepSessionRecord.STAGE_TYPE_DEEP))
        val light = minutes(setOf(SleepSessionRecord.STAGE_TYPE_LIGHT))
        val rem = minutes(setOf(SleepSessionRecord.STAGE_TYPE_REM))
        val plain = minutes(setOf(SleepSessionRecord.STAGE_TYPE_SLEEPING))
        val awake = minutes(setOf(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED))
        val hasStages = night.any { it.stages.isNotEmpty() }
        val total = night.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }.toInt()
        val asleep = (deep + light + rem + plain).takeIf { it > 0 } ?: (total - awake).coerceAtLeast(0)
        val detailed = hasStages && deep + light + rem > 0
        val pkg = main.metadata.dataOrigin.packageName
        return SleepReport(
            day = today, start = from.toString(), end = to.toString(), asleepMin = asleep,
            deepMin = if (detailed) deep else null, lightMin = if (detailed) light else null,
            remMin = if (detailed) rem else null, awakeMin = if (hasStages) awake else null,
            source = SOURCES[pkg] ?: pkg,
        )
    }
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
