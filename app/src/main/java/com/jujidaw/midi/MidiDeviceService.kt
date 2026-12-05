package com.jujidaw.midi

import android.media.midi.MidiDeviceService
import android.media.midi.MidiReceiver
import android.util.Log
import com.jujidaw.JujiDawApp

/**
 * MIDI device service for Android's MIDI framework.
 * Allows the app to be discovered as a MIDI receiver by external controllers.
 */
class MidiDeviceService : MidiDeviceService() {

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "MIDI Device Service created")
    }

    override fun onGetInputPortReceivers(): Array<MidiReceiver> {
        return arrayOf(object : MidiReceiver() {
            override fun onSend(msg: ByteArray?, offset: Int, count: Int, timestamp: Long) {
                // Forward to MidiController's handler
                handleMidiMessage(msg, offset, count)
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "MIDI Device Service destroyed")
    }

    private fun handleMidiMessage(msg: ByteArray?, offset: Int, count: Int) {
        val app = applicationContext as? JujiDawApp ?: return
        app.midiController.handleIncomingMessage(msg, offset, count)
    }

    companion object {
        private const val TAG = "JujiSynthMidi"
    }
}
