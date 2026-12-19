package com.fitpulse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fitpulse.app.ui.FitPulseTheme

/** Both Health Connect permission flows open this page without starting a workout. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitPulseTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("FitPulse и данные здоровья", style = MaterialTheme.typography.headlineSmall)
                        Text("FitPulse читает из Health Connect только разрешённые категории. Health Connect дополняет историю пульса. Текущий пульс и данные для таймера отдыха передаёт FitPulse на часах при отдельном разрешении. После завершения тренировки сохраняются сводки. Шаги, сон, активные и общие калории и тренировки помогают оценить нагрузку и восстановление.")
                        Text("Можно разрешить только пульс. Запись подходов доступна и без часов. Если разрешить запись, после завершения FitPulse передаёт в Health Connect тип занятия, время и собственные замеры пульса. Другие приложения с доступом на чтение могут получить эти данные.")
                        Text("Журнал, время на каждом значении ЧСС и сводки восстановления хранятся на телефоне. Замеры восстановления после тренировки не передаются в Health Connect. Замеры для повторной отправки очищаются после записи или при открытии приложения спустя 7 дней.")
                        Text("В разделе «Анализ» сводка создаётся на телефоне. По умолчанию в неё входят расписание, названия упражнений, рабочие подходы, паузы и оценка усилия. Пульс, восстановление, вес тела, сон, шаги и сводки Health Connect добавляются по желанию. Проверь текст перед отправкой. Только кнопка «Отправить в Cloudflare» передаёт сводку в Workers AI. Ручное копирование помещает её в буфер обмена.")
                        Text("Отозвать доступ можно в Health Connect → Разрешения для приложений → FitPulse. Это не удалит уже сохранённые записи журнала.")
                        Button(onClick = { finish() }) { Text("Вернуться") }
                    }
                }
            }
        }
    }
}
