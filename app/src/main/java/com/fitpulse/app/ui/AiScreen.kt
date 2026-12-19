package com.fitpulse.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.ai.Review
import com.fitpulse.app.ai.WorkersAi
import com.fitpulse.app.vm.AppViewModel

@Composable
fun AiScreen(vm: AppViewModel) {
    val busy by vm.aiBusy.collectAsState()
    val result by vm.aiResult.collectAsState()
    val error by vm.aiError.collectAsState()
    val local by vm.localSuggestions.collectAsState()
    val connected by vm.connected.collectAsState()
    val review by vm.review.collectAsState()
    val plan by vm.plan.collectAsState()
    var days by rememberSaveable { mutableIntStateOf(90) }
    var health by rememberSaveable { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var copied by remember(review) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(Unit) { vm.loadLocalSuggestions() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Анализ недели", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Hint("Одна сводка для GPT-OSS-120B или любого чата. Никаких фоновых отправок.")
        SectionCard("Cloudflare Workers AI") {
            Text(if (connected) "Токен сохранён на телефоне" else "Доступен бесплатный тариф Workers Free",
                color = if (connected) DayColors.rest else DayColors.cardio, fontSize = 14.sp)
            Hint("Контекст 128 000 токенов. Квота общая для аккаунта. На платном тарифе возможны списания сверх лимита.")
            TextButton(onClick = { setup = true }, enabled = busy == null) {
                Text(if (connected) "Управление подключением" else "Подключить бесплатно")
            }
        }
        SectionCard("Данные для анализа") {
            val draft = review
            if (draft == null) {
                Hint("План, названия упражнений, рабочие подходы, паузы и оценка усилия. Выбери период журнала.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30, 90, 365).forEach { n ->
                        FilterChip(selected = n == days, enabled = busy == null,
                            onClick = { days = n }, label = { Text("$n дн.") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Включить данные здоровья", Modifier.weight(1f), fontSize = 14.sp)
                    Switch(checked = health, onCheckedChange = { health = it }, enabled = busy == null)
                }
                Hint("По желанию · пульс, восстановление, вес тела, сон, шаги и сводка Health Connect.")
                Button(onClick = { vm.prepareReview(days, health) }, enabled = busy == null && plan.size == 7,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Подготовить запрос") }
            } else {
                Text("${draft.days} дн. · занятий в журнале ${draft.total}", fontWeight = FontWeight.Bold)
                Hint("Подробно ${draft.detailed} из ${draft.total} · ${draft.text.length} знаков. " +
                    if (draft.health) "С данными здоровья, если доступны." else "Без пульса, веса тела и Health Connect.")
                if (draft.detailed < draft.total) Hint("Остальные занятия учтены в недельных итогах.")
                if (!connected || result != null) TextButton(onClick = { preview = true }) { Text("Посмотреть запрос") }
                if (result == null && connected) {
                    Hint("После подтверждения эта сводка уйдёт в Cloudflare. Проверь текст на личные данные.")
                    Button(onClick = { preview = true }, enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
                        Text("Проверить и отправить")
                    }
                }
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(draft.text))
                    copied = true
                    manual = true
                }, modifier = Modifier.fillMaxWidth()) { Text(if (copied) "Запрос скопирован" else "Скопировать запрос") }
                TextButton(onClick = { vm.clearReview(); manual = false }, enabled = busy == null) {
                    Text(if (result == null) "Изменить период и данные" else "Новый анализ")
                }
            }
        }
        busy?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(it, Modifier.padding(start = 10.dp))
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
        result?.let { AdvicePanel(vm, it, true) }
        if (result == null) {
            if (manual) AdvicePanel(vm, "", false)
            else TextButton(onClick = { manual = true }, enabled = busy == null) { Text("Вставить ответ из чата") }
        }
        SectionCard("Подсказки без ИИ") { Text(local ?: "Считаю…", fontSize = 13.sp) }
    }
    if (setup) ConnectionDialog(vm, connected) { setup = false }
    if (preview) review?.let { draft ->
        ReviewDialog(draft, connected && busy == null && result == null, { preview = false }) {
            preview = false
            vm.sendReview(draft)
        }
    }
}

@Composable
private fun ConnectionDialog(vm: AppViewModel, connected: Boolean, close: () -> Unit) {
    var account by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var linkFailed by remember { mutableStateOf(false) }
    val links = LocalUriHandler.current
    AlertDialog(onDismissRequest = close, title = { Text("Cloudflare Workers AI") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("В аккаунте Workers Free выбери Use REST API → Create a Workers AI API Token. Скопируй Account ID и токен. Не используй глобальный ключ.")
            TextButton(onClick = {
                linkFailed = runCatching { links.openUri("https://dash.cloudflare.com/?to=/:account/ai/workers-ai") }.isFailure
            }) { Text("Открыть Workers AI") }
            if (linkFailed) Hint("В браузере открой dash.cloudflare.com → Workers AI.")
            OutlinedTextField(account, { account = it.trim() }, label = { Text("Account ID") },
                singleLine = true, isError = account.isNotEmpty() && !WorkersAi.validAccount(account),
                supportingText = { Text("32 символа · цифры и буквы a–f") })
            OutlinedTextField(token, { token = it.trim() }, label = { Text("API Token") },
                singleLine = true, isError = token.isNotEmpty() && !WorkersAi.validToken(token),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Hint("Сохраняется в зашифрованном виде. Проверка доступа произойдёт при первом запросе.")
            if (connected) TextButton(onClick = { vm.configureWorkers("", ""); close() }) {
                Text("Удалить подключение", color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = {
        TextButton(onClick = { vm.configureWorkers(account, token); close() },
            enabled = WorkersAi.validAccount(account) && WorkersAi.validToken(token)) { Text("Сохранить") }
    }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable
private fun ReviewDialog(draft: Review, canSend: Boolean, close: () -> Unit, send: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Текст запроса") }, text = {
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            val chunks = draft.text.chunked(2000)
            items(chunks.size) { i -> Text(chunks[i], fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }, confirmButton = {
        if (canSend) TextButton(onClick = send) { Text("Отправить в Cloudflare") }
    }, dismissButton = { TextButton(onClick = close) { Text("Закрыть") } })
}

@Composable
private fun AdvicePanel(vm: AppViewModel, raw: String, fromApi: Boolean) {
    var input by remember(raw) { mutableStateOf(raw) }
    var checked by remember(raw) { mutableStateOf(fromApi) }
    val active by vm.workout.collectAsState()
    val plan by vm.plan.collectAsState()
    val advice = remember(input, checked, plan) {
        if (checked) runCatching { vm.parseAdvice(input) }.getOrNull() else null
    }
    SectionCard(if (fromApi) "Ответ GPT-OSS-120B" else "Ответ из чата") {
        if (advice == null) {
            OutlinedTextField(input, {
                input = it.take(48001)
                checked = false
            }, label = { Text("Ответ ИИ · JSON") }, maxLines = 7, modifier = Modifier.fillMaxWidth())
            if (checked) Hint("Ответ не соответствует формату. План не менялся. Проверь analysis и correctedProgram, порядок силовых дней, упражнения и цели.")
            OutlinedButton(onClick = { checked = true }, enabled = input.isNotBlank()) { Text("Проверить ответ") }
        } else {
            Text(advice.analysis)
            if (advice.exercises.isNotEmpty()) {
                advice.exercises.groupBy { it.dayId }.forEach { (day, rows) ->
                    Text(Fmt.dow(vm.settings.schedule().weekday(day)), color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold)
                    rows.forEach { e ->
                        val pair = e.partnerId?.let { id -> " + " + rows.first { it.id == id }.name }.orEmpty()
                        Text("${e.name}$pair · ${e.setsTarget}×${e.repsMin}–${e.repsMax} · ${e.restSec} с", fontSize = 14.sp)
                        if (e.notes.isNotBlank()) Hint(e.notes)
                    }
                }
                Hint("Будут заменены все силовые дни. Вернуть предыдущую программу можно в «План → Программа → Изменить».")
                Button(enabled = active == null, onClick = {
                    vm.replaceProgram(advice.exercises)
                    vm.clearReview()
                    checked = false
                    input = ""
                }) { Text("Применить программу") }
            }
            TextButton(onClick = { checked = false }) { Text("Показать JSON") }
        }
    }
}
