package com.fitpulse.watch

import com.fitpulse.link.Phase

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fitpulse.link.Command
import com.fitpulse.link.Link
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*

class WatchActivity : Activity(), MessageClient.OnMessageReceivedListener {
    private val permissions = arrayOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION)
    private val messages by lazy { Wearable.getMessageClient(this) }
    private lateinit var label: TextView
    private lateinit var heart: TextView
    private lateinit var action: Button
    private var render: Job? = null
    private var requested = false
    private var visible = false
    private var hint = "Открой тренировку на телефоне"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val inset = resources.displayMetrics.widthPixels / 8
            setPadding(inset, inset, inset, inset)
        }
        fun line(size: Float, color: String) = TextView(this).apply {
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(color))
            column.addView(this)
        }
        line(13f, "#80DDB5").text = getString(R.string.watch_label)
        label = line(15f, "#EEF3FA")
        heart = line(24f, "#FF9299")
        action = Button(this).apply {
            isAllCaps = false
            setOnClickListener {
                when {
                    TrainingService.running != null -> startService(
                        Intent(this@WatchActivity, TrainingService::class.java).setAction(Link.STOP))
                    !allowed() -> requestPermissions(permissions, 1)
                    else -> ready()
                }
            }
        }
        column.addView(action)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
            isFillViewport = true
            addView(column)
        })
    }

    override fun onStart() {
        super.onStart()
        visible = true
        messages.addListener(this).addOnSuccessListener {
            if (visible && TrainingService.running == null) {
                if (allowed()) ready()
                else if (!requested) {
                    requested = true
                    requestPermissions(permissions, 1)
                }
            }
        }.addOnFailureListener { hint = "Проверь связь с телефоном" }
        render = MainScope().launch {
            while (isActive) {
                val current = TrainingService.running
                val timer = TrainingService.timer
                val now = System.currentTimeMillis()
                label.text = when (timer?.phase) {
                    Phase.SET -> "Подход  ${timer.display(now)}"
                    Phase.REST -> "Отдых  ${timer.display(now)}"
                    Phase.READY -> "Отдых завершён"
                    else -> current?.sport?.title ?: TrainingService.error
                        ?: if (allowed()) hint else "Нужен доступ к пульсу и активности"
                }
                label.setTextColor(Color.parseColor(when (timer?.phase) {
                    Phase.SET -> "#FF986D"
                    Phase.REST -> "#75BCFF"
                    Phase.READY -> "#49E594"
                    else -> "#EEF3FA"
                }))
                heart.visibility = if (current == null) View.GONE else View.VISIBLE
                val bpm = TrainingService.last?.current(now, current?.session ?: 0L)
                heart.text = "♥ ${bpm ?: "—"}"
                action.text = when {
                    current != null -> "Стоп на часах"
                    !allowed() -> "Разрешить"
                    else -> "Подключить"
                }
                delay(500)
            }
        }
    }

    private fun allowed() = permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (allowed() && visible) ready()
    }

    // A public URI can only open this screen. Require a command from the paired FitPulse app.
    private fun ready() {
        TrainingService.error = null
        hint = "Запусти занятие на телефоне"
        Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { nodes ->
            if (nodes.isEmpty()) hint = "Телефон не подключён"
            nodes.forEach { messages.sendMessage(it.id, Link.READY, byteArrayOf()) }
        }.addOnFailureListener { hint = "Нет связи с телефоном" }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (visible && allowed() && TrainingService.running == null) ready()
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (!visible || !allowed() || event.path != Link.START || TrainingService.running != null) return
        val command = Command.parse(event.data) ?: return
        runCatching {
            startForegroundService(Intent(this, TrainingService::class.java)
                .putExtra("node", event.sourceNodeId).putExtra("command", command.encode()))
        }.onFailure { hint = "Открой FitPulse и повтори запуск" }
    }

    override fun onStop() {
        visible = false
        render?.cancel()
        messages.removeListener(this)
        super.onStop()
    }
}
