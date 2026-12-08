package com.jujidaw.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Application-level owner of the native audio engine lifecycle.
 *
 * This manager keeps the engine running across Activity lifecycle transitions
 * (file pickers, permission dialogs, configuration changes), adapts Oboe latency/buffer
 * settings when Bluetooth A2DP/BLE audio is active, and cleanly recovers when output
 * routes change mid-session (`ErrorDisconnected`).
 */
object AudioEngineManager {

    /** Result of an engine start attempt. */
    sealed class StartResult {
        data class Success(val sampleRate: Int, val framesPerBurst: Int) : StartResult()
        data class Failure(val message: String) : StartResult()
    }

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val stateLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    @OptIn(ExperimentalCoroutinesApi::class)
    private val routeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var routeCheckJob: Job? = null

    @Volatile
    private var audioManager: AudioManager? = null

    @Volatile
    private var lastBluetoothActive: Boolean = false

    @Volatile
    private var desiredStarted: Boolean = false

    @Volatile
    private var deviceCallbackRegistered: Boolean = false

    /** Optional app-level hook notified whenever a route-change reopen yields a sample rate update. */
    @Volatile
    var onSampleRateChanged: ((sampleRate: Int) -> Unit)? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            scheduleRouteCheck()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            scheduleRouteCheck()
        }
    }

    /** Bind an application context once so Bluetooth route changes trigger safe stream tuning & recovery. */
    fun bindContext(context: Context) {
        val mgr = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        synchronized(stateLock) {
            if (audioManager == null) {
                audioManager = mgr
            }
            if (!deviceCallbackRegistered) {
                mgr.registerAudioDeviceCallback(deviceCallback, mainHandler)
                deviceCallbackRegistered = true
            }
        }
    }

    private fun isBluetoothType(type: Int): Boolean =
        when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> true
            else ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                } else {
                    false
                }
        }

    private fun isWiredOrUsbType(type: Int): Boolean =
        when (type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> true
            else -> false
        }

    private fun isBluetoothOutputActive(mgr: AudioManager? = audioManager): Boolean {
        val manager = mgr ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val mediaAttrs =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                val activeDevices = manager.getAudioDevicesForAttributes(mediaAttrs)
                if (activeDevices.isNotEmpty()) {
                    return@runCatching activeDevices.any { isBluetoothType(it.type) }
                }
            }
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            if (outputs.any { isWiredOrUsbType(it.type) }) {
                false
            } else {
                outputs.any { isBluetoothType(it.type) }
            }
        }.getOrDefault(false)
    }

    private fun scheduleRouteCheck() {
        if (!desiredStarted || !SynthEngine.isLoaded) return
        routeCheckJob?.cancel()
        routeCheckJob =
            routeScope.launch {
                delay(180L)
                restartForRouteChange()
            }
    }

    private fun restartForRouteChange() {
        val reopenedRate: Int? =
            synchronized(stateLock) {
                if (!desiredStarted || !SynthEngine.isLoaded) return@synchronized null
                val btNow = isBluetoothOutputActive()
                val nativeAlive = SynthEngine.isRunning()
                if (nativeAlive && btNow == lastBluetoothActive) {
                    return@synchronized null
                }
                LOGI("AudioEngineManager: audio route changed (bt=$btNow, nativeAlive=$nativeAlive), reopening stream")
                if (nativeAlive) {
                    SynthEngine.nativeStop()
                }
                _isRunning.value = false
                when (val res = startInternalLocked()) {
                    is StartResult.Success -> res.sampleRate.takeIf { it > 0 }
                    is StartResult.Failure -> null
                }
            }
        if (reopenedRate != null) {
            onSampleRateChanged?.invoke(reopenedRate)
        }
    }

    /** Start the engine if it is not already running. Idempotent. */
    fun ensureStarted(): StartResult {
        synchronized(stateLock) {
            desiredStarted = true
            val btNow = isBluetoothOutputActive()
            if (_isRunning.value && SynthEngine.isRunning() && btNow == lastBluetoothActive) {
                return StartResult.Success(
                    sampleRate = SynthEngine.getNativeSampleRate(),
                    framesPerBurst = SynthEngine.getNativeFramesPerBurst(),
                )
            }
            if (_isRunning.value && SynthEngine.isRunning() && btNow != lastBluetoothActive) {
                SynthEngine.nativeStop()
            }
            _isRunning.value = false
            return startInternalLocked()
        }
    }

    /** Explicit start; useful for retry after a failure. */
    fun start(): StartResult =
        synchronized(stateLock) {
            desiredStarted = true
            startInternalLocked()
        }

    private fun startInternalLocked(): StartResult {
        _lastError.value = null
        val btNow = isBluetoothOutputActive()
        lastBluetoothActive = btNow
        if (SynthEngine.isLoaded) {
            SynthEngine.nativeSetBluetoothOutput(btNow)
        }
        val ok = SynthEngine.nativeStart()
        _isRunning.value = ok
        return if (ok) {
            LOGI("AudioEngineManager: engine started (bt=$btNow)")
            StartResult.Success(
                sampleRate = SynthEngine.getNativeSampleRate(),
                framesPerBurst = SynthEngine.getNativeFramesPerBurst(),
            )
        } else {
            val msg = SynthEngine.getNativeLastError()
                ?.takeIf { it.isNotBlank() }
                ?: "Audio engine failed to start"
            _lastError.value = msg
            LOGE("AudioEngineManager: $msg")
            StartResult.Failure(msg)
        }
    }

    /** Stop the engine. Safe to call multiple times. */
    fun stop() {
        synchronized(stateLock) {
            desiredStarted = false
            routeCheckJob?.cancel()
            routeCheckJob = null
            if (!_isRunning.value && !SynthEngine.isRunning()) return
            SynthEngine.nativeStop()
            _isRunning.value = false
            LOGI("AudioEngineManager: engine stopped")
        }
    }

    /**
     * Convenience: ensure the engine is started and show a Toast on failure.
     * Intended for use from Activities.
     */
    fun ensureStartedWithToast(context: Context): Boolean {
        bindContext(context)
        return when (val result = ensureStarted()) {
            is StartResult.Success -> true
            is StartResult.Failure -> {
                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                false
            }
        }
    }

    private fun LOGI(msg: String) = android.util.Log.i("JujiDaw", msg)
    private fun LOGE(msg: String) = android.util.Log.e("JujiDaw", msg)
}
