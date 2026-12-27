package com.suin.soundchat.audio

import org.junit.Test
import org.junit.Assert.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioAnalyzerTest {

    companion object {
        private const val FFT_SIZE = 4096
        private const val SAMPLE_RATE = 48000
        private const val FREQUENCY_TOLERANCE = 12
    }

    @Test
    fun audibleTone1250Hz() {
        val samples = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE
        )

        assertFrequency(1250, result.peakHz)
        assertTrue(result.level > 0.5f)
        assertTrue(result.level <= 1f)
    }

    @Test
    fun highTone17600Hz() {
        val samples = sineWave(
            frequency = 17600,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE
        )

        assertFrequency(17600, result.peakHz)
        assertTrue(result.level in 0f..1f)
    }

    @Test
    fun tone3000HzAt44100() {
        val sampleRate = 44100

        val samples = sineWave(
            frequency = 3000,
            sampleRate = sampleRate,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = sampleRate
        )

        assertFrequency(3000, result.peakHz)
        assertTrue(result.level in 0f..1f)
    }

    @Test
    fun silenceReturnsZero() {
        val samples = FloatArray(FFT_SIZE)

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE
        )

        assertEquals(0, result.peakHz)
        assertEquals(0f, result.level, 0f)
    }

    @Test
    fun shortSamplesWithZeroPadding() {
        val samples = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = 1000,
            amplitude = 0.88
        )

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE,
            fftSize = FFT_SIZE
        )

        assertFrequency(1250, result.peakHz)
        assertTrue(result.level in 0f..1f)
    }

    @Test
    fun emptySamplesReturnZero() {
        val result = AudioAnalyzer.analyze(
            samples = FloatArray(0),
            offset = 0,
            size = 0,
            sampleRate = SAMPLE_RATE
        )

        assertEquals(0, result.peakHz)
        assertEquals(0f, result.level, 0f)
    }

    @Test
    fun nearSilenceReturnsZero() {
        val samples = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 1e-8
        )

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE
        )

        assertEquals(0, result.peakHz)
        assertEquals(0f, result.level, 0f)
    }

    @Test
    fun usesMostRecentSamples() {
        val first = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val last = sineWave(
            frequency = 3000,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val samples = first + last

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = 0,
            size = samples.size,
            sampleRate = SAMPLE_RATE
        )

        assertFrequency(3000, result.peakHz)
    }

    @Test
    fun respectsOffsetAndSize() {
        val first = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val target = sineWave(
            frequency = 2500,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val last = sineWave(
            frequency = 3000,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val samples = first + target + last

        val result = AudioAnalyzer.analyze(
            samples = samples,
            offset = FFT_SIZE,
            size = FFT_SIZE,
            sampleRate = SAMPLE_RATE
        )

        assertFrequency(2500, result.peakHz)
    }

    @Test
    fun signalLevelIncreasesWithAmplitude() {
        val quiet = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.0001
        )

        val loud = sineWave(
            frequency = 1250,
            sampleRate = SAMPLE_RATE,
            size = FFT_SIZE,
            amplitude = 0.88
        )

        val quietResult = AudioAnalyzer.analyze(
            samples = quiet,
            offset = 0,
            size = quiet.size,
            sampleRate = SAMPLE_RATE
        )

        val loudResult = AudioAnalyzer.analyze(
            samples = loud,
            offset = 0,
            size = loud.size,
            sampleRate = SAMPLE_RATE
        )

        assertTrue(loudResult.level > quietResult.level)
        assertTrue(quietResult.level in 0f..1f)
        assertTrue(loudResult.level in 0f..1f)
    }

    private fun sineWave(
        frequency: Int,
        sampleRate: Int,
        size: Int,
        amplitude: Double
    ): FloatArray {
        val w = 2.0 * PI * frequency / sampleRate

        return FloatArray(size) { index ->
            (amplitude * sin(w * index)).toFloat()
        }
    }

    private fun assertFrequency(
        expected: Int,
        actual: Int
    ) {
        assertTrue(
            "예상 주파수: ${expected}Hz, 검출 주파수: ${actual}Hz",
            abs(expected - actual) <= FREQUENCY_TOLERANCE
        )
    }
}
