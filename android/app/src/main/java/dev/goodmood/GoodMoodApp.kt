package dev.goodmood

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import dev.goodmood.data.Repo
import dev.goodmood.data.Supabase
import dev.goodmood.work.SyncWorker

class GoodMoodApp : Application() {
    lateinit var supabase: Supabase
        private set
    lateinit var repo: Repo
        private set

    /** Работа, которая должна пережить закрытие окна (например, обновить виджеты после записи) */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        supabase = Supabase(this)
        repo = Repo(this, supabase)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_PARTNER, "Партнёр", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Записи, реакции и ответы партнёра" },
                NotificationChannel(CH_REMINDER, "Напоминания", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Напоминание отметить настроение" },
                NotificationChannel(CH_UPDATES, "Обновления", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Новые версии приложения" },
            ),
        )
        if (supabase.session != null) SyncWorker.schedule(this)
    }

    companion object {
        const val CH_PARTNER = "partner"
        const val CH_REMINDER = "reminder"
        const val CH_UPDATES = "updates"
    }
}
