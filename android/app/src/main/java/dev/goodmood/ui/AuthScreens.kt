package dev.goodmood.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import kotlinx.coroutines.launch

@Composable
private fun CenteredColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

@Composable
fun NotConfiguredScreen() = CenteredColumn {
    Text("🌤️", fontSize = 56.sp, modifier = Modifier.padding(top = 48.dp))
    H1("GoodMood")
    GmCard {
        Text("Приложение собрано без адреса базы.")
        Muted("Укажи supabase.url и supabase.key в android/secrets.properties (или в секретах GitHub для сборки в CI) и собери заново. Подробно в README.")
    }
}

@Composable
fun AuthScreen(vm: AppViewModel) {
    var mode by remember { mutableStateOf("login") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        busy = true; msg = null
        scope.launch {
            try {
                when (mode) {
                    "login" -> vm.signIn(email, password)
                    "signup" -> if (!vm.signUp(email, password, name)) msg = true to "Готово! Подтверди email по ссылке из письма и войди."
                    else -> { vm.resetPassword(email); msg = true to "Письмо со ссылкой для смены пароля отправлено." }
                }
            } catch (e: Exception) {
                msg = false to (e.message ?: "Ошибка")
            } finally {
                busy = false
            }
        }
    }

    CenteredColumn {
        Text("🌤️", fontSize = 56.sp, modifier = Modifier.padding(top = 32.dp))
        H1("GoodMood")
        Muted("Дневник эмоций на двоих")
        GmCard {
            if (mode == "signup") OutlinedTextField(name, { name = it.take(40) }, label = { Text("Как тебя зовут") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            if (mode != "reset") OutlinedTextField(password, { password = it }, label = { Text("Пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            msg?.let { (ok, text) ->
                Text(text, color = if (ok) androidx.compose.ui.graphics.Color(0xFF2E9C6A) else MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = ::submit,
                enabled = !busy && email.isNotBlank() && (mode == "reset" || password.length >= 6) && (mode != "signup" || name.isNotBlank()),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                Text(if (busy) "…" else when (mode) { "login" -> "Войти"; "signup" -> "Создать аккаунт"; else -> "Отправить письмо" })
            }
        }
        if (mode != "login") TextButton({ mode = "login"; msg = null }) { Text("У меня есть аккаунт") }
        if (mode != "signup") TextButton({ mode = "signup"; msg = null }) { Text("Регистрация") }
        if (mode == "login") TextButton({ mode = "reset"; msg = null }) { Text("Забыли пароль?") }
    }
}

@Composable
fun PairingScreen(vm: AppViewModel) {
    var code by remember { mutableStateOf("") }
    CenteredColumn {
        Text("💞", fontSize = 56.sp, modifier = Modifier.padding(top = 32.dp))
        H1("Соединим дневники")
        Muted("Один из вас создаёт пару и отправляет код, второй вводит его.", center = true)
        GmCard {
            Button(onClick = vm::createCouple, modifier = Modifier.fillMaxWidth()) { Text("Создать пару и получить код") }
        }
        Muted("или")
        GmCard {
            OutlinedTextField(
                code, { code = it.uppercase().filter(Char::isLetterOrDigit).take(6) },
                label = { Text("Код приглашения") }, singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = { vm.joinCouple(code) }, enabled = code.length == 6, modifier = Modifier.fillMaxWidth()) {
                Text("Присоединиться")
            }
        }
        TextButton(vm::signOut) { Text("Выйти из аккаунта") }
    }
}
