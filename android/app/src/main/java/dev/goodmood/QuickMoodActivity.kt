package dev.goodmood

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.goodmood.data.Dates
import dev.goodmood.data.Details
import dev.goodmood.ui.GoodMoodTheme
import dev.goodmood.ui.H2
import dev.goodmood.ui.MoodRow
import dev.goodmood.ui.Muted
import dev.goodmood.ui.moodOf
import dev.goodmood.widget.WidgetData
import kotlinx.coroutines.launch

/**
 * Маленькое окно поверх домашнего экрана (открывается из виджета «Мы сегодня»):
 * нажал на цвет — настроение записано, окно закрылось.
 */
class QuickMoodActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as GoodMoodApp
        if (app.supabase.session == null) { openMain(); return }
        val theme = getSharedPreferences("ui", MODE_PRIVATE).getString("theme", "system") ?: "system"

        setContent {
            GoodMoodTheme(theme) {
                val scope = rememberCoroutineScope()
                var busy by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }

                fun save(mood: Int) {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val c = app.repo.loadCouple()
                            app.repo.saveEntry(null, Dates.today(), mood, c.me.defaultVisibility, Details(), c.me.shareLowAlerts)
                            android.widget.Toast.makeText(this@QuickMoodActivity,
                                "Записано: ${moodOf(mood.toDouble()).label.lowercase()} 🌿", android.widget.Toast.LENGTH_SHORT).show()
                            runCatching { WidgetData.refreshFromServer(this@QuickMoodActivity) }
                            finish()
                        } catch (e: dev.goodmood.data.NeedsUnlockException) {
                            openMain()
                        } catch (e: Exception) {
                            error = e.message ?: "Не удалось записать"
                            busy = false
                        }
                    }
                }

                // Затемнённый фон: нажатие мимо карточки закрывает окно
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                        .clickable(remember { MutableInteractionSource() }, null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {},
                    ) {
                        Column(
                            Modifier.navigationBarsPadding().padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            H2("Как ты сейчас?")
                            if (busy) CircularProgressIndicator() else MoodRow(null) { save(it) }
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            Muted("Цвет кружка в виджете — смесь всех твоих настроений за день", size = 12, center = true)
                            TextButton(onClick = { openMain(withForm = true) }) { Text("Подробнее: эмоции, заметка…") }
                        }
                    }
                }
            }
        }
    }

    private fun openMain(withForm: Boolean = false) {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply { if (withForm) putExtra(MainActivity.EXTRA_OPEN_FORM, true) })
        finish()
    }
}
