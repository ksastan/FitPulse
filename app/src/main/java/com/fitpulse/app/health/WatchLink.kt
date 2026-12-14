package com.fitpulse.app.health

import com.fitpulse.link.WorkoutTimer

import com.fitpulse.app.data.activitySport

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.fitpulse.app.data.FitPulseDatabase
import com.fitpulse.app.data.LiveHr
import com.fitpulse.link.Command
import com.fitpulse.link.Link
import com.google.android.gms.wearable.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

object WatchLink {
    val status = MutableStateFlow("Открой FitPulse на часах")
    private const val manual = "Открой FitPulse на часах и разреши измерение пульса"

    fun open(context: Context) {
        status.value = manual
        Wearable.getCapabilityClient(context).getCapability("fitpulse_hr", CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { capability ->
                val node = capability.nodes.maxByOrNull { it.isNearby }
                if (node == null) {
                    status.value = "Проверь связь и установку FitPulse на часах"
                    return@addOnSuccessListener
                }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("${context.packageName}://workout"))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                runCatching { RemoteActivityHelper(context).startRemoteActivity(intent, node.id) }
            }.addOnFailureListener { status.value = "Нет связи с Wear OS" }
    }

    @Volatile private var timer: WorkoutTimer? = null
    @Volatile private var lastSync = 0L

    fun updateTimer(context: Context, value: WorkoutTimer) {
        timer = value
        Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
            if (value == timer) nodes.forEach {
                Wearable.getMessageClient(context).sendMessage(it.id, Link.TIMER, value.encode())
            }
        }
    }

    // Reconcile after reconnect or a late watch start. The watch ignores repeats.
    fun syncTimer(messages: MessageClient, node: String, session: Long) {
        val value = timer?.takeIf { it.session == session } ?: return
        val now = System.currentTimeMillis()
        if (now - lastSync < 15_000) return
        lastSync = now
        messages.sendMessage(node, Link.TIMER, value.encode())
    }

    fun stop(context: Context, token: Long) {
        timer = null
        lastSync = 0
        Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
            nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, Link.STOP, token.toString().toByteArray()) }
        }
    }
}

// WearableListenerService dispatches on a background thread, even when the phone UI is asleep.
// Keep the callback alive until the Room transaction has committed.
class PulseListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val db = FitPulseDatabase.get(this)
        val dao = db.sessionDao()
        val messages = Wearable.getMessageClient(this)
        runBlocking {
            db.withTransaction {
                val session = dao.activeSession()
                val token = session?.startedAt
                when (event.path) {
                    Link.READY -> if (session != null) {
                        messages.sendMessage(event.sourceNodeId, Link.START, Command(session.startedAt, session.activitySport).encode())
                    }
                    Link.BUSY -> if (session != null && event.data.decodeToString() == token.toString()) {
                        dao.updateSession(session.copy(exportState = HealthExport.BUSY))
                    }
                    Link.STATUS -> {
                        val data = event.data.decodeToString()
                        if (session != null && data.startsWith("$token/")) WatchLink.status.value = data.substringAfter('/')
                    }
                    Link.PULSE -> {
                        if (event.data.size < 8) return@withTransaction
                        val sender = java.nio.ByteBuffer.wrap(event.data).long
                        if (session == null || sender != token) {
                            // Stop an orphaned workout when a disconnected watch reconnects.
                            messages.sendMessage(event.sourceNodeId, Link.STOP, sender.toString().toByteArray())
                            return@withTransaction
                        }
                        val values = Link.decode(event.data, session.startedAt, System.currentTimeMillis())
                        if (values.isNotEmpty()) {
                            WatchLink.syncTimer(messages, event.sourceNodeId, sender)
                            dao.addPulse(values.map { LiveHr(session.id, it.time, it.bpm) })
                            WatchLink.status.value = "Ждём свежий пульс с часов"
                        }
                    }
                }
            }
        }
    }
}
