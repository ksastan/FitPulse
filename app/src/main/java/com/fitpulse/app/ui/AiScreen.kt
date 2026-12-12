package com.fitpulse.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.vm.AppViewModel

@Composable
fun AiScreen(vm: AppViewModel) {
    val busy by vm.aiBusy.collectAsState()
    val result by vm.aiResult.collectAsState()
    val error by vm.aiError.collectAsState()
    val local by vm.localSuggestions.collectAsState()

    val apiUrl by vm.settings.apiUrl.collectAsState()
    val apiKey by vm.settings.apiKey.collectAsState()
    val model by vm.settings.model.collectAsState()

    var urlEdit by remember(apiUrl) { mutableStateOf(apiUrl) }
    var keyEdit by remember(apiKey) { mutableStateOf(apiKey) }
    var modelEdit by remember(model) { mutableStateOf(model) }

    LaunchedEffect(Unit) { vm.loadLocalSuggestions() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            "GLM-анализ",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "Модель анализирует тренировки, веса, пульс, сон и шаги — и корректирует план: приоритет груди, 2 силовые в неделю по ≤ 40 минут.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
        )

        SectionCard("Подключение к GLM (z.ai)") {
            OutlinedTextField(
                urlEdit, { urlEdit = it },
                label = { Text("Адрес API (OpenAI-совместимый)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                keyEdit, { keyEdit = it },
                label = { Text("API-ключ") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            OutlinedTextField(
                modelEdit, { modelEdit = it },
                label = { Text("Модель") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            Button(
                onClick = {
                    vm.settings.setApiUrl(urlEdit.trim())
                    vm.settings.setApiKey(keyEdit.trim())
                    vm.settings.setModel(modelEdit.trim())
                },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
            ) { Text("Сохранить настройки") }
            Text(
                "Ключ хранится только на устройстве (SharedPreferences). Адрес по умолчанию: https://api.z.ai/api/paas/v4/, модель: glm-4.6. " +
                        "Ключ можно получить в кабинете z.ai → Manage API Keys.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Button(
            onClick = { vm.requestAiAnalysis() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Анализирую…")
            } else {
                Text("Проанализировать и скорректировать план")
            }
        }

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        result?.let {
            Spacer(Modifier.height(12.dp))
            SectionCard("Рекомендации GLM") {
                Text(it, fontSize = 14.sp)
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Подсказки без ИИ (двойная прогрессия)") {
            Text(local ?: "Считаю…", fontSize = 13.sp)
        }

        Spacer(Modifier.height(24.dp))
    }
}
