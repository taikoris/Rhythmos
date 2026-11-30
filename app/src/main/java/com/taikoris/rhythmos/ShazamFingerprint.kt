package com.taikoris.rhythmos

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val RECOGNITION_SAMPLE_RATE = 16_000
internal const val RECOGNITION_WAV_HEADER_SIZE = 44

internal data class ShazamSignature(val durationMs: Int, val uri: String)

// Peak selection and encoding adapted from shazamio-core (MIT). See licenses/ShazamIO-MIT.txt.
internal suspend fun shazamFingerprint(wav: ByteArray): ShazamSignature? {
    require(wav.size > RECOGNITION_WAV_HEADER_SIZE && (wav.size - RECOGNITION_WAV_HEADER_SIZE) % 2 == 0)
    val pcm = ByteBuffer.wrap(wav, RECOGNITION_WAV_HEADER_SIZE, wav.size - RECOGNITION_WAV_HEADER_SIZE)
        .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val sampleCount = pcm.remaining()
    val spectrogram = ShazamSpectrogram()
    val hop = ShortArray(HOP_SIZE)
    val scope = currentCoroutineContext()
    while (pcm.remaining() >= hop.size) {
        scope.ensureActive()
        pcm.get(hop)
        spectrogram.add(hop)
    }
    return spectrogram.encode(sampleCount)
}

private const val FRAME_SIZE = 2048
private const val HOP_SIZE = 128
private const val BIN_COUNT = FRAME_SIZE / 2 + 1
private const val HISTORY_SIZE = 128
private const val PEAK_LAG = 45
private const val REFERENCE_LAG = 48
private const val MIN_PEAK_POWER = 1f / 64f

private val window = FloatArray(FRAME_SIZE) {
    val weight = sin(PI * (it + 1) / (FRAME_SIZE + 1))
    (weight * weight).toFloat()
}
private val bitReversed = IntArray(FRAME_SIZE) {
    Integer.reverse(it) ushr Integer.numberOfLeadingZeros(FRAME_SIZE - 1)
}
private val fftCos = FloatArray(FRAME_SIZE / 2) { cos(2 * PI * it / FRAME_SIZE).toFloat() }
private val fftSin = FloatArray(FRAME_SIZE / 2) { -sin(2 * PI * it / FRAME_SIZE).toFloat() }
private val spreadLags = intArrayOf(1, 3, 6)
private val frequencyOffsets = intArrayOf(2, 3, 6, 9)
private val timeOffsets = intArrayOf(4, 7, 14, 21, 28, 35, 42)

private data class Peak(val frame: Int, val magnitude: Int, val bin: Int)

private class ShazamSpectrogram {
    private val samples = ShortArray(FRAME_SIZE)
    private val real = FloatArray(FRAME_SIZE)
    private val imaginary = FloatArray(FRAME_SIZE)
    private val rawPower = Array(HISTORY_SIZE) { FloatArray(BIN_COUNT) }
    private val spreadPower = Array(HISTORY_SIZE) { FloatArray(BIN_COUNT) }
    private val peaks = List(4) { mutableListOf<Peak>() }
    private var frame = -1

    private fun slot(lag: Int) = (frame - lag).mod(HISTORY_SIZE)

    fun add(hop: ShortArray) {
        samples.copyInto(samples, endIndex = FRAME_SIZE, startIndex = HOP_SIZE)
        hop.copyInto(samples, FRAME_SIZE - HOP_SIZE)
        frame++
        val power = rawPower[slot(0)]
        val spread = spreadPower[slot(0)]
        transform(power)
        power.copyInto(spread)
        for (bin in 0 until power.size - 2) {
            spread[bin] = maxOf(power[bin], power[bin + 1], power[bin + 2])
        }
        for (lag in spreadLags) {
            val earlier = spreadPower[slot(lag)]
            for (bin in spread.indices) earlier[bin] = maxOf(earlier[bin], spread[bin])
        }
        if (frame >= PEAK_LAG) pickPeaks()
    }

    private fun pickPeaks() {
        val candidate = rawPower[slot(PEAK_LAG)]
        val reference = spreadPower[slot(REFERENCE_LAG)]
        for (bin in 10..1014) {
            val power = candidate[bin]
            val center = bin - 1
            if (power < MIN_PEAK_POWER || power < reference[center]) continue
            if (frequencyOffsets.any { power <= reference[center - it] || power <= reference[center + it] }) continue
            if (timeOffsets.any {
                    power <= spreadPower[slot(REFERENCE_LAG - it)][center] ||
                        power <= spreadPower[slot(REFERENCE_LAG + it)][center]
                }) continue

            val magnitude = logMagnitude(power)
            val left = logMagnitude(candidate[bin - 1])
            val right = logMagnitude(candidate[bin + 1])
            val curvature = 2f * magnitude - left - right
            val offset = if (curvature == 0f) 0 else ((right - left) * 32f / curvature).toInt()
            val refinedBin = (bin * 64 + offset) and 0xffff
            val band = when (refinedBin * 125 / 1024) {
                in 250..519 -> 0
                in 520..1449 -> 1
                in 1450..3499 -> 2
                in 3500..5500 -> 3
                else -> continue
            }
            peaks[band] += Peak(frame - PEAK_LAG, magnitude.toInt(), refinedBin)
        }
    }

    private fun logMagnitude(power: Float) = maxOf(ln(power), MIN_PEAK_POWER) * 1477.3f + 6144f

    private fun transform(power: FloatArray) {
        for (index in samples.indices) {
            val destination = bitReversed[index]
            real[destination] = samples[index] * window[index]
            imaginary[destination] = 0f
        }
        var length = 2
        while (length <= FRAME_SIZE) {
            val half = length / 2
            val stride = FRAME_SIZE / length
            for (start in 0 until FRAME_SIZE step length) {
                for (offset in 0 until half) {
                    val index = start + offset
                    val other = index + half
                    val angle = offset * stride
                    val cosine = fftCos[angle]
                    val sine = fftSin[angle]
                    val deltaReal = real[other] * cosine - imaginary[other] * sine
                    val deltaImaginary = real[other] * sine + imaginary[other] * cosine
                    real[other] = real[index] - deltaReal
                    imaginary[other] = imaginary[index] - deltaImaginary
                    real[index] += deltaReal
                    imaginary[index] += deltaImaginary
                }
            }
            length *= 2
        }
        for (bin in power.indices) {
            power[bin] = maxOf(1e-10f, (real[bin] * real[bin] + imaginary[bin] * imaginary[bin]) / 131072f)
        }
    }

    fun encode(sampleCount: Int): ShazamSignature? {
        if (peaks.all(List<Peak>::isEmpty)) return null
        val payload = ByteArrayOutputStream()
        for ((band, bandPeaks) in peaks.withIndex()) {
            if (bandPeaks.isEmpty()) continue
            val encoded = ByteArrayOutputStream()
            var previousFrame = 0
            for (peak in bandPeaks) {
                val delta = peak.frame - previousFrame
                if (delta >= 255) {
                    encoded.write(255)
                    encoded.writeIntLe(peak.frame)
                }
                encoded.write(if (delta >= 255) 0 else delta)
                encoded.write(peak.magnitude)
                encoded.write(peak.magnitude ushr 8)
                encoded.write(peak.bin)
                encoded.write(peak.bin ushr 8)
                previousFrame = peak.frame
            }
            payload.writeIntLe(0x60030040 + band)
            payload.writeIntLe(encoded.size())
            encoded.writeTo(payload)
            repeat((4 - encoded.size() % 4) % 4) { payload.write(0) }
        }
        val payloadBytes = payload.toByteArray()
        val bodyLength = payloadBytes.size + 8
        val signature = ByteBuffer.allocate(48 + bodyLength).order(ByteOrder.LITTLE_ENDIAN)
        val header = intArrayOf(
            0xcafe2580.toInt(), 0, bodyLength, 0x94119c00.toInt(),
            0, 0, 0, 3 shl 27, 0, 0, sampleCount + RECOGNITION_SAMPLE_RATE * 24 / 100,
            0x007c0000, 0x40000000, bodyLength,
        )
        for (word in header) signature.putInt(word)
        signature.put(payloadBytes)
        val bytes = signature.array()
        val crc = CRC32().apply { update(bytes, 8, bytes.size - 8) }
        signature.putInt(4, crc.value.toInt())
        return ShazamSignature(sampleCount * 1000 / RECOGNITION_SAMPLE_RATE,
            "data:audio/vnd.shazam.sig;base64,${Base64.getEncoder().encodeToString(bytes)}")
    }
}

private fun ByteArrayOutputStream.writeIntLe(value: Int) {
    for (shift in 0..24 step 8) write(value ushr shift)
}
