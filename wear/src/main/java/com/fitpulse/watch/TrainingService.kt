package com.fitpulse.watch

import com.fitpulse.link.WorkoutTimer
import com.fitpulse.link.Phase
import com.fitpulse.link.signalRestComplete

import com.fitpulse.link.Sport

import android.app.*
import android.content.Intent
import android.os.SystemClock
import androidx.health.services.client.*
import androidx.health.services.client.data.*
import com.fitpulse.link.Command
import com.fitpulse.link.Link
import com.fitpulse.link.Reading
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*

class TrainingService : Service(), ExerciseUpdateCallback, MessageClient.OnMessageReceivedListener {
    companion object {
        var running: Command? = null
            private set
        var last: Reading? = null
            private set
        var timer: WorkoutTimer? = null
            private set
        var error: String? = null
    }

    private val scope = MainScope()
    private val client by lazy { HealthServices.getClient(this).exerciseClient }
    private val messages by lazy { Wearable.getMessageClient(this) }
    private lateinit var phone: String
    private var starting: Job? = null
    private var stopping = false
    private var owned = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Link.STOP) {
            finish()
            return START_NOT_STICKY
        }
        if (running != null) return START_NOT_STICKY
        val command = Command.parse(requireNotNull(intent?.getByteArrayExtra("command"))) ?: return START_NOT_STICKY
        phone = requireNotNull(intent.getStringExtra("node"))
        val channel = "training"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Тренировка", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, WatchActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(command.sport.title)
            .setContentText("FitPulse · открыть и остановить")
            .setContentIntent(open).setOngoing(true).build())
        running = command
        messages.addListener(this)
        starting = scope.launch {
            try {
                withTimeout(20_000) { begin(command) }
            } catch (_: Exception) {
                finish("Не удалось начать. Проверь доступ к датчику")
            }
        }
        return START_NOT_STICKY
    }

    // ExerciseInfo exposes the status as an Int, but its IntDef is library-scoped in Health Services 1.0.
    @android.annotation.SuppressLint("RestrictedApi")
    private suspend fun begin(command: Command) {
        val caps = client.getCapabilities()
        val preferred = when (command.sport) {
            Sport.GYM -> listOf(ExerciseType.STRENGTH_TRAINING, ExerciseType.WEIGHTLIFTING)
            Sport.TENNIS -> listOf(ExerciseType.TENNIS)
            Sport.SQUASH -> listOf(ExerciseType.SQUASH)
            Sport.VOLLEYBALL -> listOf(ExerciseType.VOLLEYBALL)
            Sport.RUNNING -> listOf(ExerciseType.RUNNING)
            Sport.BIKING -> listOf(ExerciseType.BIKING)
            Sport.WALKING -> listOf(ExerciseType.WALKING)
            Sport.CARDIO -> emptyList()
        }
        val type = (preferred + ExerciseType.WORKOUT).firstOrNull {
            it in caps.supportedExerciseTypes &&
                DataType.HEART_RATE_BPM in caps.getExerciseTypeCapabilities(it).supportedDataTypes
        } ?: return finish("Пульс недоступен для этой тренировки")
        val info = client.getCurrentExerciseInfo()
        when (info.exerciseTrackedStatus) {
            ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS -> {
                val modes = setOf(BatchingMode.HEART_RATE_5_SECONDS).intersect(caps.supportedBatchingModeOverrides)
                client.setUpdateCallback(this)
                client.startExercise(ExerciseConfig(type, setOf(DataType.HEART_RATE_BPM),
                    isAutoPauseAndResumeEnabled = false, isGpsEnabled = false, batchingModeOverrides = modes))
            }
            ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS -> {
                // Reattach after process death. Never take over another app's workout.
                client.setUpdateCallback(this)
            }
            ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS -> {
                messages.sendMessage(phone, Link.BUSY, command.session.toString().toByteArray())
                return finish("Запись уже идёт в другом приложении. Заверши её и нажми «Подключить»")
            }
            else -> return finish("Не удалось проверить состояние тренировки")
        }
        owned = true
        status(if (type == ExerciseType.WORKOUT) "Общий режим · ждём пульс" else "Часы подключены · ждём пульс")
    }

    override fun onMessageReceived(event: MessageEvent) {
        val command = running ?: return
        if (stopping || event.sourceNodeId != phone) return
        when (event.path) {
            Link.STOP -> if (event.data.decodeToString() == command.session.toString()) finish()
            Link.TIMER -> if (!command.sport.cardio) {
                val now = System.currentTimeMillis()
                val update = WorkoutTimer.receive(event.data, command.session, timer, now) ?: return
                timer = update
                if (update.phase == Phase.READY && now - update.changedAt <= 10_000) signalRestComplete()
            }
        }
    }

    override fun onRegistered() = Unit
    override fun onRegistrationFailed(throwable: Throwable) = finish("Нет доступа к датчику")
    override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
    override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit

    override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
        val command = running ?: return
        val boot = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val readings = update.latestMetrics.getData(DataType.HEART_RATE_BPM).mapNotNull { point ->
            val accuracy = (point.accuracy as? HeartRateAccuracy)?.sensorStatus
            if (accuracy == HeartRateAccuracy.SensorStatus.NO_CONTACT ||
                accuracy == HeartRateAccuracy.SensorStatus.UNRELIABLE) return@mapNotNull null
            Reading(boot + point.timeDurationFromBoot.toMillis(), point.value.toInt())
                .takeIf { it.bpm in 1..300 && it.time >= command.session }
        }
        readings.maxByOrNull { it.time }?.let { last = it }
        readings.chunked(Link.MAX_BATCH).forEach {
            messages.sendMessage(phone, Link.PULSE, Link.encode(command.session, it))
        }
        if (update.exerciseStateInfo.state.isEnded) {
            owned = false
            finish()
        }
    }

    private fun status(text: String) {
        messages.sendMessage(phone, Link.STATUS, "${running?.session}/$text".toByteArray())
    }

    private fun finish(reason: String? = null) {
        if (stopping) return
        stopping = true
        scope.launch {
            starting?.join()
            if (owned) {
                runCatching { withTimeout(3000) { client.endExercise() } }
                owned = false
            }
            error = reason
            if (running != null) status(reason ?: "Остановлено на часах")
            stopSelf()
        }
    }

    override fun onDestroy() {
        messages.removeListener(this)
        if (owned) client.endExerciseAsync()
        client.clearUpdateCallbackAsync(this)
        scope.cancel()
        running = null
        timer = null
        last = null
        super.onDestroy()
    }
}
