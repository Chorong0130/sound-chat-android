package com.suin.soundchat.modem

import org.junit.Test
import org.junit.Assert.*
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos

/**
 * Sound Chat 모뎀 JVM 단위 테스트.
 *
 * Android API에 의존하지 않으며 JUnit 4만 사용한다.
 * 명세 §9의 모뎀 테스트 17개 항목을 검증한다.
 *
 * 웹앱 modem.js와 동일한 프레임 구조, CRC,
 * 16-MFSK 변조 및 복조, UTF-8 처리 규약을 검증한다.
 */
class ModemTest {

    companion object {
        private const val SAMPLE_RATE = 48000
        private const val FALLBACK_SAMPLE_RATE = 44100
        private const val DOUBLE_DELTA = 1e-9
    }

    /**
     * 1. CRC-16/CCITT-FALSE 표준 검증 벡터.
     *
     * 문자열 "123456789"의 CRC는 0x29B1이다.
     * 빈 배열의 CRC는 초기값 0xFFFF다.
     */
    @Test
    fun crc16KnownVector() {
        val data = "123456789".toByteArray(
            Charsets.UTF_8
        )

        assertEquals(
            0x29B1,
            Modem.crc16(data)
        )

        assertEquals(
            0xFFFF,
            Modem.crc16(ByteArray(0))
        )

        // offset 및 length 지정 계산도 검증한다.
        val padded = "XX123456789YY".toByteArray(
            Charsets.UTF_8
        )

        assertEquals(
            0x29B1,
            Modem.crc16(
                data = padded,
                offset = 2,
                length = 9
            )
        )

        assertEquals(
            0xFFFF,
            Modem.crc16(
                data = padded,
                offset = 2,
                length = 0
            )
        )
    }

    /**
     * 2. 바이너리 프레임 구조 검증.
     *
     * 가청 모드의 "Hi" 프레임은 총 6바이트다.
     *
     * [1, 2, H, i, CRC 상위, CRC 하위]
     */
    @Test
    fun encodeFrameLayout() {
        val frame = Modem.encodeFrame(
            text = "Hi",
            mode = ModemModes.AUDIBLE
        )

        assertEquals(6, frame.size)

        assertEquals(
            1,
            frame[0].toInt() and 0xFF
        )

        assertEquals(
            2,
            frame[1].toInt() and 0xFF
        )

        assertEquals(
            'H'.code,
            frame[2].toInt() and 0xFF
        )

        assertEquals(
            'i'.code,
            frame[3].toInt() and 0xFF
        )

        val expectedCrc = Modem.crc16(
            data = frame,
            offset = 0,
            length = 4
        )

        val actualCrcHigh =
            frame[4].toInt() and 0xFF

        val actualCrcLow =
            frame[5].toInt() and 0xFF

        assertEquals(
            (expectedCrc ushr 8) and 0xFF,
            actualCrcHigh
        )

        assertEquals(
            expectedCrc and 0xFF,
            actualCrcLow
        )

        assertEquals(
            expectedCrc,
            (actualCrcHigh shl 8) or actualCrcLow
        )

        val result = Modem.parseFrame(frame)

        assertTrue(result.ok)
        assertEquals("Hi", result.text)
        assertSame(ModemModes.AUDIBLE, result.mode)
        assertFalse(result.crcError)
        assertNull(result.error)

        assertArrayEquals(
            "Hi".toByteArray(Charsets.UTF_8),
            result.bytes
        )
    }

    /**
     * 3. 영문 메시지 가청 모드 라운드트립.
     */
    @Test
    fun englishRoundtripAudible() {
        assertRoundtrip(
            text = "Hello Sound Chat",
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )
    }

    /**
     * 4. 한글 메시지 가청 모드 라운드트립.
     *
     * UTF-8 다중 바이트 문자 처리도 함께 검증한다.
     */
    @Test
    fun koreanRoundtripAudible() {
        assertRoundtrip(
            text = "안녕하세요 사운드채팅 테스트",
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )
    }

    /**
     * 5. 한글, 영문, 이모지, 숫자 혼합 라운드트립.
     *
     * UTF-16 서로게이트 쌍을 포함하는
     * 4바이트 UTF-8 문자도 정상적으로 복원해야 한다.
     */
    @Test
    fun emojiMixedRoundtrip() {
        assertRoundtrip(
            text = "한글 English 🎧🔥 123",
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )
    }

    /**
     * 6. 고주파 모드 라운드트립.
     *
     * 17600~19400 Hz 대역의 신호를 복원한다.
     */
    @Test
    fun highModeRoundtrip() {
        assertRoundtrip(
            text = "하이hf 테스트 123",
            mode = ModemModes.HIGH,
            rate = SAMPLE_RATE
        )
    }

    /**
     * 7. 선행 무음이 존재하는 신호 검출.
     *
     * 원본 파형 앞에 0.5초의 무음을 추가해도
     * 프리앰블을 탐색하고 메시지를 복원해야 한다.
     */
    @Test
    fun leadingSilenceRoundtrip() {
        val text = "선행 무음 테스트"

        val mode = ModemModes.AUDIBLE

        val pcm = Modem.encodeTextToSamples(
            text = text,
            mode = mode,
            rate = SAMPLE_RATE
        )

        val silenceSamples = SAMPLE_RATE / 2

        assertEquals(
            24000,
            silenceSamples
        )

        val padded = FloatArray(
            silenceSamples + pcm.size
        )

        pcm.copyInto(
            destination = padded,
            destinationOffset = silenceSamples
        )

        val result = Modem.decodeSamples(
            samples = padded,
            rate = SAMPLE_RATE
        )

        assertSuccessfulResult(
            result = result,
            expectedText = text,
            expectedMode = mode
        )

        val samplesPerSymbol = Math.round(
            SAMPLE_RATE * mode.symbolMs / 1000.0
        ).toInt()

        assertTrue(
            "검출 시작 위치가 선행 무음 길이와 크게 다르다.",
            kotlin.math.abs(
                result.start - silenceSamples
            ) <= samplesPerSymbol
        )
    }

    /**
     * 8. 메시지 길이 경계값 검증.
     *
     * 빈 문자열: EMPTY
     * 61개 코드 포인트: TOO_LONG
     * 60개 ASCII 문자: 정상
     * 60개 4바이트 이모지: 정상, 본문 240바이트
     */
    @Test
    fun lengthBoundaries() {
        assertModemException("EMPTY") {
            Modem.encodeFrame(
                text = "",
                mode = ModemModes.AUDIBLE
            )
        }

        assertModemException("TOO_LONG") {
            Modem.encodeFrame(
                text = "A".repeat(61),
                mode = ModemModes.AUDIBLE
            )
        }

        assertModemException("TOO_LONG") {
            Modem.encodeFrame(
                text = "🎧".repeat(61),
                mode = ModemModes.AUDIBLE
            )
        }

        val asciiText = "A".repeat(60)

        assertEquals(
            60,
            asciiText.codePointCount(
                0,
                asciiText.length
            )
        )

        val asciiFrame = Modem.encodeFrame(
            text = asciiText,
            mode = ModemModes.AUDIBLE
        )

        assertEquals(
            64,
            asciiFrame.size
        )

        assertEquals(
            60,
            asciiFrame[1].toInt() and 0xFF
        )

        assertRoundtrip(
            text = asciiText,
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )

        val emojiText = "🎧".repeat(60)

        // 이모지 하나는 UTF-16 코드 유닛 두 개다.
        assertEquals(
            120,
            emojiText.length
        )

        assertEquals(
            60,
            emojiText.codePointCount(
                0,
                emojiText.length
            )
        )

        assertEquals(
            240,
            emojiText.toByteArray(
                Charsets.UTF_8
            ).size
        )

        val emojiFrame = Modem.encodeFrame(
            text = emojiText,
            mode = ModemModes.AUDIBLE
        )

        assertEquals(
            244,
            emojiFrame.size
        )

        assertEquals(
            240,
            emojiFrame[1].toInt() and 0xFF
        )

        val parsed = Modem.parseFrame(
            emojiFrame
        )

        assertSuccessfulResult(
            result = parsed,
            expectedText = emojiText,
            expectedMode = ModemModes.AUDIBLE
        )

        assertRoundtrip(
            text = emojiText,
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )
    }

    /**
     * 9. CRC 오류 검출.
     *
     * 바이너리 프레임의 CRC를 직접 손상시키는 경우와
     * PCM 파형의 마지막 본문 심볼을 다른 톤으로
     * 교체하는 경우를 각각 검증한다.
     */
    @Test
    fun crcErrorDetection() {
        val text = "CRC 테스트"

        val mode = ModemModes.AUDIBLE

        val validFrame = Modem.encodeFrame(
            text = text,
            mode = mode
        )

        val corruptedFrame = validFrame.copyOf()

        val lastIndex = corruptedFrame.lastIndex

        corruptedFrame[lastIndex] = (
            (corruptedFrame[lastIndex].toInt() and 0xFF)
                xor 0x01
            ).toByte()

        val parsed = Modem.parseFrame(
            corruptedFrame
        )

        assertFalse(parsed.ok)
        assertTrue(parsed.crcError)
        assertEquals("CRC_MISMATCH", parsed.error)
        assertSame(mode, parsed.mode)
        assertEquals("", parsed.text)
        assertEquals(0, parsed.bytes.size)

        /*
         * 정상 프레임의 파형을 생성한 뒤 마지막 본문
         * 심볼만 다른 주파수로 교체한다.
         *
         * 마지막 4개 심볼은 CRC에 해당하므로
         * symbols.size - 5가 마지막 본문 심볼이다.
         */
        val symbols = Modem.frameToSymbols(
            validFrame
        )

        val pcm = Modem.synthesize(
            symbols = symbols,
            mode = mode,
            rate = SAMPLE_RATE
        )

        val samplesPerSymbol = Math.round(
            SAMPLE_RATE * mode.symbolMs / 1000.0
        ).toInt()

        val targetSymbolIndex = symbols.size - 5

        val originalSymbol =
            symbols[targetSymbolIndex]

        val replacementSymbol =
            (originalSymbol + 1) and 0x0F

        assertNotEquals(
            originalSymbol,
            replacementSymbol
        )

        val replacementPcm = Modem.synthesize(
            symbols = intArrayOf(replacementSymbol),
            mode = mode,
            rate = SAMPLE_RATE
        )

        assertEquals(
            samplesPerSymbol,
            replacementPcm.size
        )

        replacementPcm.copyInto(
            destination = pcm,
            destinationOffset =
                targetSymbolIndex * samplesPerSymbol
        )

        val decoded = Modem.decodeSamples(
            samples = pcm,
            rate = SAMPLE_RATE
        )

        assertFalse(
            "손상된 파형이 정상 메시지로 복원되면 안 된다.",
            decoded.ok
        )

        assertNotNull(decoded.error)

        assertEquals(
            "CRC_MISMATCH",
            decoded.error
        )

        assertTrue(decoded.crcError)
    }

    /**
     * 10. 잘못된 UTF-8 바이트 검출.
     *
     * CRC가 정상이어도 본문이 올바른 UTF-8이 아니면
     * INVALID_UTF8 오류를 반환해야 한다.
     */
    @Test
    fun invalidUtf8() {
        val invalidBody = byteArrayOf(
            0xFF.toByte(),
            0xFE.toByte()
        )

        val frame = createRawFrame(
            modeId = ModemModes.AUDIBLE.id,
            body = invalidBody
        )

        val result = Modem.parseFrame(frame)

        assertFalse(result.ok)

        assertEquals(
            "INVALID_UTF8",
            result.error
        )

        assertFalse(result.crcError)

        assertSame(
            ModemModes.AUDIBLE,
            result.mode
        )

        assertEquals("", result.text)
        assertEquals(0, result.bytes.size)

        /*
         * 웹앱 TextDecoder의 ignoreBOM:true 규약에 따라
         * UTF-8 BOM이 제거되지 않는지도 검증한다.
         */
        val bomText = "\uFEFFSound Chat"

        val bomFrame = Modem.encodeFrame(
            text = bomText,
            mode = ModemModes.AUDIBLE
        )

        val bomResult = Modem.parseFrame(
            bomFrame
        )

        assertSuccessfulResult(
            result = bomResult,
            expectedText = bomText,
            expectedMode = ModemModes.AUDIBLE
        )

        assertEquals(
            '\uFEFF',
            bomResult.text.first()
        )
    }

    /**
     * 11. 잘못된 헤더 및 프레임 길이 검출.
     */
    @Test
    fun badHeaderAndLength() {
        val validFrame = Modem.encodeFrame(
            text = "Hi",
            mode = ModemModes.AUDIBLE
        )

        // 정의되지 않은 모드 ID.
        val invalidModeFrame = validFrame.copyOf()

        invalidModeFrame[0] = 9.toByte()

        val invalidModeResult = Modem.parseFrame(
            invalidModeFrame
        )

        assertFalse(invalidModeResult.ok)

        assertEquals(
            "BAD_HEADER",
            invalidModeResult.error
        )

        assertNull(invalidModeResult.mode)
        assertFalse(invalidModeResult.crcError)

        // 본문 길이 0은 허용하지 않는다.
        val emptyBodyFrame = validFrame.copyOf()

        emptyBodyFrame[1] = 0.toByte()

        val emptyBodyResult = Modem.parseFrame(
            emptyBodyFrame
        )

        assertFalse(emptyBodyResult.ok)

        assertEquals(
            "BAD_HEADER",
            emptyBodyResult.error
        )

        assertNull(emptyBodyResult.mode)

        // 본문 길이 241바이트는 허용하지 않는다.
        val oversizedBodyFrame = validFrame.copyOf()

        oversizedBodyFrame[1] = 241.toByte()

        val oversizedBodyResult = Modem.parseFrame(
            oversizedBodyFrame
        )

        assertFalse(oversizedBodyResult.ok)

        assertEquals(
            "BAD_HEADER",
            oversizedBodyResult.error
        )

        assertNull(oversizedBodyResult.mode)

        // 헤더의 본문 길이와 실제 프레임 길이가 다르다.
        val invalidLengthFrame = validFrame.copyOf()

        invalidLengthFrame[1] = 3.toByte()

        val invalidLengthResult = Modem.parseFrame(
            invalidLengthFrame
        )

        assertFalse(invalidLengthResult.ok)

        assertEquals(
            "BAD_LENGTH",
            invalidLengthResult.error
        )

        assertSame(
            ModemModes.AUDIBLE,
            invalidLengthResult.mode
        )

        assertFalse(invalidLengthResult.crcError)

        // 프레임의 마지막 바이트가 누락된 경우.
        val truncatedFrame = validFrame.copyOf(
            validFrame.size - 1
        )

        val truncatedResult = Modem.parseFrame(
            truncatedFrame
        )

        assertFalse(truncatedResult.ok)

        assertEquals(
            "BAD_LENGTH",
            truncatedResult.error
        )

        assertSame(
            ModemModes.AUDIBLE,
            truncatedResult.mode
        )

        // 헤더조차 완성되지 않은 경우.
        val emptyResult = Modem.parseFrame(
            ByteArray(0)
        )

        assertFalse(emptyResult.ok)
        assertEquals("BAD_HEADER", emptyResult.error)
        assertNull(emptyResult.mode)

        val shortResult = Modem.parseFrame(
            byteArrayOf(1)
        )

        assertFalse(shortResult.ok)
        assertEquals("BAD_HEADER", shortResult.error)
        assertNull(shortResult.mode)

        /*
         * CRC 및 UTF-8 형식이 정상이어도 디코딩된
         * 메시지가 60개 코드 포인트를 초과하면 거부한다.
         */
        val tooLongFrame = createRawFrame(
            modeId = ModemModes.AUDIBLE.id,
            body = "A".repeat(61).toByteArray(
                Charsets.UTF_8
            )
        )

        val tooLongResult = Modem.parseFrame(
            tooLongFrame
        )

        assertFalse(tooLongResult.ok)
        assertEquals("TOO_LONG", tooLongResult.error)
        assertFalse(tooLongResult.crcError)
        assertSame(ModemModes.AUDIBLE, tooLongResult.mode)
    }

    /**
     * 12. 가우시안 잡음에 대한 복원 성능 검증.
     *
     * 가청 모드:
     * 앞뒤 0.3초 무음 패딩,
     * Random(42), 잡음 표준편차 0.05,
     * 전체 신호 진폭 0.5배.
     *
     * 고주파 모드:
     * Random(42), 잡음 표준편차 0.03.
     */
    @Test
    fun noiseRobustness() {
        val audibleText = "Sound Chat 노이즈 테스트"

        val audiblePcm = Modem.encodeTextToSamples(
            text = audibleText,
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )

        val audibleNoisyPcm = addGaussianNoise(
            pcm = audiblePcm,
            rate = SAMPLE_RATE,
            paddingSeconds = 0.3,
            standardDeviation = 0.05,
            gain = 0.5,
            seed = 42L
        )

        val audibleResult = Modem.decodeSamples(
            samples = audibleNoisyPcm,
            rate = SAMPLE_RATE
        )

        assertSuccessfulResult(
            result = audibleResult,
            expectedText = audibleText,
            expectedMode = ModemModes.AUDIBLE
        )

        val highText = "hifi 12345"

        val highPcm = Modem.encodeTextToSamples(
            text = highText,
            mode = ModemModes.HIGH,
            rate = SAMPLE_RATE
        )

        val highNoisyPcm = addGaussianNoise(
            pcm = highPcm,
            rate = SAMPLE_RATE,
            paddingSeconds = 0.3,
            standardDeviation = 0.03,
            gain = 1.0,
            seed = 42L
        )

        val highResult = Modem.decodeSamples(
            samples = highNoisyPcm,
            rate = SAMPLE_RATE
        )

        assertSuccessfulResult(
            result = highResult,
            expectedText = highText,
            expectedMode = ModemModes.HIGH
        )
    }

    /**
     * 13. 순수 가우시안 잡음의 오검출 방지.
     *
     * Random(7)로 생성한 2초 분량의 잡음에서는
     * 정상 프리앰블이 검출되지 않아야 한다.
     */
    @Test
    fun pureNoiseNoSync() {
        val random = Random(7L)

        val samples = FloatArray(
            SAMPLE_RATE * 2
        ) {
            (
                random.nextGaussian() * 0.05
                ).toFloat()
        }

        assertEquals(
            96000,
            samples.size
        )

        val result = Modem.decodeSamples(
            samples = samples,
            rate = SAMPLE_RATE
        )

        assertFalse(result.ok)

        assertEquals(
            "NO_SYNC",
            result.error
        )

        assertNull(result.mode)
        assertFalse(result.crcError)
        assertEquals("", result.text)
        assertEquals(0, result.bytes.size)
        assertEquals(-1, result.start)
        assertEquals(-1, result.end)
    }

    /**
     * 14. 불완전한 프레임 검출.
     *
     * 전체 PCM 중 앞부분 60%만 제공하면
     * 프리앰블과 헤더는 검출되지만 본문 및 CRC가
     * 완성되지 않았으므로 INCOMPLETE를 반환해야 한다.
     */
    @Test
    fun truncatedIncomplete() {
        val text = "Sound Chat incomplete frame test"

        val pcm = Modem.encodeTextToSamples(
            text = text,
            mode = ModemModes.AUDIBLE,
            rate = SAMPLE_RATE
        )

        val truncatedSize = (
            pcm.size * 0.60
            ).toInt()

        val truncated = pcm.copyOf(
            truncatedSize
        )

        assertTrue(
            truncated.size < pcm.size
        )

        val result = Modem.decodeSamples(
            samples = truncated,
            rate = SAMPLE_RATE
        )

        assertFalse(result.ok)

        assertEquals(
            "INCOMPLETE",
            result.error
        )

        assertSame(
            ModemModes.AUDIBLE,
            result.mode
        )

        assertFalse(result.crcError)
        assertEquals("", result.text)
        assertEquals(0, result.bytes.size)
    }

    /**
     * 15. 모드별 주파수, 심볼 길이, 대역 문자열,
     * 예상 전송 시간 및 PCM 합성 규격 검증.
     */
    @Test
    fun modeSpecsAndDuration() {
        val audible = ModemModes.AUDIBLE
        val high = ModemModes.HIGH

        assertEquals("audible", audible.key)
        assertEquals("가청 Chime", audible.label)
        assertEquals(1, audible.id)

        assertEquals(
            1200.0,
            audible.bandLow,
            DOUBLE_DELTA
        )

        assertEquals(
            4000.0,
            audible.bandHigh,
            DOUBLE_DELTA
        )

        assertArrayEquals(
            IntArray(16) { index ->
                1250 + index * 180
            },
            audible.tones
        )

        assertEquals(26, audible.symbolMs)
        assertEquals(4, audible.bitsPerSymbol)

        assertEquals(
            "1.2 – 4.0 kHz",
            audible.bandText
        )

        assertEquals("high", high.key)
        assertEquals("고주파", high.label)
        assertEquals(2, high.id)

        assertEquals(
            17500.0,
            high.bandLow,
            DOUBLE_DELTA
        )

        assertEquals(
            19500.0,
            high.bandHigh,
            DOUBLE_DELTA
        )

        assertArrayEquals(
            IntArray(16) { index ->
                17600 + index * 120
            },
            high.tones
        )

        assertEquals(32, high.symbolMs)
        assertEquals(4, high.bitsPerSymbol)

        assertEquals(
            "17.5 – 19.5 kHz",
            high.bandText
        )

        // 검출 모드 순서 및 조회 함수 검증.
        assertEquals(
            3,
            ModemModes.ALL.size
        )

        assertSame(
            ModemModes.ROBUST,
            ModemModes.ALL[0]
        )

        assertSame(
            audible,
            ModemModes.ALL[1]
        )

        assertSame(
            audible,
            ModemModes.byId(1)
        )

        assertSame(
            high,
            ModemModes.byId(2)
        )

        assertSame(high, ModemModes.ALL[2])
        assertNull(ModemModes.byId(0))
        assertNull(ModemModes.byId(9))

        assertSame(
            audible,
            ModemModes.byKey("audible")
        )

        assertSame(
            high,
            ModemModes.byKey("high")
        )

        assertNull(
            ModemModes.byKey("unknown")
        )

        /*
         * 본문 5바이트:
         * 전체 심볼 수 = 24 + 2 * 5 = 34
         *
         * 가청: 1248 샘플/심볼
         * 고주파: 1536 샘플/심볼
         */
        assertEquals(
            34 * 1248 / 48000.0,
            audible.durationSeconds(
                bytes = 5,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        assertEquals(
            34 * 1536 / 48000.0,
            high.durationSeconds(
                bytes = 5,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        // 영문 60자 전송 시간.
        assertEquals(
            3.744,
            audible.durationSeconds(
                bytes = 60,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        assertEquals(
            4.608,
            high.durationSeconds(
                bytes = 60,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        // 한글 60자에 해당하는 UTF-8 180바이트.
        assertEquals(
            9.984,
            audible.durationSeconds(
                bytes = 180,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        assertEquals(
            12.288,
            high.durationSeconds(
                bytes = 180,
                rate = SAMPLE_RATE
            ),
            DOUBLE_DELTA
        )

        val symbols = intArrayOf(
            0, 1, 2, 3,
            4, 5, 6, 7,
            8, 9, 10, 11,
            12, 13, 14, 15
        )

        for (mode in listOf(audible, high)) {
            val n = Math.round(
                SAMPLE_RATE * mode.symbolMs / 1000.0
            ).toInt()

            val pcm = Modem.synthesize(
                symbols = symbols,
                mode = mode,
                rate = SAMPLE_RATE
            )

            assertEquals(
                symbols.size * n,
                pcm.size
            )

            /*
             * 모든 심볼의 시작과 끝은 코사인
             * 엔벌로프에 의해 0이어야 한다.
             */
            for (index in symbols.indices) {
                val base = index * n

                assertEquals(
                    0f,
                    pcm[base],
                    1e-7f
                )

                assertEquals(
                    0f,
                    pcm[base + n - 1],
                    1e-7f
                )
            }

            /*
             * 전체 PCM 샘플이 웹앱 합성 공식과
             * 동일한지 직접 계산하여 비교한다.
             */
            for (i in symbols.indices) {
                val frequency =
                    mode.tones[symbols[i]]

                val w = 2.0 * PI *
                    frequency / SAMPLE_RATE

                for (j in 0 until n) {
                    val edge = minOf(
                        1.0,
                        j / (0.09 * n),
                        (n - 1 - j) / (0.09 * n)
                    )

                    val envelope = 0.5 -
                        0.5 * cos(PI * edge)

                    val expected = (
                        0.88 *
                            sin(w * j) *
                            envelope
                        ).toFloat()

                    assertEquals(
                        expected,
                        pcm[i * n + j],
                        1e-7f
                    )
                }
            }
        }
    }

    /**
     * 16. 샘플레이트 제한 및 44100 Hz 호환성.
     *
     * 고주파 대역 상한은 19500 Hz이므로
     * 39000 Hz 이하에서는 합성할 수 없다.
     *
     * 44100 Hz는 나이퀴스트 조건을 만족하므로
     * 웹앱 modem.js와 동일하게 두 모드를 모두 지원한다.
     */
    @Test
    fun sampleRateRules() {
        assertModemException("SAMPLE_RATE") {
            Modem.synthesize(
                symbols = intArrayOf(0, 1, 2, 3),
                mode = ModemModes.HIGH,
                rate = 32000
            )
        }

        // 나이퀴스트 경계값과 정확히 같은 경우도 거부한다.
        assertModemException("SAMPLE_RATE") {
            Modem.synthesize(
                symbols = intArrayOf(0, 1),
                mode = ModemModes.HIGH,
                rate = 39000
            )
        }

        assertModemException("SAMPLE_RATE") {
            Modem.synthesize(
                symbols = intArrayOf(0, 1),
                mode = ModemModes.AUDIBLE,
                rate = 8000
            )
        }

        assertRoundtrip(
            text = "hi",
            mode = ModemModes.AUDIBLE,
            rate = FALLBACK_SAMPLE_RATE
        )

        assertRoundtrip(
            text = "high 44100 Hz 🎧",
            mode = ModemModes.HIGH,
            rate = FALLBACK_SAMPLE_RATE
        )

        /*
         * 고주파를 지원하지 않는 샘플레이트에서는
         * 고주파 모드 검출을 건너뛰되 가청 모드는
         * 정상적으로 처리해야 한다.
         */
        assertRoundtrip(
            text = "가청 32000 Hz",
            mode = ModemModes.AUDIBLE,
            rate = 32000
        )

        // 두 모드 모두 지원하지 않는 샘플레이트.
        val unsupportedResult = Modem.decodeSamples(
            samples = FloatArray(8000),
            rate = 8000
        )

        assertFalse(unsupportedResult.ok)

        assertEquals(
            "NO_SYNC",
            unsupportedResult.error
        )

        assertNull(unsupportedResult.mode)
    }

    /**
     * 17. 프리앰블 및 니블 심볼 변환 규격 검증.
     *
     * 프리앰블 16개 이후 모든 프레임 바이트를
     * 상위 니블, 하위 니블 순서로 배치해야 한다.
     */
    @Test
    fun frameToSymbols() {
        val expectedPreamble = intArrayOf(
            1, 14, 1, 14,
            1, 14, 1, 14,
            4, 11, 2, 13,
            7, 3, 12, 8
        )

        assertArrayEquals(
            expectedPreamble,
            Modem.PREAMBLE
        )

        val frame = Modem.encodeFrame(
            text = "A",
            mode = ModemModes.AUDIBLE
        )

        assertEquals(
            5,
            frame.size
        )

        val symbols = Modem.frameToSymbols(
            frame
        )

        assertEquals(
            16 + 2 * frame.size,
            symbols.size
        )

        assertEquals(
            26,
            symbols.size
        )

        assertArrayEquals(
            expectedPreamble,
            symbols.copyOfRange(0, 16)
        )

        val firstByte =
            frame[0].toInt() and 0xFF

        assertEquals(
            (firstByte ushr 4) and 0x0F,
            symbols[16]
        )

        assertEquals(
            firstByte and 0x0F,
            symbols[17]
        )

        // 헤더, 본문 및 CRC 전체의 니블 순서를 검증한다.
        for (index in frame.indices) {
            val value =
                frame[index].toInt() and 0xFF

            val symbolIndex =
                16 + index * 2

            assertEquals(
                (value ushr 4) and 0x0F,
                symbols[symbolIndex]
            )

            assertEquals(
                value and 0x0F,
                symbols[symbolIndex + 1]
            )
        }

        /*
         * 부호 있는 Kotlin Byte를 처리할 때
         * 0x80 이상 값도 올바르게 변환해야 한다.
         */
        val unsignedTestFrame = byteArrayOf(
            0x00.toByte(),
            0x0F.toByte(),
            0x10.toByte(),
            0x7F.toByte(),
            0x80.toByte(),
            0xAB.toByte(),
            0xFF.toByte()
        )

        val unsignedSymbols = Modem.frameToSymbols(
            unsignedTestFrame
        )

        assertArrayEquals(
            intArrayOf(
                0, 0,
                0, 15,
                1, 0,
                7, 15,
                8, 0,
                10, 11,
                15, 15
            ),
            unsignedSymbols.copyOfRange(
                16,
                unsignedSymbols.size
            )
        )

        for (symbol in unsignedSymbols) {
            assertTrue(
                "모든 심볼은 0~15 범위여야 한다.",
                symbol in 0..15
            )
        }
    }

    /**
     * 메시지를 PCM으로 합성하고 다시 디코딩하는
     * 공통 라운드트립 검증 함수.
     */
    private fun assertRoundtrip(
        text: String,
        mode: ModemMode,
        rate: Int
    ): ModemResult {
        val pcm = Modem.encodeTextToSamples(
            text = text,
            mode = mode,
            rate = rate
        )

        assertTrue(
            "합성된 PCM 배열이 비어 있다.",
            pcm.isNotEmpty()
        )

        val bodyBytes = text.toByteArray(
            Charsets.UTF_8
        ).size

        val expectedSymbolCount =
            24 + 2 * bodyBytes

        val samplesPerSymbol = Math.round(
            rate * mode.symbolMs / 1000.0
        ).toInt()

        assertEquals(
            expectedSymbolCount * samplesPerSymbol,
            pcm.size
        )

        assertEquals(
            pcm.size.toDouble() / rate,
            mode.durationSeconds(
                bytes = bodyBytes,
                rate = rate
            ),
            DOUBLE_DELTA
        )

        val result = Modem.decodeSamples(
            samples = pcm,
            rate = rate
        )

        assertSuccessfulResult(
            result = result,
            expectedText = text,
            expectedMode = mode
        )

        assertTrue(
            "검출 시작 위치가 유효하지 않다.",
            result.start >= 0
        )

        assertTrue(
            "검출 종료 위치가 유효하지 않다.",
            result.end > result.start
        )

        assertEquals(
            expectedSymbolCount * samplesPerSymbol,
            result.end - result.start
        )

        return result
    }

    /**
     * 정상적인 모뎀 결과의 공통 검증 함수.
     *
     * 성공 여부, 원본 문자열, UTF-8 바이트,
     * 모드 및 CRC 상태를 모두 비교한다.
     */
    private fun assertSuccessfulResult(
        result: ModemResult,
        expectedText: String,
        expectedMode: ModemMode
    ) {
        assertTrue(
            "디코딩 실패: " +
                "mode=${expectedMode.key}, " +
                "error=${result.error}, " +
                "start=${result.start}, " +
                "end=${result.end}",
            result.ok
        )

        assertEquals(
            "복원된 메시지가 원본과 다르다.",
            expectedText,
            result.text
        )

        assertNotNull(
            "성공한 결과에는 모드가 존재해야 한다.",
            result.mode
        )

        assertEquals(
            expectedMode.key,
            result.mode?.key
        )

        assertSame(
            expectedMode,
            result.mode
        )

        assertFalse(
            "정상 프레임에 CRC 오류가 표시되었다.",
            result.crcError
        )

        assertNull(
            "정상 프레임에 오류 코드가 존재한다.",
            result.error
        )

        assertArrayEquals(
            expectedText.toByteArray(
                Charsets.UTF_8
            ),
            result.bytes
        )
    }

    /**
     * 지정한 오류 코드의 ModemException이 발생하는지
     * 검증하는 JUnit 4용 공통 함수.
     */
    private fun assertModemException(
        expectedCode: String,
        block: () -> Unit
    ) {
        try {
            block()

            fail(
                "ModemException($expectedCode)이 " +
                    "발생해야 한다."
            )
        } catch (exception: ModemException) {
            assertEquals(
                expectedCode,
                exception.code
            )

            assertEquals(
                expectedCode,
                exception.message
            )
        }
    }

    /**
     * UTF-8 유효성 검증을 거치지 않고
     * 임의의 본문 바이트로 프레임을 구성한다.
     *
     * 잘못된 UTF-8 및 길이 제한 테스트를 위해 사용한다.
     * CRC는 정상적으로 계산하여 마지막에 기록한다.
     */
    private fun createRawFrame(
        modeId: Int,
        body: ByteArray
    ): ByteArray {
        require(
            body.size in 1..240
        )

        val frame = ByteArray(
            body.size + 4
        )

        frame[0] = modeId.toByte()
        frame[1] = body.size.toByte()

        body.copyInto(
            destination = frame,
            destinationOffset = 2
        )

        val crc = Modem.crc16(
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
     * PCM 앞뒤에 무음을 추가하고 모든 샘플에
     * 재현 가능한 가우시안 잡음을 더한다.
     *
     * 최종 신호:
     * (원본 샘플 + 가우시안 잡음) * gain
     *
     * 고정된 Random 시드를 사용하여
     * 테스트 실행마다 동일한 잡음이 생성되게 한다.
     */
    private fun addGaussianNoise(
        pcm: FloatArray,
        rate: Int,
        paddingSeconds: Double,
        standardDeviation: Double,
        gain: Double,
        seed: Long
    ): FloatArray {
        val paddingSamples = Math.round(
            rate * paddingSeconds
        ).toInt()

        val padded = FloatArray(
            pcm.size + paddingSamples * 2
        )

        pcm.copyInto(
            destination = padded,
            destinationOffset = paddingSamples
        )

        val random = Random(seed)

        for (index in padded.indices) {
            val noise =
                random.nextGaussian() *
                    standardDeviation

            padded[index] = (
                (padded[index].toDouble() + noise) *
                    gain
                ).toFloat()
        }

        return padded
    }

    private val robust = ModemModes.ROBUST

    @Test
    fun robustProfileAndLayout() {
        assertSame(robust, ModemModes.byId(3))
        assertSame(robust, ModemModes.byKey("robust"))
        assertEquals("1.2 – 4.0 kHz", robust.bandText)
        assertArrayEquals(IntArray(8) { 1320 + 340 * it }, robust.tones)
        assertEquals(60, robust.symbolMs)
        assertEquals(3, robust.bitsPerSymbol)
        assertEquals(3, robust.maxSyncMisses)
        assertModemException("SAMPLE_RATE") { Modem.synthesize(intArrayOf(1), robust, 8000) }
        val header = intArrayOf(0,0,6,0,0,4)
        val body = intArrayOf(2,0,3,7,7,0,3,0)
        val sync = intArrayOf(1,6,1,6,1,6,1,6,4,3,2,5,7,0,5,2)
        assertArrayEquals(sync + header + header + header + body + body + body,
            Modem.frameToSymbols(Modem.encodeFrame("A", robust), robust))
        for (size in 1..242) {
            val bytes = ByteArray(size) { (it * 79 + size).toByte() }
            assertArrayEquals(bytes, Modem.symbolsToBytes(Modem.bytesToSymbols(bytes)))
        }
    }

    @Test
    fun robustRoundtripAndDuration() {
        assertEquals(5.46, robust.durationSeconds(5), 1e-9)
        assertEquals(118.32, robust.durationSeconds(240), 1e-9)
        for (rate in listOf(48000, 44100)) {
            for (text in listOf("hello", "안녕하세요", "한글 🎧 abc", "🌊".repeat(60))) {
                val len = text.toByteArray().size
                val count = 34 + 3 * kotlin.math.ceil(8.0 * (len + 2) / 3).toInt()
                val pcm = Modem.encodeTextToSamples(text, robust, rate)
                assertEquals(count * (rate * 60 / 1000), pcm.size)
                assertEquals(pcm.size.toDouble() / rate, robust.durationSeconds(len, rate), 1e-9)
                val result = Modem.decodeSamples(pcm, rate)
                assertSame(robust, result.mode)
                assertEquals(text, result.text)
                assertTrue(result.ok)
            }
        }
    }

    @Test
    fun robustGuardAndFade() {
        for (rate in listOf(44100, 48000)) {
            val n = rate * 60 / 1000
            val active = n - (0.30 * n).toInt()
            val pcm = Modem.synthesize(IntArray(8) { it }, robust, rate)
            for (i in 0..7) {
                val w = 2 * PI * robust.tones[i] / rate
                for (j in 0 until active) {
                    val edge = minOf(1.0, j / (0.09 * active), (active - 1 - j) / (0.09 * active))
                    val expected = 0.88 * sin(w * j) * (0.5 - 0.5 * cos(PI * edge))
                    assertEquals(expected.toFloat(), pcm[i * n + j], 1e-7f)
                }
                assertEquals(0f, pcm[i*n], 0f)
                for (j in active - 1 until n) assertEquals(0f, pcm[i*n+j], 0f)
            }
        }
    }

    @Test
    fun robustEchoAndNoise() {
        val text = "반사음 test 🌊"
        for (rate in listOf(44100, 48000)) {
            val pcm = Modem.encodeTextToSamples(text, robust, rate)
            val pad = rate * 3 / 10
            val echo = FloatArray(pcm.size + 2 * pad)
            pcm.copyInto(echo, pad)
            for ((ms,gain) in listOf(12 to 0.40f, 20 to 0.30f, 33 to 0.20f, 55 to 0.12f)) {
                val offset = pad + Math.round(rate * ms / 1000.0).toInt()
                for (i in pcm.indices) echo[offset+i] += pcm[i] * gain
            }
            assertEquals(text, Modem.decodeSamples(echo, rate).text)
            val rng = Random(42)
            val noisy = FloatArray(pcm.size) { (pcm[it] * 0.5 + rng.nextGaussian() * 0.05).toFloat() }
            assertEquals(text, Modem.decodeSamples(noisy, rate).text)
        }
    }

    @Test
    fun robustVoting() {
        val none = -1 to 0.0
        val a = 1 to 0.2
        val b = 2 to 0.9
        assertEquals(a, Modem.vote(a, b, 1 to 0.3))
        assertEquals(b, Modem.vote(a, b, 3 to 0.9))
        assertEquals(b, Modem.vote(none, b, none))
        assertEquals(none, Modem.vote(none, none, none))
    }

    @Test
    fun robustRepairAndChecksum() {
        val text = "hello"
        val symbols = Modem.frameToSymbols(Modem.encodeFrame(text, robust), robust)
        val p = 19
        fun damaged(vararg indices: Int): ModemResult {
            val copy = symbols.copyOf()
            for (i in indices) copy[i] = (copy[i] + 1) % 8
            return Modem.decodeSamples(Modem.synthesize(copy, robust, 48000))
        }
        assertEquals(text, damaged(34).text)
        assertEquals(text, damaged(34, 35+p).text)
        assertEquals(text, damaged(34, 35).text)
        assertEquals(text, damaged(22).text)
        assertEquals(text, damaged(1, 8, 15).text)
        val bad = damaged(34, 34+p)
        assertFalse(bad.ok)
        assertTrue(bad.crcError)
        assertEquals("CRC_MISMATCH", bad.error)
        val pcm = Modem.synthesize(symbols, robust, 48000)
        for (length in listOf(20, 50)) {
            assertEquals("INCOMPLETE", Modem.decodeSamples(pcm.copyOf(length*2880)).error)
        }
        for (i in 0..2) {
            val start = (34 + i*p) * 2880
            pcm.fill(0f, start, start + 2880)
            val result = Modem.decodeSamples(pcm)
            if (i < 2) assertEquals(text, result.text) else assertTrue(result.crcError)
        }
    }
}
