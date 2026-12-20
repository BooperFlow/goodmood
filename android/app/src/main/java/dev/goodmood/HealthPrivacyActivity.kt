package dev.goodmood

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.goodmood.ui.GoodMoodTheme
import dev.goodmood.ui.H1
import dev.goodmood.ui.H2

/**
 * Объяснение, зачем GoodMood доступ к данным о здоровье. Health Connect
 * требует такой экран и открывает его из своих настроек разрешений.
 */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val theme = getSharedPreferences("ui", MODE_PRIVATE).getString("theme", "system") ?: "system"
        setContent {
            GoodMoodTheme(theme) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        H1("GoodMood и данные о сне")
                        H2("Что читаем")
                        Text("Только сон: время, когда ты уснул(а) и проснулся(ась), и фазы сна (глубокий, лёгкий, REM, пробуждения). " +
                            "Шаги, пульс и другие данные приложение не читает и ничего не записывает в Health Connect.")
                        H2("Зачем")
                        Text("Чтобы каждое утро отправлять партнёру короткий отчёт о том, как ты поспал(а), и показывать его в дневнике.")
                        H2("Кто видит")
                        Text("Отчёт шифруется на телефоне ключом вашей пары (сквозное шифрование). Его видите только ты и партнёр. " +
                            "Сервер хранит лишь шифротекст и прочитать его не может. Данные никому не передаются и не продаются.")
                        H2("Как отключить")
                        Text("GoodMood → Ещё → «Сон с часов» → «Не отправлять мой сон». Или забери разрешение в настройках Health Connect.")
                        Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text("Понятно") }
                    }
                }
            }
        }
    }
}
