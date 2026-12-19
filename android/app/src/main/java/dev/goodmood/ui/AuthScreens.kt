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
    var mode by remember { mutableStateOf("login") } // login | signup | recover
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pwOk = mode == "login" || (password.length >= 8 && password == password2)

    fun submit() {
        busy = true; msg = null
        scope.launch {
            try {
                when (mode) {
                    "login" -> vm.signIn(username, password)
                    "signup" -> vm.signUp(username, password, name)
                    else -> if (!vm.recover(username, code, password)) {
                        vm.toast("Доступ восстановлен. Записи «Только мне» восстановить не удалось: копии ключа не было.")
                    }
                }
            } catch (e: Exception) {
                msg = e.message ?: "Ошибка"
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
            if (mode == "recover") Muted("Попроси партнёра: «Ещё → Помочь партнёру восстановить доступ». Он получит код на 30 минут.", size = 13)
            if (mode == "signup") OutlinedTextField(name, { name = it.take(40) }, label = { Text("Как тебя зовут") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(username, { username = it.take(32) }, label = { Text("Логин") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
            if (mode == "recover") OutlinedTextField(code, { code = it.uppercase() }, label = { Text("Код от партнёра") },
                placeholder = { Text("ABCD-EFGH-JKLM-NPQR") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(if (mode == "recover") "Новый пароль" else "Пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            if (mode != "login") OutlinedTextField(password2, { password2 = it }, label = { Text("Пароль ещё раз") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            if (mode != "login" && password.isNotEmpty() && password.length < 8) Muted("Пароль — минимум 8 символов", size = 12)
            if (mode != "login" && password2.isNotEmpty() && password != password2) Muted("Пароли не совпадают", size = 12)
            if (mode == "signup") Muted("🔐 Записи шифруются твоим паролем прямо на телефоне. Сервер их прочитать не может. " +
                "Если забудешь пароль, вернуть доступ можно только с помощью партнёра.", size = 13)
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = ::submit,
                enabled = !busy && username.isNotBlank() && password.isNotEmpty() && pwOk &&
                    (mode != "signup" || name.isNotBlank()) && (mode != "recover" || code.isNotBlank()),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                Text(if (busy) "Минутку…" else when (mode) { "login" -> "Войти"; "signup" -> "Создать аккаунт"; else -> "Восстановить доступ" })
            }
        }
        if (mode != "login") TextButton({ mode = "login"; msg = null }) { Text("У меня есть аккаунт") }
        if (mode != "signup") TextButton({ mode = "signup"; msg = null }) { Text("Регистрация") }
        if (mode == "login") TextButton({ mode = "recover"; msg = null }) { Text("Забыл пароль") }
    }
}

@Composable
fun UnlockScreen(vm: AppViewModel) {
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    CenteredColumn {
        Text("🔐", fontSize = 56.sp, modifier = Modifier.padding(top = 32.dp))
        H1("Разблокировать")
        Muted("Введи пароль, чтобы расшифровать дневник на этом телефоне", center = true)
        GmCard {
            Text(vm.username, fontWeight = FontWeight.Bold)
            OutlinedTextField(password, { password = it }, label = { Text("Пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                busy = true; msg = null
                scope.launch {
                    try { vm.unlock(password) } catch (e: Exception) { msg = e.message } finally { busy = false }
                }
            }, enabled = !busy && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Минутку…" else "Разблокировать") }
        }
        TextButton(vm::signOut) { Text("Выйти") }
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
                code, { code = it.uppercase() },
                label = { Text("Код приглашения") }, placeholder = { Text("ABC234-ABCD-EFGH-JKLM-NPQR") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = { vm.joinCouple(code) }, enabled = code.count { it.isLetterOrDigit() } == 22, modifier = Modifier.fillMaxWidth()) {
                Text("Присоединиться")
            }
        }
        TextButton(vm::signOut) { Text("Выйти из аккаунта") }
    }
}

/** Код приглашения; секретная часть хранится только на этом телефоне */
@Composable
fun InviteBox(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val full = vm.savedInvite(vm.couple?.couple?.inviteCode)
    if (full == null) {
        Text("Ждём партнёра 💌 Создай код приглашения и отправь его.")
        Button(onClick = vm::newInvite) { Text("Создать код") }
    } else {
        Text("Ждём партнёра 💌 Отправь этот код (он одноразовый):")
        Text(full, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                ctx.startActivity(android.content.Intent.createChooser(
                    android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, "Присоединяйся ко мне в GoodMood 💞 Код: $full"), "Отправить код"))
            }) { Text("Отправить") }
            OutlinedButton(onClick = vm::newInvite) { Text("Новый код") }
        }
        Muted("После того как партнёр войдёт, удали сообщение с кодом из переписки.", size = 12)
    }
}
