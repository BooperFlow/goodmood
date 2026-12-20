package dev.goodmood.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.goodmood.GoodMoodApp
import dev.goodmood.MainActivity
import dev.goodmood.R
import dev.goodmood.data.Dates
import dev.goodmood.data.SleepSync
import dev.goodmood.data.fmtMinutes
import dev.goodmood.data.sleepMark
import dev.goodmood.data.objects
import dev.goodmood.data.toReaction
import dev.goodmood.ui.reactionEmoji
import dev.goodmood.widget.WidgetData
import java.time.Instant
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Фоновая проверка раз в ~15 минут (минимум для Android).
 * Без Firebase: приложение само спрашивает базу, появилось ли что-то новое
 * от партнёра, и показывает локальное уведомление. Здесь же — напоминания.
 */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as GoodMoodApp
        val sb = app.supabase
        if (!sb.configured || sb.session == null) return Result.success()
        val prefs = applicationContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
        val now = Instant.now()
        val last = prefs.getString("last_check", null)?.let { Instant.parse(it) }

        return try {
            // Сон из Health Connect (только если есть разрешение на чтение в фоне)
            val sentSleep = runCatching {
                if (app.repo.keys == null) app.repo.loadCouple()
                SleepSync.run(applicationContext, app.repo, background = true)
            }.getOrNull() != null

            // Экономно: если версия дневника не менялась — новых записей, реакций и ответов нет
            val version = app.repo.diaryVersion()
            val unchanged = !sentSleep && version != null && version == prefs.getString("version", null) && last != null

            if (!unchanged) {
                val state = app.repo.loadCouple()
                val me = state.me
                val partner = state.partner
                prefs.edit().putString("me_id", me.id).putString("reminder_time", me.reminderTime).apply()

                if (last != null && partner != null) {
                    val since = last.toString()
                    val name = partner.displayName

                    // Настроение зашифровано; флаг low_alert автор ставит сам, если разрешил сообщать
                    val newEntries = sb.select("entries", mapOf("user_id" to "eq.${partner.id}", "created_at" to "gt.$since")).objects()
                    val low = newEntries.filter { it.optBoolean("low_alert") }
                    if (low.isNotEmpty() && me.notifyPartnerLow) {
                        notify(1001, "$name: непростой момент", "Может, написать, обнять или просто побыть рядом?")
                    } else if (newEntries.isNotEmpty() && me.notifyEntries) {
                        notify(1002, "GoodMood", "Новая запись от $name")
                    }

                    if (me.notifyReactions) {
                        val reactions = sb.select("reactions", mapOf("user_id" to "eq.${partner.id}", "created_at" to "gt.$since"))
                            .objects().map { it.toReaction() }
                        if (reactions.isNotEmpty()) {
                            notify(1003, name, reactions.joinToString(" ") { reactionEmoji(it.kind) } + " на твою запись")
                        }
                    }

                    // Отчёт партнёра о сне (расшифровываем здесь же, на телефоне)
                    if (SleepSync.notifyPartner(applicationContext) && prefs.getString("sleep_notified", null) != Dates.today()) {
                        val rows = runCatching {
                            sb.select("sleep_reports", mapOf("user_id" to "eq.${partner.id}", "created_at" to "gt.$since")).objects()
                        }.getOrDefault(emptyList())
                        rows.mapNotNull(app.repo::openSleep).maxByOrNull { it.day }?.let { r ->
                            val extra = listOfNotNull(
                                r.deepMin?.let { "глубокий ${fmtMinutes(it)}" },
                                r.source?.let { "из $it" },
                            ).joinToString(", ")
                            notify(1006, "$name проснулся(ась) ${sleepMark(r.asleepMin)}",
                                "Сон: ${fmtMinutes(r.asleepMin)}" + if (extra.isNotEmpty()) " ($extra)" else "")
                            prefs.edit().putString("sleep_notified", Dates.today()).apply()
                        }
                    }

                    val today = Dates.today()
                    if (me.notifyAnswers && prefs.getString("answer_notified", null) != today &&
                        app.repo.partnerAnswered(today)
                    ) {
                        val iAnswered = sb.select("daily_answers", mapOf("user_id" to "eq.${me.id}", "day" to "eq.$today")).length() > 0
                        if (!iAnswered) notify(1004, "Вопрос дня", "$name уже ответил(а). Ответь, чтобы увидеть ответ")
                        prefs.edit().putString("answer_notified", today).apply()
                    }
                }
                runCatching { WidgetData.refreshFromServer(applicationContext) }
                prefs.edit().putString("version", version).apply()
            }

            // Напоминание: если время настало, сегодня ещё не напоминали и записи нет
            val rt = prefs.getString("reminder_time", null)
            val meId = prefs.getString("me_id", null)
            val today = Dates.today()
            if (rt != null && meId != null && prefs.getString("reminded", null) != today &&
                !LocalTime.now().isBefore(LocalTime.parse(rt))
            ) {
                val hasEntry = sb.select("entries", mapOf("user_id" to "eq.$meId", "day" to "eq.$today")).length() > 0
                if (!hasEntry) notify(1005, "Как ты сейчас?", "Пара секунд, чтобы отметить настроение 🌿", GoodMoodApp.CH_REMINDER)
                prefs.edit().putString("reminded", today).apply()
            }

            prefs.edit().putString("last_check", now.toString()).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun notify(id: Int, title: String, text: String, channel: String = GoodMoodApp.CH_PARTNER) {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val intent = PendingIntent.getActivity(
            applicationContext, id,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(id, n)
    }

    companion object {
        private const val NAME = "goodmood-sync"

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Разовая синхронизация (виджет заметил, что данные устарели) */
        fun runOnce(ctx: Context) {
            val req = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("$NAME-once", androidx.work.ExistingWorkPolicy.KEEP, req)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME)
            ctx.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().clear().apply()
        }
    }
}
