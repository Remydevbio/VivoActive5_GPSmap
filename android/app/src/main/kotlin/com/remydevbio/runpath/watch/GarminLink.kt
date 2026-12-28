package com.remydevbio.runpath.watch

import android.content.Context
import android.util.Log
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import com.remydevbio.runpath.BuildConfig
import com.remydevbio.runpath.core.Link
import com.remydevbio.runpath.core.WatchError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

sealed interface WatchState {
    data object Connecting : WatchState
    data class Problem(val text: String) : WatchState
    data class Ready(val name: String) : WatchState
}

/** The connection through the Garmin Connect app, which owns the Bluetooth link to the watch. */
class GarminLink(private val context: Context) : Link {
    private val iq = ConnectIQ.getInstance(
        context, if (BuildConfig.GARMIN_SIMULATOR) ConnectIQ.IQConnectType.TETHERED else ConnectIQ.IQConnectType.WIRELESS)
    private val app = IQApp(APP_ID)
    private val _state = MutableStateFlow<WatchState>(WatchState.Connecting)
    val state: StateFlow<WatchState> = _state
    private var device: IQDevice? = null
    private var started = false
    private val one = Mutex()
    private var waiting: Pair<Map<String, Any>, CompletableDeferred<Map<*, *>>>? = null

    /** Safe to call again, for example after Garmin Connect was installed or Bluetooth was turned on. */
    fun start() {
        if (started) { findWatch(); return }
        started = true
        _state.value = WatchState.Connecting
        try {
            iq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
                override fun onSdkReady() = findWatch()
                override fun onInitializeError(e: ConnectIQ.IQSdkErrorStatus) {
                    started = false
                    _state.value = WatchState.Problem(when (e) {
                        ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED -> "Install the Garmin Connect app and pair your watch with it."
                        ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED -> "Update the Garmin Connect app."
                        else -> "Garmin Connect does not respond. Open it once, then try again."
                    })
                }
                override fun onSdkShutDown() { started = false; device = null }
            })
        } catch (e: Exception) {
            started = false
            _state.value = WatchState.Problem("Garmin Connect does not respond. Open it once, then try again.")
        }
    }

    private fun findWatch() {
        try {
            val known = iq.knownDevices.orEmpty()
            if (known.isEmpty()) { _state.value = WatchState.Problem("No watch is paired in Garmin Connect."); return }
            for (d in known) {
                iq.registerForDeviceEvents(d) { dev, _ -> update(known, dev) }
                iq.registerForAppEvents(d, app) { _, _, data, status -> if (status == ConnectIQ.IQMessageStatus.SUCCESS) received(data) }
            }
            update(known, null)
        } catch (e: Exception) {
            started = false
            _state.value = WatchState.Problem("Garmin Connect does not respond. Open it once, then try again.")
        }
    }

    private fun update(known: List<IQDevice>, changed: IQDevice?) {
        val ready = known.firstOrNull {
            it != changed && status(it) == IQDevice.IQDeviceStatus.CONNECTED || it == changed && status(changed) == IQDevice.IQDeviceStatus.CONNECTED
        }
        device = ready
        _state.value = if (ready != null) WatchState.Ready(ready.friendlyName ?: "Watch")
        else WatchState.Problem("${known.first().friendlyName ?: "The watch"} is not connected. Turn on Bluetooth and keep it close.")
    }

    private fun status(d: IQDevice) = try { iq.getDeviceStatus(d) } catch (_: Exception) { null }

    private fun received(data: List<Any?>) {
        val (msg, answer) = waiting ?: return
        for (r in data) {
            // A late reply to an earlier message must not count for this one.
            if (r is Map<*, *> && r["t"] == msg["t"] && (r["i"] as? Number)?.toInt() == msg["i"]) answer.complete(r)
        }
    }

    override suspend fun ask(msg: Map<String, Any>): Map<*, *> = one.withLock {
        val d = device ?: withTimeoutOrProblem()
        val answer = CompletableDeferred<Map<*, *>>()
        val sent = CompletableDeferred<ConnectIQ.IQMessageStatus>()
        waiting = msg to answer
        try {
            try {
                // The SDK converts and hands over the message on the calling thread.
                withContext(Dispatchers.IO) { iq.sendMessage(d, app, HashMap(msg)) { _, _, s -> sent.complete(s) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RunPath", "sendMessage failed", e)
                throw WatchError("Garmin Connect could not send to the watch.")
            }
            val s = withTimeout(60_000) { sent.await() }
            if (s != ConnectIQ.IQMessageStatus.SUCCESS) throw WatchError(when (s) {
                ConnectIQ.IQMessageStatus.FAILURE_DEVICE_NOT_CONNECTED -> "The watch is not connected."
                ConnectIQ.IQMessageStatus.FAILURE_MESSAGE_TOO_LARGE -> "The route is too large for the watch."
                else -> "Sending to the watch failed. Try again, with the watch close to the phone."
            })
            if (BuildConfig.GARMIN_SIMULATOR) {
                // Garmin's simulator (SDK 9.1 and 9.2 on Linux) crashes when the watch replies.
                delay(2500)
                return@withLock mapOf("ok" to true)
            }
            withTimeout(25_000) { answer.await() }
        } finally {
            waiting = null
        }
    }

    private suspend fun withTimeoutOrProblem(): IQDevice {
        try { withTimeout(8000) { state.first { it !is WatchState.Connecting } } } catch (_: TimeoutCancellationException) { }
        return device ?: throw WatchError((state.value as? WatchState.Problem)?.text ?: "Garmin Connect does not respond.")
    }

    fun stop() {
        if (started) try { iq.unregisterAllForEvents(); iq.shutdown(context) } catch (_: Exception) { }
        started = false
    }

    private companion object {
        /** The id in the watch app's manifest.xml. */
        const val APP_ID = "8eadba5a662f495a92e8fa745c26890b"
    }
}
