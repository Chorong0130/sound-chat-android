package com.suin.soundchat.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

object AudioAnalyzer {

    data class Spectrum(
        val peakHz: Int,
        val level: Float
    )

    fun analyze(
        samples: FloatArray,
        offset: Int,
        size: Int,
        sampleRate: Int,
        fftSize: Int = 4096
    ): Spectrum {
        require(sampleRate > 0)
        require(fftSize >= 4 && (fftSize and (fftSize - 1)) == 0)
        require(offset >= 0 && offset <= samples.size)
        require(size >= 0 && size <= samples.size - offset)

        if (size == 0) {
            return Spectrum(0, 0f)
        }

        val n = fftSize
        val count = minOf(size, n)
        val sourceStart = offset + size - count
        val padding = n - count

        val re = DoubleArray(n)
        val im = DoubleArray(n)

        var maxAmplitude = 0.0

        // 최근 샘플을 사용하고 부족한 앞부분은 0으로 패딩한다.
        for (i in 0 until count) {
            val sample = samples[sourceStart + i].toDouble()
            val index = padding + i

            maxAmplitude = maxOf(maxAmplitude, abs(sample))

            val window = 0.5 - 0.5 *
                cos(2.0 * PI * index / (n - 1))

            re[index] = sample * window
        }

        if (maxAmplitude < 1e-7) {
            return Spectrum(0, 0f)
        }

        fft(re, im)

        var peakBin = 0
        var peakMagnitude = 0.0

        // DC 성분과 나이퀴스트 주파수는 제외한다.
        for (k in 1 until n / 2) {
            val magnitude = 2.0 *
                sqrt(re[k] * re[k] + im[k] * im[k]) / n

            if (magnitude > peakMagnitude) {
                peakMagnitude = magnitude
                peakBin = k
            }
        }

        if (peakBin == 0) {
            return Spectrum(0, 0f)
        }

        val peakDb = 20.0 *
            log10(peakMagnitude.coerceAtLeast(1e-9))

        val level = ((peakDb + 95.0) / 75.0)
            .coerceIn(0.0, 1.0)
            .toFloat()

        val peakHz = Math.round(
            peakBin * sampleRate.toDouble() / n
        ).toInt()

        return Spectrum(
            peakHz = peakHz,
            level = level
        )
    }

    private fun fft(
        re: DoubleArray,
        im: DoubleArray
    ) {
        val n = re.size
        var j = 0

        // 비트 반전 순서로 배열을 재배치한다.
        for (i in 1 until n) {
            var bit = n shr 1

            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }

            j = j xor bit

            if (i < j) {
                val tempRe = re[i]
                re[i] = re[j]
                re[j] = tempRe

                val tempIm = im[i]
                im[i] = im[j]
                im[j] = tempIm
            }
        }

        // Radix-2 반복형 FFT.
        var length = 2

        while (length <= n) {
            val angle = -2.0 * PI / length
            val stepRe = cos(angle)
            val stepIm = sin(angle)
            val half = length / 2

            var start = 0

            while (start < n) {
                var wRe = 1.0
                var wIm = 0.0

                for (k in 0 until half) {
                    val even = start + k
                    val odd = even + half

                    val uRe = re[even]
                    val uIm = im[even]

                    val vRe = re[odd] * wRe -
                        im[odd] * wIm

                    val vIm = re[odd] * wIm +
                        im[odd] * wRe

                    re[even] = uRe + vRe
                    im[even] = uIm + vIm

                    re[odd] = uRe - vRe
                    im[odd] = uIm - vIm

                    val nextRe = wRe * stepRe -
                        wIm * stepIm

                    val nextIm = wRe * stepIm +
                        wIm * stepRe

                    wRe = nextRe
                    wIm = nextIm
                }

                start += length
            }

            if (length == n) {
                break
            }

            length = length shl 1
        }
    }
}
