package com.suin.soundchat.modem

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * 모뎀 인코딩 및 파형 합성 과정에서 발생하는 오류.
 *
 * code는 웹앱 modem.js에서 사용하는 오류 코드와 동일하다.
 */
class ModemException(
    val code: String
) : IllegalArgumentException(code)

/**
 * MFSK 모뎀의 주파수 대역 및 심볼 설정.
 */
class ModemMode(
    val key: String,
    val label: String,
    val id: Int,
    val bandLow: Double,
    val bandHigh: Double,
    val tones: IntArray,
    val symbolMs: Int,
    val bitsPerSymbol: Int = 4,
    val guardRatio: Double = 0.0,
    val detectStartRatio: Double = 0.12,
    val detectEndRatio: Double = 0.12,
    val preamble: IntArray? = null,
    val repetition: Int = 1,
    val maxSyncMisses: Int = 2,
) {

    /**
     * 프리앰블, 헤더, 본문, CRC를 모두 포함한
     * 전체 프레임의 예상 재생 시간(초).
     *
     * 웹앱 modem.js의 profile.duration()과 동일하다.
     */
    fun symbolCount(bytes: Int): Int =
        if (repetition > 1) 34 + 3 * (((bytes + 2) * 8 + 2) / 3)
        else 24 + 2 * bytes

    fun durationSeconds(
        bytes: Int,
        rate: Int = 48000
    ): Double {
        val samplesPerSymbol = Math.round(
            rate * symbolMs / 1000.0
        )

        return symbolCount(bytes) *
            samplesPerSymbol.toDouble() / rate
    }

    /**
     * UI에 표시하는 주파수 대역 문자열.
     */
    val bandText: String
        get() = when (key) {
            "robust", "audible" -> "1.2 – 4.0 kHz"
            "high" -> "17.5 – 19.5 kHz"
            else -> "${bandLow / 1000.0} – ${bandHigh / 1000.0} kHz"
        }
}

/**
 * 웹앱 modem.js의 MODES에 대응하는 모드 정의.
 *
 * 검출 순서는 반드시 안정 모드, 가청 모드, 고주파 모드 순서로 유지한다.
 */
object ModemModes {

    val ROBUST = ModemMode(
        key = "robust", label = "안정 모드", id = 3,
        bandLow = 1200.0, bandHigh = 4000.0,
        tones = IntArray(8) { 1320 + 340 * it },
        symbolMs = 60, bitsPerSymbol = 3, guardRatio = 0.30,
        detectStartRatio = 0.33, detectEndRatio = 0.33,
        preamble = Modem.ROBUST_PREAMBLE, repetition = 3, maxSyncMisses = 3
    )

    val AUDIBLE: ModemMode = ModemMode(
        key = "audible",
        label = "가청 Chime",
        id = 1,
        bandLow = 1200.0,
        bandHigh = 4000.0,
        tones = IntArray(16) { index ->
            1250 + index * 180
        },
        symbolMs = 26,
        bitsPerSymbol = 4
    )

    val HIGH: ModemMode = ModemMode(
        key = "high",
        label = "고주파",
        id = 2,
        bandLow = 17500.0,
        bandHigh = 19500.0,
        tones = IntArray(16) { index ->
            17600 + index * 120
        },
        symbolMs = 32,
        bitsPerSymbol = 4
    )

    val ALL: List<ModemMode> = listOf(
        ROBUST,
        AUDIBLE,
        HIGH
    )

    fun byId(id: Int): ModemMode? {
        return ALL.firstOrNull { mode ->
            mode.id == id
        }
    }

    fun byKey(key: String): ModemMode? {
        return ALL.firstOrNull { mode ->
            mode.key == key
        }
    }
}

/**
 * 프레임 파싱 또는 음향 신호 디코딩 결과.
 *
 * start와 end는 원본 PCM 배열에서 검출된
 * 프레임의 시작 및 종료 샘플 위치를 나타낸다.
 *
 * end는 종료 위치를 포함하지 않는 인덱스다.
 */
data class ModemResult(
    val ok: Boolean,
    val mode: ModemMode?,
    val text: String = "",
    val bytes: ByteArray = ByteArray(0),
    val crcError: Boolean = false,
    val error: String? = null,
    val start: Int = -1,
    val end: Int = -1,
)

/**
 * Sound Chat MFSK 음향 모뎀.
 *
 * 웹앱 sound-chat.pages.dev의 modem.js를
 * 순수 Kotlin/JVM으로 포팅한 구현이다.
 *
 * Android API에 의존하지 않으며 JVM 단위 테스트에서
 * 인코딩, 파형 합성, 디코딩을 직접 실행할 수 있다.
 *
 * 프레임 구조:
 *
 * [모드 ID 1B]
 * [본문 길이 1B]
 * [UTF-8 본문 1~240B]
 * [CRC 상위 바이트 1B]
 * [CRC 하위 바이트 1B]
 *
 * 안정 모드는 헤더와 본문+CRC를 각각 3비트씩 묶어 세 번 전송한다.
 * 기존 모드의 각 바이트는 상위 니블, 하위 니블 순서로
 * 두 개의 MFSK 심볼로 변환한다.
 */
object Modem {

    /**
     * 웹앱과 동일한 16개 동기화 프리앰블 심볼.
     */
    val PREAMBLE: IntArray = intArrayOf(
        1, 14, 1, 14,
        1, 14, 1, 14,
        4, 11, 2, 13,
        7, 3, 12, 8
    )

    val ROBUST_PREAMBLE = intArrayOf(
        1, 6, 1, 6, 1, 6, 1, 6, 4, 3, 2, 5, 7, 0, 5, 2
    )

    private const val MAX_CODE_POINTS = 60
    private const val MAX_BODY_BYTES = 240

    private const val CRC_INITIAL = 0xFFFF
    private const val CRC_POLYNOMIAL = 0x1021
    private const val CRC_HIGH_BIT = 0x8000
    private const val CRC_MASK = 0xFFFF

    private const val PREAMBLE_SYMBOLS = 16
    private const val HEADER_SYMBOLS = 4
    private const val FRAME_OVERHEAD_BYTES = 4

    private const val SIGNAL_AMPLITUDE = 0.88
    private const val EDGE_RATIO = 0.09
    private const val MIN_SIGNAL_ENERGY = 1e-12
    private const val SYNC_POWER_THRESHOLD = 0.07

    /**
     * CRC-16/CCITT-FALSE.
     *
     * 초기값: 0xFFFF
     * 다항식: 0x1021
     * 입력 반사: 없음
     * 출력 반사: 없음
     * 최종 XOR: 없음
     *
     * 계산 범위는 offset부터 offset + length 직전까지다.
     *
     * 반환값은 0부터 65535까지의 정수다.
     */
    fun crc16(
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size - offset
    ): Int {
        require(
            offset >= 0 &&
                length >= 0 &&
                offset <= data.size &&
                length <= data.size - offset
        ) {
            "CRC 계산 범위가 올바르지 않아."
        }

        var crc = CRC_INITIAL

        val end = offset + length

        for (index in offset until end) {
            val byte = data[index].toInt() and 0xFF

            crc = crc xor (byte shl 8)

            repeat(8) {
                crc = (
                    (crc shl 1) xor
                        if ((crc and CRC_HIGH_BIT) != 0) {
                            CRC_POLYNOMIAL
                        } else {
                            0
                        }
                    ) and CRC_MASK
            }
        }

        return crc
    }

    /**
     * 문자열을 웹앱과 호환되는 바이너리 프레임으로 변환한다.
     *
     * 글자 수는 UTF-16 코드 유닛이 아닌
     * 유니코드 코드 포인트 기준으로 제한한다.
     *
     * 빈 문자열은 EMPTY,
     * 60개 코드 포인트 초과는 TOO_LONG 오류를 발생시킨다.
     */
    fun encodeFrame(
        text: String,
        mode: ModemMode = ModemModes.AUDIBLE
    ): ByteArray {
        if (text.isEmpty()) {
            throw ModemException("EMPTY")
        }

        val codePointCount = text.codePointCount(
            0,
            text.length
        )

        if (codePointCount > MAX_CODE_POINTS) {
            throw ModemException("TOO_LONG")
        }

        /*
         * JavaScript TextEncoder는 짝이 없는 UTF-16
         * 서로게이트를 U+FFFD로 치환한다.
         *
         * Kotlin/JVM의 기본 UTF-8 인코더는 이를
         * 물음표로 치환할 수 있으므로 먼저 정규화한다.
         *
         * 정상적인 유니코드 문자열은 변경하지 않는다.
         */
        val normalizedText = normalizeForUtf8(text)

        val body = normalizedText.toByteArray(
            Charsets.UTF_8
        )

        if (body.size > MAX_BODY_BYTES) {
            throw ModemException("TOO_LONG")
        }

        val frame = ByteArray(
            body.size + FRAME_OVERHEAD_BYTES
        )

        frame[0] = mode.id.toByte()
        frame[1] = body.size.toByte()

        body.copyInto(
            destination = frame,
            destinationOffset = 2,
            startIndex = 0,
            endIndex = body.size
        )

        val crc = crc16(
            data = frame,
            offset = 0,
            length = frame.size - 2
        )

        frame[frame.size - 2] = (
            (crc ushr 8) and 0xFF
        ).toByte()

        frame[frame.size - 1] = (
            crc and 0xFF
        ).toByte()

        return frame
    }

    /**
     * 바이너리 프레임을 검증하고 UTF-8 메시지로 복원한다.
     *
     * 검증 순서는 웹앱 modem.js와 동일하다.
     *
     * 1. 모드 ID 및 본문 길이 검증
     * 2. 실제 프레임 길이 검증
     * 3. CRC 검증
     * 4. 엄격한 UTF-8 디코딩
     * 5. 유니코드 코드 포인트 수 검증
     */
    fun parseFrame(
        frame: ByteArray
    ): ModemResult {
        if (frame.size < 2) {
            return fail("BAD_HEADER")
        }

        val modeId = frame[0].toInt() and 0xFF

        val mode = ModemModes.byId(modeId)

        val bodyLength = frame[1].toInt() and 0xFF

        if (
            mode == null ||
            bodyLength < 1 ||
            bodyLength > MAX_BODY_BYTES
        ) {
            return fail("BAD_HEADER")
        }

        if (
            frame.size !=
            bodyLength + FRAME_OVERHEAD_BYTES
        ) {
            return fail(
                error = "BAD_LENGTH",
                mode = mode
            )
        }

        val calculatedCrc = crc16(
            data = frame,
            offset = 0,
            length = frame.size - 2
        )

        val crcHigh = frame[
            frame.size - 2
        ].toInt() and 0xFF

        val crcLow = frame[
            frame.size - 1
        ].toInt() and 0xFF

        val receivedCrc = (
            crcHigh shl 8
        ) or crcLow

        if (calculatedCrc != receivedCrc) {
            return fail(
                error = "CRC_MISMATCH",
                mode = mode
            )
        }

        val body = frame.copyOfRange(
            fromIndex = 2,
            toIndex = 2 + bodyLength
        )

        val text = try {
            /*
             * 웹앱 TextDecoder의 fatal:true와 동일하게
             * 잘못된 UTF-8 바이트를 허용하지 않는다.
             *
             * UTF-8 BOM은 제거하지 않으므로
             * ignoreBOM:true 동작과도 동일하다.
             */
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(
                    CodingErrorAction.REPORT
                )
                .onUnmappableCharacter(
                    CodingErrorAction.REPORT
                )
                .decode(
                    ByteBuffer.wrap(body)
                )
                .toString()
        } catch (_: CharacterCodingException) {
            return fail(
                error = "INVALID_UTF8",
                mode = mode
            )
        }

        if (
            text.codePointCount(
                0,
                text.length
            ) > MAX_CODE_POINTS
        ) {
            return fail(
                error = "TOO_LONG",
                mode = mode
            )
        }

        return ModemResult(
            ok = true,
            mode = mode,
            text = text,
            bytes = body,
            crcError = false,
            error = null
        )
    }

    /** MSB부터 3비트씩 묶고 블록 마지막의 부족한 비트는 0으로 채운다. */
    fun bytesToSymbols(bytes: ByteArray): IntArray {
        val out = IntArray((bytes.size * 8 + 2) / 3)
        var acc = 0
        var bits = 0
        var i = 0
        for (byte in bytes) {
            acc = (acc shl 8) or (byte.toInt() and 255)
            bits += 8
            while (bits >= 3) {
                bits -= 3
                out[i++] = (acc ushr bits) and 7
            }
            acc = acc and ((1 shl bits) - 1)
        }
        if (bits > 0) out[i] = (acc shl (3 - bits)) and 7
        return out
    }

    fun symbolsToBytes(symbols: IntArray): ByteArray {
        val out = ByteArray(symbols.size * 3 / 8)
        var acc = 0
        var bits = 0
        var i = 0
        for (symbol in symbols) {
            acc = (acc shl 3) or symbol
            bits += 3
            if (bits >= 8) {
                bits -= 8
                out[i++] = (acc ushr bits).toByte()
                acc = acc and ((1 shl bits) - 1)
            }
        }
        return out
    }

    internal fun vote(
        a: Pair<Int, Double>, b: Pair<Int, Double>, c: Pair<Int, Double>
    ): Pair<Int, Double> {
        if (a.first >= 0 && (a.first == b.first || a.first == c.first)) return a
        if (b.first >= 0 && b.first == c.first) return b
        var best = -1 to 0.0
        for (v in listOf(a, b, c)) {
            if (v.first >= 0 && (best.first < 0 || v.second > best.second)) best = v
        }
        return best
    }

    private fun votedBlock(
        offset: Int, count: Int, read: (Int) -> Pair<Int, Double>
    ): ByteArray? {
        val width = (count * 8 + 2) / 3
        val symbols = IntArray(width)
        for (i in symbols.indices) {
            val j = offset + i
            val symbol = vote(read(j), read(j + width), read(j + 2 * width)).first
            if (symbol < 0) return null
            symbols[i] = symbol
        }
        return symbolsToBytes(symbols)
    }

    fun frameToSymbols(frame: ByteArray, mode: ModemMode = ModemModes.AUDIBLE): IntArray {
        if (mode.repetition > 1) {
            val h = bytesToSymbols(frame.copyOfRange(0, 2))
            val p = bytesToSymbols(frame.copyOfRange(2, frame.size))
            return ROBUST_PREAMBLE + h + h + h + p + p + p
        }
        val symbols = IntArray(
            PREAMBLE.size + frame.size * 2
        )

        PREAMBLE.copyInto(
            destination = symbols,
            destinationOffset = 0
        )

        var position = PREAMBLE.size

        for (byte in frame) {
            val value = byte.toInt() and 0xFF

            symbols[position] = (
                value ushr 4
            ) and 0x0F

            symbols[position + 1] = value and 0x0F

            position += 2
        }

        return symbols
    }

    /**
     * MFSK 심볼을 모노 Float32 PCM 파형으로 합성한다.
     *
     * 각 심볼은 독립적인 사인파로 생성한다.
     * 심볼의 처음과 끝에는 9% 코사인 엔벌로프를 적용한다.
     *
     * 웹앱 modem.js의 synthesize()와 동일한 수식이다.
     *
     * 계산은 Double로 수행하고 최종 PCM 값만 Float로 변환한다.
     */
    fun synthesize(
        symbols: IntArray,
        mode: ModemMode,
        rate: Int
    ): FloatArray {
        if (rate <= 2.0 * mode.bandHigh) {
            throw ModemException("SAMPLE_RATE")
        }

        val n = Math.round(
            rate * mode.symbolMs / 1000.0
        ).toInt()

        val pcm = FloatArray(
            n * symbols.size
        )

        val active = n - floor(mode.guardRatio * n).toInt()
        val edgeSamples = EDGE_RATIO * active

        for (i in symbols.indices) {
            val symbol = symbols[i]

            val frequency = mode.tones[symbol]

            val w = 2.0 * PI * frequency / rate

            val base = i * n

            for (j in 0 until active) {
                val edge = minOf(
                    1.0,
                    j / edgeSamples,
                    (active - 1 - j) / edgeSamples
                )

                val envelope = 0.5 -
                    0.5 * cos(PI * edge)

                pcm[base + j] = (
                    SIGNAL_AMPLITUDE *
                        sin(w * j) *
                        envelope
                    ).toFloat()
            }
        }

        return pcm
    }

    /**
     * 문자열을 전송 가능한 모노 Float32 PCM 파형으로 변환한다.
     *
     * 문자열 → UTF-8 프레임 → MFSK 심볼 → PCM
     */
    fun encodeTextToSamples(
        text: String,
        mode: ModemMode = ModemModes.AUDIBLE,
        rate: Int = 48000
    ): FloatArray {
        val frame = encodeFrame(
            text = text,
            mode = mode
        )

        val symbols = frameToSymbols(frame, mode)

        return synthesize(
            symbols = symbols,
            mode = mode,
            rate = rate
        )
    }

    /**
     * PCM 배열에서 Sound Chat 프레임을 검출하고 복원한다.
     *
     * 웹앱 modem.js의 decodeSamples()와 동일하게
     * 안정, 가청, 고주파 순으로 검사한다.
     *
     * 검출 과정:
     *
     * 1. 심볼 길이의 1/5 간격으로 프리앰블 탐색
     * 2. 심볼 길이의 1/20 간격으로 시작 위치 정밀 탐색
     * 3. 헤더에서 모드 ID와 본문 길이 복원
     * 4. 전체 프레임 수신 여부 확인
     * 5. 각 심볼의 주파수로부터 바이트 복원
     * 6. CRC 및 UTF-8 검증
     *
     * 첫 번째 정상 프레임을 발견하면 즉시 반환한다.
     * 정상 프레임이 없으면 마지막 검출 오류를 반환한다.
     */
    fun decodeSamples(
        samples: FloatArray,
        rate: Int = 48000
    ): ModemResult {
        var result = fail("NO_SYNC")

        for (mode in ModemModes.ALL) {
            /*
             * 나이퀴스트 조건을 만족하지 않는 모드는
             * 웹앱과 동일하게 건너뛴다.
             *
             * 44100 Hz는 세 모드 모두 검출 가능하다.
             */
            if (rate <= 2.0 * mode.bandHigh) {
                continue
            }

            val detector = ToneDetector(
                samples = samples,
                rate = rate,
                mode = mode
            )

            val robust = mode.repetition > 1
            val preamble = mode.preamble ?: PREAMBLE
            val n = detector.n

            /*
             * JavaScript Math.floor(n / 5)와 동일하다.
             */
            val hop = n / 5

            val limit = samples.size -
                PREAMBLE_SYMBOLS * n

            /*
             * 프리앰블 일치 개수와 정규화된 검출 파워를
             * 합산하여 동기화 후보의 점수를 계산한다.
             */
            fun score(position: Int): Double {
                var hits = 0
                var power = 0.0

                for (i in preamble.indices) {
                    val (symbol, normalizedPower) =
                        detector.tone(
                            position + i * n
                        )

                    if (
                        symbol == preamble[i] &&
                        normalizedPower >
                        SYNC_POWER_THRESHOLD
                    ) {
                        hits++
                        power += normalizedPower
                    }

                    /*
                     * 웹앱과 동일한 조기 탈출 조건.
                     *
                     * 불일치가 모드별 허용치를 초과하면
                     * 현재 위치는 동기화 후보에서 제외한다.
                     */
                    if (
                        i + 1 - hits >
                        mode.maxSyncMisses
                    ) {
                        return 0.0
                    }
                }

                return hits + power
            }

            var position = 0

            while (position <= limit) {
                var best = score(position)

                if (best == 0.0) {
                    position += hop
                    continue
                }

                var start = position

                /*
                 * 최초 후보 위치부터 한 심볼 범위 안에서
                 * 가장 높은 프리앰블 점수를 찾는다.
                 *
                 * JavaScript Math.round(n / 20)과 동일하다.
                 */
                val step = Math.round(
                    n / 20.0
                ).toInt().coerceAtLeast(1)

                val searchEnd = min(
                    limit,
                    position + n
                )

                var j = position + step

                while (j <= searchEnd) {
                    val candidateScore = score(j)

                    if (candidateScore > best) {
                        best = candidateScore
                        start = j
                    }

                    j += step
                }

                /*
                 * 프리앰블 이후의 데이터 심볼을 읽는다.
                 */
                fun read(index: Int): Pair<Int, Double> {
                    return detector.tone(
                        start +
                            (PREAMBLE_SYMBOLS + index) * n
                    )
                }

                /*
                 * 두 개의 4비트 심볼을 하나의 바이트로 복원한다.
                 *
                 * 심볼 검출 실패값 -1은 비트 연산 후에도
                 * 음수로 남으므로 누락된 바이트를 검출할 수 있다.
                 */
                fun byteAt(index: Int): Int {
                    return (
                        read(index * 2).first shl 4
                    ) or read(index * 2 + 1).first
                }

                /*
                 * 웹앱의 for 루프에서
                 * pos = start + 14 * n 실행 후
                 * 루프 증가식 pos += hop이 적용되는 동작을
                 * 그대로 재현한다.
                 */
                val nextPosition = start +
                    14 * n +
                    hop

                val headerWidth = if (robust) 18 else HEADER_SYMBOLS
                if (start + (PREAMBLE_SYMBOLS + headerWidth) * n > samples.size) {
                    return fail("INCOMPLETE", mode)
                }
                val header = if (robust) votedBlock(0, 2, ::read) else null
                val id = if (robust) header?.get(0)?.toInt() else byteAt(0)
                val length = if (robust) header?.get(1)?.toInt()?.and(255) ?: 0 else byteAt(1)
                if (id != mode.id || length !in 1..MAX_BODY_BYTES) {
                    result = fail("BAD_HEADER", mode)
                    position = nextPosition
                    continue
                }
                val end = start + mode.symbolCount(length) * n
                if (end - 0.1 * n > samples.size) return fail("INCOMPLETE", mode)

                val frame = ByteArray(length + FRAME_OVERHEAD_BYTES)
                frame[0] = mode.id.toByte()
                frame[1] = length.toByte()
                var missing = false
                if (robust) {
                    val payload = votedBlock(headerWidth, length + 2, ::read)
                    if (payload == null) missing = true else payload.copyInto(frame, 2)
                } else {
                    for (k in 2 until frame.size) {
                        val value = byteAt(k)
                        if (value < 0) missing = true
                        frame[k] = value.toByte()
                    }
                }

                result = if (missing) {
                    fail(
                        error = "CRC_MISMATCH",
                        mode = mode
                    )
                } else {
                    parseFrame(frame)
                }

                /*
                 * 웹앱의 result.start 및 result.end에 대응한다.
                 *
                 * 프레임 파싱 실패 시에도 검출 위치를 유지한다.
                 */
                result = result.copy(
                    start = start,
                    end = end
                )

                if (result.ok) {
                    return result
                }

                position = nextPosition
            }
        }

        return result
    }

    /**
     * Goertzel 알고리즘 기반 모드별 주파수 검출기.
     *
     * 안정 모드는 33~67%, 기존 모드는 중앙 76%만 사용하여
     * 심볼 전환 구간의 영향을 최소화한다.
     *
     * 모든 에너지와 Goertzel 상태 변수는
     * JavaScript Number와 동일한 Double 정밀도로 계산한다.
     */
    private class ToneDetector(
        private val samples: FloatArray,
        rate: Int,
        mode: ModemMode
    ) {

        val n: Int = Math.round(
            rate * mode.symbolMs / 1000.0
        ).toInt()

        private val left = floor(mode.detectStartRatio * n).toInt()
        private val right = n - floor(mode.detectEndRatio * n).toInt()

        /*
         * 각 주파수의 Goertzel 계수는
         * 검출기 생성 시 한 번만 계산한다.
         */
        private val coefficients: DoubleArray =
            DoubleArray(mode.tones.size) { index ->
                2.0 * cos(
                    2.0 * PI *
                        mode.tones[index] /
                        rate
                )
            }

        /**
         * start 위치에서 하나의 심볼을 검출한다.
         *
         * 반환값:
         * first  = 가장 강한 주파수의 심볼 인덱스
         * second = 입력 에너지로 정규화한 검출 파워
         *
         * 검출할 수 없으면 Pair(-1, 0.0)을 반환한다.
         */
        fun tone(
            start: Int
        ): Pair<Int, Double> {
            val a = start + left
            val b = start + right

            /*
             * JavaScript에서는 배열 범위 밖의 접근이
             * undefined 및 NaN으로 이어진다.
             *
             * Kotlin에서는 예외가 발생하므로 명세 §3.1에
             * 지정된 범위 검사를 명시적으로 수행한다.
             */
            if (
                a < 0 ||
                b > samples.size ||
                b <= a
            ) {
                return -1 to 0.0
            }

            var energy = 0.0

            for (i in a until b) {
                val x = samples[i].toDouble()

                energy += x * x
            }

            if (energy < MIN_SIGNAL_ENERGY) {
                return -1 to 0.0
            }

            var peak = 0.0
            var peakIndex = -1

            /*
             * 모드별 후보 주파수 각각에 대해
             * Goertzel 알고리즘을 수행한다.
             */
            for (k in coefficients.indices) {
                val coefficient = coefficients[k]

                var u = 0.0
                var v = 0.0

                for (i in a until b) {
                    val t = samples[i].toDouble() +
                        coefficient * u -
                        v

                    v = u
                    u = t
                }

                val power = u * u +
                    v * v -
                    coefficient * u * v

                /*
                 * 동률일 때는 먼저 발견한 인덱스를 유지한다.
                 *
                 * 웹앱과 동일하게 >=가 아닌 >를 사용한다.
                 */
                if (power > peak) {
                    peak = power
                    peakIndex = k
                }
            }

            val normalizedPower = 2.0 * peak /
                ((b - a) * energy)

            return peakIndex to normalizedPower
        }
    }

    /**
     * JavaScript TextEncoder와 동일한 UTF-8 인코딩을 위해
     * 짝이 없는 UTF-16 서로게이트를 U+FFFD로 치환한다.
     *
     * 정상적인 서로게이트 쌍과 BOM을 포함한
     * 나머지 유니코드 문자는 그대로 유지한다.
     */
    private fun normalizeForUtf8(
        text: String
    ): String {
        val output = StringBuilder(text.length)

        var index = 0

        while (index < text.length) {
            val current = text[index]

            when {
                Character.isHighSurrogate(current) -> {
                    if (
                        index + 1 < text.length &&
                        Character.isLowSurrogate(
                            text[index + 1]
                        )
                    ) {
                        output.append(current)
                        output.append(text[index + 1])

                        index += 2
                    } else {
                        output.append('\uFFFD')

                        index++
                    }
                }

                Character.isLowSurrogate(current) -> {
                    output.append('\uFFFD')

                    index++
                }

                else -> {
                    output.append(current)

                    index++
                }
            }
        }

        return output.toString()
    }

    /**
     * 웹앱 modem.js의 fail()에 대응하는 실패 결과 생성 함수.
     *
     * CRC_MISMATCH일 때만 crcError를 true로 설정한다.
     */
    private fun fail(
        error: String,
        mode: ModemMode? = null
    ): ModemResult {
        return ModemResult(
            ok = false,
            mode = mode,
            text = "",
            bytes = ByteArray(0),
            crcError = error == "CRC_MISMATCH",
            error = error,
            start = -1,
            end = -1
        )
    }
}
