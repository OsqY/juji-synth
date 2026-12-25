package com.jujidaw

import android.app.Application
import android.util.Log
import androidx.room.Room
import com.jujidaw.audio.AudioEngineManager
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.amb.AmbModuleBackend
import com.jujidaw.audio.coralflower.CoralflowerModuleBackend
import com.jujidaw.audio.dxsloop.DxsloopModuleBackend
import com.jujidaw.audio.fmini.FminiModuleBackend
import com.jujidaw.audio.fimba.FimbaModuleBackend
import com.jujidaw.audio.hortator.HortatorModuleBackend
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.audio.x0x.X0xModuleBackend
import com.jujidaw.audio.zp12.Zp12ModuleBackend
import com.jujidaw.audio.tastywaves.TastywavesModuleBackend
import com.jujidaw.audio.tessera.TesseraModuleBackend
import com.jujidaw.audio.loom.LoomModuleBackend
import com.jujidaw.audio.screw.ScrewModuleBackend
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.data.PresetDatabase
import com.jujidaw.data.SettingsDataStore
import com.jujidaw.data.seedFactoryPresets
import com.jujidaw.engine.AutomationRecorder
import com.jujidaw.engine.AutomationRecorderHub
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

    val automationRecorder: AutomationRecorder by lazy {
        AutomationRecorder(
            tickProvider = {
                transportController.transportState.position.toTicks(
                    transportController.transportState.timeSignature,
                )
            },
            isPlayingProvider = { transportController.transportState.playing },
            isRecordingProvider = { transportController.transportState.recording },
            loopRangeProvider = {
                val arr = transportController.arrangement
                Triple(arr.loopEnabled, arr.loopStartTick, arr.loopEndTick)
            },
        )
    }

    /** Single application-wide DataStore repository for banked MIDI controller mappings. */
    val midiMappingStore: MidiMappingStore by lazy {
        MidiMappingStore(this)
    }

    /** Application-wide MIDI router.  Created on first access. */
    val midiRouter: MidiRouter by lazy {
        MidiRouter(midiMappingStore).also { it.load() }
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
        AutomationRecorderHub.instance = automationRecorder

        // Start the audio engine at app level so it survives Activity transitions.
        AudioEngineManager.onSampleRateChanged = { rate ->
            transportController.updateSampleRate(rate)
        }
        AudioEngineManager.bindContext(this)
        if (SynthEngine.isLoaded) {
            ensureAudioEngineStarted()
        }
        TrackInstrumentRegistry.registerModule(JiantModuleBackend)
        TrackInstrumentRegistry.registerModule(FimbaModuleBackend)
        TrackInstrumentRegistry.registerModule(X0xModuleBackend)
        TrackInstrumentRegistry.registerModule(HortatorModuleBackend)
        TrackInstrumentRegistry.registerModule(DxsloopModuleBackend)
        TrackInstrumentRegistry.registerModule(AmbModuleBackend)
        TrackInstrumentRegistry.registerModule(FminiModuleBackend)
        TrackInstrumentRegistry.registerModule(CoralflowerModuleBackend)
        TrackInstrumentRegistry.registerModule(Zp12ModuleBackend)
        TrackInstrumentRegistry.registerModule(TastywavesModuleBackend)
        TrackInstrumentRegistry.registerModule(TesseraModuleBackend)
        TrackInstrumentRegistry.registerModule(LoomModuleBackend)
        TrackInstrumentRegistry.registerModule(ScrewModuleBackend)

        // Hydrate persisted app settings, MIDI banks, and factory presets on startup.
        midiRouter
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
        AudioEngineManager.bindContext(this)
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
