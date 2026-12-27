package com.jujidaw.ui.fm1

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleSmall
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PRESET_BYTES = 65_536
private const val MAX_EMPTY_DRAIN_RETRIES = 200

private data class ScrewImportProgress(
    val fileName: String,
    val slot: Int,
    val decodedSec: Int,
    val totalSec: Int?,
)

/**
 * Returns a lambda that opens a Soot-styled dialog for SCREW-1 allowing users to:
 * - Load full songs (up to 8 min, WAV/MP3/M4A/OGG/FLAC) into `USER 1` (slot 0) or `USER 2` (slot 1)
 * - Import a `.fm1s` binary preset snapshot
 * - Export the current SCREW-1 state as a `.fm1s` preset snapshot
 */
@Composable
fun rememberScrewWavLoader(slot: Int = 0): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showMenu by remember { mutableStateOf(false) }
    var targetSlot by remember { mutableIntStateOf(slot.coerceIn(0, 1)) }
    var importProgress by remember { mutableStateOf<ScrewImportProgress?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }

    val wavLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            val chosenSlot = targetSlot
            importJob?.cancel()
            importJob =
                scope.launch {
                    val displayName = resolveDisplayName(context, uri)
                    importProgress = ScrewImportProgress(displayName, chosenSlot, decodedSec = 0, totalSec = null)
                    var cancelled = false
                    val ok =
                        withContext(Dispatchers.IO) {
                            val rawTmp = File(context.cacheDir, "screw_raw_$chosenSlot.bin")
                            val wavTmp = File(context.cacheDir, "screw_user_$chosenSlot.wav")
                            try {
                                runCatching {
                                    context.contentResolver.openInputStream(uri)?.use { input ->
                                        rawTmp.outputStream().use { output -> input.copyTo(output) }
                                    } ?: return@withContext false

                                    if (!isActive) {
                                        cancelled = true
                                        return@withContext false
                                    }

                                    val wavPath =
                                        if (isRiffWav(rawTmp)) {
                                            rawTmp.absolutePath
                                        } else {
                                            val decoded =
                                                decodeAudioToMonoWav(
                                                    context = context,
                                                    uri = uri,
                                                    outWav = wavTmp,
                                                    isCancelled = { !isActive },
                                                    onProgress = { decSec, totSec ->
                                                        scope.launch(Dispatchers.Main) {
                                                            if (importProgress != null) {
                                                                importProgress =
                                                                    ScrewImportProgress(
                                                                        fileName = displayName,
                                                                        slot = chosenSlot,
                                                                        decodedSec = decSec,
                                                                        totalSec = totSec,
                                                                    )
                                                            }
                                                        }
                                                    },
                                                )
                                            if (!isActive) {
                                                cancelled = true
                                                return@withContext false
                                            }
                                            if (!decoded) {
                                                return@withContext false
                                            }
                                            wavTmp.absolutePath
                                        }

                                    Fm1NativeBridge.loadUserWav(
                                        moduleId = "screw",
                                        slot = chosenSlot,
                                        filePath = wavPath,
                                        displayName = displayName,
                                    )
                                }.getOrElse { err ->
                                    if (err is CancellationException) {
                                        cancelled = true
                                    }
                                    false
                                }
                            } finally {
                                rawTmp.delete()
                                wavTmp.delete()
                            }
                        }
                    importProgress = null
                    importJob = null
                    val msg =
                        when {
                            cancelled -> "Cancelled loading $displayName."
                            ok -> "Loaded $displayName into User Slot ${chosenSlot + 1}."
                            else -> "Could not load $displayName. Make sure it is a valid WAV, MP3, M4A, OGG, or FLAC audio file."
                        }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
        }

    val importPresetLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val ok =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes =
                                context.contentResolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_PRESET_BYTES) }
                                    ?: return@withContext false
                            Fm1NativeBridge.loadBinaryState("screw", bytes)
                        }.getOrDefault(false)
                    }
                Toast.makeText(
                    context,
                    if (ok) {
                        "Imported SCREW-1 preset (.fm1s)."
                    } else {
                        "Could not import preset. Select a valid .fm1s file exported from SCREW-1."
                    },
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

    val exportPresetLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val ok =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = Fm1NativeBridge.saveBinaryState("screw") ?: return@withContext false
                            context.contentResolver.openOutputStream(uri)?.use { output ->
                                output.write(bytes)
                            } ?: return@withContext false
                            true
                        }.getOrDefault(false)
                    }
                Toast.makeText(
                    context,
                    if (ok) {
                        "Exported SCREW-1 preset (.fm1s)."
                    } else {
                        "Could not export preset. Check storage permissions and try again."
                    },
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

    importProgress?.let { prog ->
        val colors = SootTheme.colors
        val total = prog.totalSec?.takeIf { it > 0 }
        AlertDialog(
            onDismissRequest = {},
            containerColor = colors.soot1,
            title = {
                Text(
                    text = "Importing into User Slot ${prog.slot + 1}",
                    style = TitleSmall,
                    color = colors.amber,
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = prog.fileName,
                        style = BodyMedium,
                        color = colors.textPrimary,
                    )
                    if (total != null) {
                        val frac = (prog.decodedSec.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.amber,
                            trackColor = colors.soot3,
                        )
                        Text(
                            text = "Decoding audio: ${prog.decodedSec} of $total seconds",
                            style = LabelSmall,
                            color = colors.textSecondary,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.amber,
                            trackColor = colors.soot3,
                        )
                        Text(
                            text = "Decoding audio: ${prog.decodedSec} seconds...",
                            style = LabelSmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        importJob?.cancel()
                        importProgress = null
                    },
                ) {
                    Text("Cancel import", style = LabelSmall, color = colors.textSecondary)
                }
            },
        )
    }

    if (showMenu) {
        val colors = SootTheme.colors
        AlertDialog(
            onDismissRequest = { showMenu = false },
            containerColor = colors.soot1,
            title = {
                Text(
                    text = "SCREW-1 Songs and Presets",
                    style = TitleSmall,
                    color = colors.amber,
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = "Load a full song or loop (up to 8 minutes in WAV, MP3, M4A, OGG, or FLAC) into User Slot 1 or 2. Tracks longer than 10 seconds automatically open in Song Mode.",
                        style = BodyMedium,
                        color = colors.textSecondary,
                    )
                    TextButton(
                        onClick = {
                            targetSlot = 0
                            showMenu = false
                            wavLauncher.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Load song into User Slot 1", style = LabelSmall, color = colors.textPrimary)
                    }
                    TextButton(
                        onClick = {
                            targetSlot = 1
                            showMenu = false
                            wavLauncher.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Load song into User Slot 2", style = LabelSmall, color = colors.textPrimary)
                    }
                    TextButton(
                        onClick = {
                            showMenu = false
                            importPresetLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Import preset file (.fm1s)", style = LabelSmall, color = colors.amber)
                    }
                    TextButton(
                        onClick = {
                            showMenu = false
                            exportPresetLauncher.launch("screw1_preset.fm1s")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Export preset file (.fm1s)", style = LabelSmall, color = colors.amber)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMenu = false }) {
                    Text("Close", style = LabelSmall, color = colors.textSecondary)
                }
            },
        )
    }

    return { showMenu = true }
}

private fun isRiffWav(file: File): Boolean {
    if (file.length() < 12L) return false
    val hdr = ByteArray(12)
    file.inputStream().use { input ->
        if (input.read(hdr) != 12) return false
    }
    return hdr[0] == 'R'.code.toByte() &&
        hdr[1] == 'I'.code.toByte() &&
        hdr[2] == 'F'.code.toByte() &&
        hdr[3] == 'F'.code.toByte() &&
        hdr[8] == 'W'.code.toByte() &&
        hdr[9] == 'A'.code.toByte() &&
        hdr[10] == 'V'.code.toByte() &&
        hdr[11] == 'E'.code.toByte()
}

/** Decode any Android-supported audio file (MP3/M4A/AAC/OGG/FLAC) into a 16-bit mono WAV (capped at 8 min). */
private fun decodeAudioToMonoWav(
    context: Context,
    uri: Uri,
    outWav: File,
    isCancelled: () -> Boolean = { false },
    onProgress: (decodedSec: Int, totalSec: Int?) -> Unit = { _, _ -> },
): Boolean {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    return try {
        extractor.setDataSource(context, uri, null)
        var trackIndex = -1
        var format: MediaFormat? = null
        var mime = ""
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val m = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (m.startsWith("audio/")) {
                trackIndex = i
                format = f
                mime = m
                break
            }
        }
        if (trackIndex < 0 || format == null) return false

        extractor.selectTrack(trackIndex)
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var pcmEncoding =
            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
        var maxMonoSamples = sampleRate.toLong() * 480L // 8 full minutes cap
        val totalDurationSec: Int? =
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1_000_000L).toInt().coerceIn(1, 480)
            } else {
                null
            }
        var lastReportedSamples = -1L

        codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var writtenSamples = 0L
        var emptyDrainRetries = 0

        FileOutputStream(outWav).use { out ->
            writeMono16WavHeader(out, sampleRate, 0)
            while (!outputDone && writtenSamples < maxMonoSamples) {
                if (isCancelled()) {
                    outWav.delete()
                    return false
                }
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (inputDone) {
                        emptyDrainRetries++
                        if (emptyDrainRetries >= MAX_EMPTY_DRAIN_RETRIES) {
                            break
                        }
                    }
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                        maxMonoSamples = sampleRate.toLong() * 480L
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                } else if (outIdx >= 0) {
                    emptyDrainRetries = 0
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val byteCount = outBuf.remaining()
                        val temp =
                            when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_16BIT -> {
                                    val sBuf = outBuf.asShortBuffer()
                                    val frames = sBuf.remaining() / channels
                                    val buf = ByteArray(frames * 2)
                                    var tPos = 0
                                    for (f in 0 until frames) {
                                        if (writtenSamples >= maxMonoSamples) break
                                        var acc = 0L
                                        for (c in 0 until channels) acc += sBuf.get().toLong()
                                        val mono = (acc / channels).coerceIn(-32768L, 32767L).toInt()
                                        buf[tPos++] = (mono and 0xFF).toByte()
                                        buf[tPos++] = ((mono ushr 8) and 0xFF).toByte()
                                        writtenSamples++
                                    }
                                    if (tPos == buf.size) buf else buf.copyOf(tPos)
                                }
                                AudioFormat.ENCODING_PCM_FLOAT -> {
                                    val fBuf = outBuf.asFloatBuffer()
                                    val frames = fBuf.remaining() / channels
                                    val buf = ByteArray(frames * 2)
                                    var tPos = 0
                                    for (f in 0 until frames) {
                                        if (writtenSamples >= maxMonoSamples) break
                                        var acc = 0.0
                                        for (c in 0 until channels) acc += fBuf.get().toDouble()
                                        val norm = (acc / channels).let { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
                                        val mono = (norm * 32767.0).toInt().coerceIn(-32768, 32767)
                                        buf[tPos++] = (mono and 0xFF).toByte()
                                        buf[tPos++] = ((mono ushr 8) and 0xFF).toByte()
                                        writtenSamples++
                                    }
                                    if (tPos == buf.size) buf else buf.copyOf(tPos)
                                }
                                AudioFormat.ENCODING_PCM_8BIT -> {
                                    val frames = byteCount / channels
                                    val buf = ByteArray(frames * 2)
                                    var tPos = 0
                                    for (f in 0 until frames) {
                                        if (writtenSamples >= maxMonoSamples) break
                                        var acc = 0
                                        for (c in 0 until channels) {
                                            acc += ((outBuf.get().toInt() and 0xFF) - 128) shl 8
                                        }
                                        val mono = (acc / channels).coerceIn(-32768, 32767)
                                        buf[tPos++] = (mono and 0xFF).toByte()
                                        buf[tPos++] = ((mono ushr 8) and 0xFF).toByte()
                                        writtenSamples++
                                    }
                                    if (tPos == buf.size) buf else buf.copyOf(tPos)
                                }
                                else -> {
                                    codec.releaseOutputBuffer(outIdx, false)
                                    outWav.delete()
                                    return false
                                }
                            }
                        if (temp.isNotEmpty()) {
                            out.write(temp)
                        }
                        if (writtenSamples - lastReportedSamples >= sampleRate / 2) {
                            lastReportedSamples = writtenSamples
                            onProgress((writtenSamples / sampleRate).toInt(), totalDurationSec)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        }

        if (writtenSamples <= 0L) {
            outWav.delete()
            return false
        }
        val dataBytes = (writtenSamples * 2L).coerceAtMost(Int.MAX_VALUE.toLong() - 36L).toInt()
        patchMono16WavHeader(outWav, sampleRate, dataBytes)
        true
    } catch (_: Throwable) {
        false
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}

private fun writeMono16WavHeader(
    out: FileOutputStream,
    sampleRate: Int,
    dataSize: Int,
) {
    out.write("RIFF".toByteArray())
    out.write(intLe(36 + dataSize))
    out.write("WAVEfmt ".toByteArray())
    out.write(intLe(16))
    out.write(shortLe(1))
    out.write(shortLe(1))
    out.write(intLe(sampleRate))
    out.write(intLe(sampleRate * 2))
    out.write(shortLe(2))
    out.write(shortLe(16))
    out.write("data".toByteArray())
    out.write(intLe(dataSize))
}

private fun patchMono16WavHeader(
    outFile: File,
    sampleRate: Int,
    dataSize: Int,
) {
    RandomAccessFile(outFile, "rw").use { raf ->
        raf.seek(4L)
        raf.write(intLe(36 + dataSize))
        raf.seek(24L)
        raf.write(intLe(sampleRate))
        raf.write(intLe(sampleRate * 2))
        raf.seek(40L)
        raf.write(intLe(dataSize))
    }
}

private fun intLe(v: Int): ByteArray =
    byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte(),
    )

private fun shortLe(v: Int): ByteArray =
    byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
    )

private fun readBoundedBytes(
    input: InputStream,
    maxBytes: Int,
): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    var total = 0
    while (true) {
        val read = input.read(buf)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        out.write(buf, 0, read)
    }
    return out.toByteArray()
}

private fun resolveDisplayName(
    context: Context,
    uri: Uri,
): String {
    val queried =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    val raw = queried ?: uri.lastPathSegment ?: "USER WAV"
    return raw.substringAfterLast('/').substringBeforeLast('.').take(18).ifBlank { "USER WAV" }
}
