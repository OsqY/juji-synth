package com.jujidaw.ui.fm1

import com.jujidaw.project.PadSettings
import com.jujidaw.project.ProjectRepository
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionController
import com.jujidaw.project.TrackSoundSource
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToInt

internal data class PadTargetResolution(
    val padIndex: Int,
    val willOverwrite: Boolean,
)

internal data class TrimFrameRange(
    val startFrame: Int,
    val endFrame: Int,
) {
    val frameCount: Int get() = (endFrame - startFrame).coerceAtLeast(1)
}

internal data class WavFileMetadata(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val dataOffset: Int,
    val totalFrames: Int,
)

internal data class StagedResampleClip(
    val moduleId: String,
    val moduleShortName: String,
    val defaultClipName: String,
    val tempWavPath: String,
    val totalFrames: Int,
    val sampleRate: Int,
    val channels: Int,
    val bpm: Float,
    val beatsPerBar: Int,
    val defaultDestination: Fm1ResampleDestination,
    val sourceTrackIndex: Int,
)

internal fun formatPadSlotShort(globalIndex: Int): String {
    val safe = globalIndex.coerceIn(0, 31)
    val bank = if (safe < 16) "A" else "B"
    return "$bank${safe % 16 + 1}"
}

internal fun resolveNextEmptyPadIndex(
    pads: List<PadSettings>,
    selectedPad: Int,
): PadTargetResolution {
    for (idx in 0 until 32) {
        val pad = pads.getOrNull(idx)
        if (pad == null || (pad.samplePath.isBlank() && !pad.params.synthMode)) {
            return PadTargetResolution(padIndex = idx, willOverwrite = false)
        }
    }
    return PadTargetResolution(
        padIndex = selectedPad.coerceIn(0, 31),
        willOverwrite = true,
    )
}

internal fun resolveResampleTimelineTrack(
    activeTrack: Int,
    trackSources: Map<Int, TrackSoundSource>,
    trackCount: Int = 16,
): Int {
    if (trackCount <= 0) return 0
    val safeActive = activeTrack.coerceIn(0, trackCount - 1)
    if (trackSources[safeActive] !is TrackSoundSource.FirmwareModule) {
        return safeActive
    }
    for (offset in 1 until trackCount) {
        val candidate = (safeActive + offset) % trackCount
        val src = trackSources[candidate]
        if (src !is TrackSoundSource.FirmwareModule && src !is TrackSoundSource.Felucca) {
            return candidate
        }
    }
    for (offset in 1 until trackCount) {
        val candidate = (safeActive + offset) % trackCount
        if (trackSources[candidate] !is TrackSoundSource.FirmwareModule) {
            return candidate
        }
    }
    return safeActive
}

internal fun computeTrimmedFrameRange(
    totalFrames: Int,
    startFraction: Float,
    endFraction: Float,
    minFrames: Int = 256,
): TrimFrameRange {
    val safeTotal = totalFrames.coerceAtLeast(1)
    val effectiveMin = minFrames.coerceIn(1, safeTotal)
    val sFrac = if (startFraction.isFinite()) startFraction.coerceIn(0f, 1f) else 0f
    val eFrac = if (endFraction.isFinite()) endFraction.coerceIn(0f, 1f) else 1f
    var start = (sFrac * safeTotal).roundToInt().coerceIn(0, safeTotal - effectiveMin)
    var end = (eFrac * safeTotal).roundToInt().coerceIn(effectiveMin, safeTotal)
    if (end - start < effectiveMin) {
        end = (start + effectiveMin).coerceAtMost(safeTotal)
        if (end - start < effectiveMin) {
            start = (end - effectiveMin).coerceAtLeast(0)
        }
    }
    return TrimFrameRange(startFrame = start, endFrame = end)
}

internal fun snapFrameToBeatGrid(
    frame: Int,
    totalFrames: Int,
    bpm: Float,
    sampleRate: Int,
    beatsPerBar: Int,
    snapToBar: Boolean,
): Int {
    val safeTotal = totalFrames.coerceAtLeast(1)
    val safeBpm = bpm.coerceIn(30f, 300f).toDouble()
    val safeRate = sampleRate.coerceIn(8000, 192000).toDouble()
    val safeBeats = beatsPerBar.coerceIn(1, 16)
    val framesPerBeat = safeRate * (60.0 / safeBpm)
    val gridFrames = if (snapToBar) framesPerBeat * safeBeats else framesPerBeat
    if (gridFrames < 1.0) return frame.coerceIn(0, safeTotal)
    val snapped = (kotlin.math.round(frame / gridFrames) * gridFrames).roundToInt()
    return snapped.coerceIn(0, safeTotal)
}

internal fun formatResampleDuration(
    frames: Int,
    sampleRate: Int,
    bpm: Float,
    beatsPerBar: Int,
): String {
    val safeRate = sampleRate.coerceIn(8000, 192000).toDouble()
    val safeBpm = bpm.coerceIn(30f, 300f).toDouble()
    val safeBeats = beatsPerBar.coerceIn(1, 16).toDouble()
    val seconds = frames.coerceAtLeast(0).toDouble() / safeRate
    val beats = seconds * (safeBpm / 60.0)
    val bars = beats / safeBeats
    return if (bars >= 1.0) {
        String.format(Locale.US, "%.2fs · %.1f bars", seconds, bars)
    } else {
        String.format(Locale.US, "%.2fs · %.1f beats", seconds, beats)
    }
}

internal fun sanitizeResampleClipName(
    raw: String,
    fallback: String,
): String {
    val cleaned =
        raw.trim()
            .replace(Regex("[^A-Za-z0-9_\\-]+"), "_")
            .trim('_')
            .take(40)
    return cleaned.ifBlank { fallback }
}

internal fun nextAutoNumberedClipName(
    moduleId: String,
    existingNames: Set<String>,
): String {
    val lowerExisting = existingNames.map { it.lowercase(Locale.US) }.toSet()
    val prefix = "${moduleId.lowercase(Locale.US)}_resample_"
    var n = 1
    while (true) {
        val candidate = "$prefix${String.format(Locale.US, "%02d", n)}"
        if (candidate !in lowerExisting) {
            return candidate
        }
        n++
    }
}

internal fun commitResampleToPad(
    controller: StudioSessionController,
    padIndex: Int,
    wavAbsolutePath: String,
    clipName: String,
): Boolean {
    if (padIndex !in 0 until 32) return false
    val slotLabel = formatPadSlotShort(padIndex)
    return controller.commitEdit(
        kind = StudioEditKind.PAD_SETTINGS,
        label = "Resample to $slotLabel",
        syncEngine = true,
    ) { doc ->
        val updatedPads = doc.pads.toMutableList()
        while (updatedPads.size < 32) {
            updatedPads.add(PadSettings())
        }
        val existing = updatedPads[padIndex]
        updatedPads[padIndex] =
            existing.copy(
                samplePath = wavAbsolutePath,
                name = clipName,
                synthPresetName = "",
                params = existing.params.copy(synthMode = false),
            )
        doc.copy(
            pads = updatedPads,
            padFeluccaStates = doc.padFeluccaStates - padIndex,
        )
    }
}

internal object WavTrimWriter {
    fun readMetadata(wavFile: File): WavFileMetadata? {
        if (!wavFile.isFile || wavFile.length() < 44L) return null
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val header = ByteArray(12)
                if (raf.read(header) != 12) return null
                if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF") return null
                if (String(header, 8, 4, Charsets.US_ASCII) != "WAVE") return null

                var sampleRate = 0
                var channels = 0
                var bitsPerSample = 0
                var dataOffset = -1
                var dataSize = 0

                val chunkHeader = ByteArray(8)
                while (raf.filePointer + 8L <= raf.length()) {
                    if (raf.read(chunkHeader) != 8) break
                    val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val chunkSize =
                        ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (chunkSize < 0) break
                    val payloadPos = raf.filePointer
                    when (chunkId) {
                        "fmt " -> {
                            if (chunkSize >= 16) {
                                val fmt = ByteArray(16)
                                if (raf.read(fmt) != 16) return null
                                val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                                val audioFormat = bb.short.toInt() and 0xFFFF
                                if (audioFormat != 1) return null
                                channels = bb.short.toInt() and 0xFFFF
                                sampleRate = bb.int
                                bb.int // byteRate
                                bb.short // blockAlign
                                bitsPerSample = bb.short.toInt() and 0xFFFF
                            }
                        }
                        "data" -> {
                            dataOffset = payloadPos.toInt()
                            dataSize = minOf(chunkSize.toLong(), raf.length() - payloadPos).toInt()
                            break
                        }
                    }
                    val nextPos = payloadPos + chunkSize + (chunkSize and 1)
                    if (nextPos > raf.length()) break
                    raf.seek(nextPos)
                }

                if (sampleRate <= 0 || channels <= 0 || bitsPerSample !in setOf(8, 16, 24, 32) || dataOffset < 0) {
                    return null
                }
                val bytesPerFrame = channels * (bitsPerSample / 8)
                if (bytesPerFrame <= 0) return null
                val totalFrames = dataSize / bytesPerFrame
                if (totalFrames <= 0) return null
                WavFileMetadata(
                    sampleRate = sampleRate,
                    channels = channels,
                    bitsPerSample = bitsPerSample,
                    dataOffset = dataOffset,
                    totalFrames = totalFrames,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun readPcmSliceBytes(
        srcFile: File,
        startFrame: Int,
        endFrame: Int,
    ): Pair<WavFileMetadata, ByteArray>? {
        val meta = readMetadata(srcFile) ?: return null
        val bytesPerFrame = meta.channels * (meta.bitsPerSample / 8)
        val safeStart = startFrame.coerceIn(0, meta.totalFrames - 1)
        val safeEnd = endFrame.coerceIn(safeStart + 1, meta.totalFrames)
        val byteCountLong = (safeEnd - safeStart).toLong() * bytesPerFrame.toLong()
        if (byteCountLong <= 0L || byteCountLong > Int.MAX_VALUE.toLong()) return null
        val byteCount = byteCountLong.toInt()
        return try {
            RandomAccessFile(srcFile, "r").use { raf ->
                raf.seek(meta.dataOffset.toLong() + safeStart.toLong() * bytesPerFrame.toLong())
                val bytes = ByteArray(byteCount)
                raf.readFully(bytes)
                meta to bytes
            }
        } catch (_: Exception) {
            null
        }
    }

    fun trimStereoWav(
        srcFile: File,
        dstFile: File,
        startFrame: Int,
        endFrame: Int,
    ): Boolean {
        val slice = readPcmSliceBytes(srcFile, startFrame, endFrame) ?: return false
        val (meta, pcmBytes) = slice
        if (pcmBytes.isEmpty()) return false
        return try {
            dstFile.parentFile?.mkdirs()
            val dataSize = pcmBytes.size
            val byteRate = meta.sampleRate * meta.channels * (meta.bitsPerSample / 8)
            val blockAlign = meta.channels * (meta.bitsPerSample / 8)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(meta.channels.toShort())
            header.putInt(meta.sampleRate)
            header.putInt(byteRate)
            header.putShort(blockAlign.toShort())
            header.putShort(meta.bitsPerSample.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)

            ProjectRepository.writeFileAtomically(dstFile) { tmpFile ->
                tmpFile.outputStream().use { out ->
                    out.write(header.array())
                    out.write(pcmBytes)
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
