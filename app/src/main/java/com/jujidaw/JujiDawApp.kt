package com.jujidaw

import android.app.Application
import android.util.Log
import androidx.room.Room
import com.jujidaw.audio.AudioEngineManager
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.dxsloop.DxsloopModuleBackend
import com.jujidaw.audio.fimba.FimbaModuleBackend
import com.jujidaw.audio.hortator.HortatorModuleBackend
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.audio.x0x.X0xModuleBackend
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.data.PresetDatabase
import com.jujidaw.data.SettingsDataStore
import com.jujidaw.data.seedFactoryPresets
import com.jujidaw.engine.TransportController
import com.jujidaw.midi.MidiController
import com.jujidaw.midi.MidiRouter
import com.jujidaw.project.TrackInstrumentRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class JujiDawApp : Application() {

    val database: PresetDatabase by lazy {
        Room.databaseBuilder(
            this,
            PresetDatabase::class.java,
            "juji-daw-db"
        ).build()
    }

    val transportController: TransportController by lazy {
        TransportController()
    }

    /** Application-wide MIDI router.  Created on first access. */
    val midiRouter: MidiRouter by lazy {
        MidiRouter(MidiMappingStore(this)).also { it.load() }
    }

    /** App-scoped USB MIDI device scanner and receiver connected to [midiRouter]. */
    val midiController: MidiController by lazy {
        MidiController(this, midiRouter)
    }

    // Current project name (null = no project loaded / autosave only).
    var currentProjectName: String? = null

    /** App-wide scope for fire-and-forget work (auto-save, etc.). */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Start the audio engine at app level so it survives Activity transitions.
        if (SynthEngine.isLoaded) {
            ensureAudioEngineStarted()
        }
        TrackInstrumentRegistry.registerModule(JiantModuleBackend)
        TrackInstrumentRegistry.registerModule(FimbaModuleBackend)
        TrackInstrumentRegistry.registerModule(X0xModuleBackend)
        TrackInstrumentRegistry.registerModule(HortatorModuleBackend)
        TrackInstrumentRegistry.registerModule(DxsloopModuleBackend)

        // Hydrate persisted app settings and seed any missing factory presets.
        applicationScope.launch {
            try {
                SettingsDataStore(this@JujiDawApp).getSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("JujiDawApp", "Settings hydration failed", e)
            }
            try {
                seedFactoryPresets(database)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("JujiDawApp", "Factory preset seeding failed", e)
            }
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        AudioEngineManager.stop()
    }

    /** Start audio and keep transport sample conversion aligned with Oboe. */
    fun ensureAudioEngineStarted(): AudioEngineManager.StartResult {
        val result = AudioEngineManager.ensureStarted()
        if (result is AudioEngineManager.StartResult.Success && result.sampleRate > 0) {
            transportController.updateSampleRate(result.sampleRate)
        }
        return result
    }

    companion object {
        lateinit var instance: JujiDawApp
            private set
    }
}
