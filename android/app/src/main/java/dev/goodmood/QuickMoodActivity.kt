package dev.goodmood

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.goodmood.data.Dates
import dev.goodmood.ui.EntrySheet
import dev.goodmood.ui.FormArgs
import dev.goodmood.ui.GoodMoodTheme
import dev.goodmood.widget.WidgetData
import kotlinx.coroutines.launch

/**
 * Окно поверх домашнего экрана (из виджета «Мы сегодня»): полная форма записи
 * с прокруткой — настроение, все эмоции, видимость, теги, сон, заметка.
 */
class QuickMoodActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as GoodMoodApp
        if (app.supabase.session == null) { openMain(); return }

        setContent {
            GoodMoodTheme(vm.theme) {
                LaunchedEffect(Unit) { vm.refresh() }
                LaunchedEffect(vm.needsUnlock, vm.signedIn) { if (vm.needsUnlock || !vm.signedIn) openMain() }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    if (vm.couple?.me?.coupleId == null) CircularProgressIndicator()
                    else EntrySheet(vm, FormArgs(day = Dates.today(), full = true)) { close() }
                }
            }
        }
    }

    private fun close() {
        val app = application as GoodMoodApp
        app.appScope.launch { runCatching { WidgetData.refreshFromServer(app) } }
        finish()
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
