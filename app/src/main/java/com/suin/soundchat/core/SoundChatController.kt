package com.suin.soundchat.core

import android.content.Context
import com.suin.soundchat.audio.TonePlayer
import com.suin.soundchat.audio.ToneReceiver
import com.suin.soundchat.modem.Modem
import com.suin.soundchat.modem.ModemException
import com.suin.soundchat.modem.ModemMode
import com.suin.soundchat.modem.ModemModes
import com.suin.soundchat.modem.ModemResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class ChatTab {
    SEND,
    RECEIVE
}

data class ChatBubble(
    val id: Long,
    val time: String,
    val text: String,
    val modeKey: String,
    val modeLabel: String
)

data class SoundChatUiState(
    val tab: ChatTab = ChatTab.SEND,
    val message: String = "",
    val modeKey: String = "audible",
    val sending: Boolean = false,
    val sendPercent: Int = 0,
    val sendPhase: String = "",
    val sendStatus: String = "대기 중",
    val sendNotice: String = "",
    val txWaveform: FloatArray = FloatArray(0),
    val receiving: Boolean = false,
    val rxStatus: String = "수신 대기 중",
    val rxNotice: String = "",
    val rxLevel: Float = 0f,
    val rxHz: Int = 0,
    val rxWaveform: FloatArray = FloatArray(0),
    val bubbles: List<ChatBubble> = emptyList(),
) {
    val mode: ModemMode
        get() = ModemModes.byKey(modeKey)
            ?: ModemModes.AUDIBLE

    val remainingChars: Int
        get() = 60 - message.codePointCount(
            0,
            message.length
        )

    val utf8Bytes: Int
        get() = message.toByteArray(Charsets.UTF_8).size

    val estimatedSeconds: Double
        get() = if (utf8Bytes == 0) {
            0.0
        } else {
            mode.durationSeconds(utf8Bytes, 48000)
        }
}

class SoundChatController(
    context: Context? = null
) {

    companion object {
        private const val SAMPLE_RATE = 48000
        private const val MAX_CODE_POINTS = 60

        private const val SEND_IDLE = "대기 중"
        private const val SEND_ACTIVE = "전송 중"
        private const val SEND_COMPLETED = "전송 완료 · 100%"
        private const val SEND_FAILED = "전송 실패"

        private const val RX_IDLE = "수신 대기 중"
        private const val RX_STOPPED = "수신 중지"

        private const val PLAYBACK_ERROR =
            "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."

        private const val MICROPHONE_ERROR =
            "마이크를 열 수 없어. 마이크 사용 상태를 확인해 줘."
    }

    private val player = TonePlayer()
    private val receiver = ToneReceiver(context)

    private val _state = MutableStateFlow(SoundChatUiState())

    val state: StateFlow<SoundChatUiState> =
        _state.asStateFlow()

    private val nextBubbleId = AtomicLong(0L)

    // 중지된 세션의 지연 콜백을 무시한다.
    private val sendGeneration = AtomicLong(0L)
    private val receiveGeneration = AtomicLong(0L)

    @Volatile
    private var released = false

    fun onMessageChange(value: String) {
        if (released) return

        val count = value.codePointCount(
            0,
            value.length
        )

        val limited = if (count > MAX_CODE_POINTS) {
            value.substring(
                0,
                value.offsetByCodePoints(
                    0,
                    MAX_CODE_POINTS
                )
            )
        } else {
            value
        }

        _state.update { current ->
            if (current.sending) {
                current
            } else {
                current.copy(
                    message = limited,
                    sendNotice = ""
                )
            }
        }
    }

    fun selectMode(key: String) {
        if (released) return

        val mode = ModemModes.byKey(key) ?: return

        _state.update { current ->
            if (current.sending) {
                current
            } else {
                current.copy(
                    modeKey = mode.key,
                    sendNotice = ""
                )
            }
        }
    }

    fun switchTab(tab: ChatTab) {
        if (released || _state.value.tab == tab) {
            return
        }

        sendGeneration.incrementAndGet()
        receiveGeneration.incrementAndGet()

        player.stop()
        receiver.stop()

        _state.update { current ->
            current.copy(
                tab = tab,
                sending = false,
                sendPercent = 0,
                sendPhase = "",
                sendStatus = SEND_IDLE,
                sendNotice = "",
                txWaveform = FloatArray(0),
                receiving = false,
                rxStatus = RX_IDLE,
                rxNotice = "",
                rxLevel = 0f,
                rxHz = 0,
                rxWaveform = FloatArray(0)
            )
        }
    }

    fun send() {
        if (released) return

        val current = _state.value

        if (
            current.tab != ChatTab.SEND ||
            current.sending ||
            player.isPlaying
        ) {
            return
        }

        if (current.message.isEmpty()) {
            _state.update {
                it.copy(
                    sendNotice = "전송할 메시지를 입력해 줘."
                )
            }
            return
        }

        val generation = sendGeneration.incrementAndGet()
        val mode = current.mode

        _state.update {
            it.copy(
                sending = true,
                sendPercent = 0,
                sendPhase = "프리앰블",
                sendStatus = SEND_ACTIVE,
                sendNotice = "",
                txWaveform = FloatArray(0)
            )
        }

        val pcm = try {
            Modem.encodeTextToSamples(
                text = current.message,
                mode = mode,
                rate = SAMPLE_RATE
            )
        } catch (exception: ModemException) {
            val notice = when (exception.code) {
                "EMPTY" ->
                    "전송할 메시지를 입력해 줘."

                "TOO_LONG" ->
                    "메시지는 최대 60자까지 입력할 수 있어."

                "SAMPLE_RATE" ->
                    "이 기기의 샘플레이트로는 선택한 대역을 재생할 수 없어."

                else ->
                    "메시지를 소리로 변환할 수 없어."
            }

            handleSendError(generation, notice)
            return
        } catch (_: Exception) {
            handleSendError(
                generation,
                "메시지를 소리로 변환할 수 없어."
            )
            return
        }

        val listener = object : TonePlayer.Listener {

            override fun onProgress(
                percent: Int,
                phase: String
            ) {
                updateSend(generation) { ui ->
                    ui.copy(
                        sendPercent = percent.coerceIn(0, 100),
                        sendPhase = phase,
                        sendStatus = SEND_ACTIVE
                    )
                }
            }

            override fun onWaveform(samples: FloatArray) {
                updateSend(generation) { ui ->
                    ui.copy(
                        txWaveform = samples.copyOf()
                    )
                }
            }

            override fun onCompleted() {
                updateSend(generation) { ui ->
                    ui.copy(
                        sending = false,
                        sendPercent = 100,
                        sendPhase = "",
                        sendStatus = SEND_COMPLETED,
                        sendNotice = "",
                        txWaveform = FloatArray(0)
                    )
                }
            }

            override fun onError(message: String) {
                handleSendError(generation, message)
            }
        }

        val started = try {
            player.play(
                pcm = pcm,
                mode = mode,
                sampleRate = SAMPLE_RATE,
                listener = listener
            )
        } catch (_: Exception) {
            false
        }

        if (!started) {
            updateSend(generation) { ui ->
                ui.copy(
                    sending = false,
                    sendPercent = 0,
                    sendPhase = "",
                    sendStatus = SEND_FAILED,
                    sendNotice = ui.sendNotice.ifEmpty {
                        PLAYBACK_ERROR
                    },
                    txWaveform = FloatArray(0)
                )
            }
        }
    }

    fun startReceive() {
        if (released) return

        val current = _state.value

        if (
            current.tab != ChatTab.RECEIVE ||
            current.receiving ||
            receiver.isRunning
        ) {
            return
        }

        val generation =
            receiveGeneration.incrementAndGet()

        _state.update {
            it.copy(
                receiving = true,
                rxStatus = RX_IDLE,
                rxNotice = "",
                rxLevel = 0f,
                rxHz = 0,
                rxWaveform = FloatArray(0)
            )
        }

        val listener = object : ToneReceiver.Listener {

            override fun onStatus(status: String) {
                updateReceive(generation) { ui ->
                    ui.copy(rxStatus = status)
                }
            }

            override fun onSignal(
                level: Float,
                hz: Int
            ) {
                updateReceive(generation) { ui ->
                    ui.copy(
                        rxLevel = level.coerceIn(0f, 1f),
                        rxHz = hz.coerceAtLeast(0)
                    )
                }
            }

            override fun onWaveform(samples: FloatArray) {
                updateReceive(generation) { ui ->
                    ui.copy(
                        rxWaveform = samples.copyOf()
                    )
                }
            }

            override fun onDecoded(result: ModemResult) {
                if (!result.ok) return

                val mode = result.mode ?: return

                val bubble = ChatBubble(
                    id = nextBubbleId.incrementAndGet(),
                    time = SimpleDateFormat(
                        "HH:mm",
                        Locale.getDefault()
                    ).format(Date()),
                    text = result.text,
                    modeKey = mode.key,
                    modeLabel = mode.label
                )

                updateReceive(generation) { ui ->
                    ui.copy(
                        bubbles = listOf(bubble) + ui.bubbles
                    )
                }
            }

            override fun onNotice(message: String) {
                updateReceive(generation) { ui ->
                    ui.copy(rxNotice = message)
                }
            }

            override fun onStopped(reason: String) {
                updateReceive(generation) { ui ->
                    ui.copy(
                        receiving = false,
                        rxStatus = reason,
                        rxLevel = 0f,
                        rxHz = 0,
                        rxWaveform = FloatArray(0)
                    )
                }
            }
        }

        val started = try {
            receiver.start(listener)
        } catch (_: SecurityException) {
            onMicrophoneDenied()
            return
        } catch (_: Exception) {
            false
        }

        if (!started) {
            updateReceive(generation) { ui ->
                ui.copy(
                    receiving = false,
                    rxStatus = RX_IDLE,
                    rxNotice = ui.rxNotice.ifEmpty {
                        MICROPHONE_ERROR
                    },
                    rxLevel = 0f,
                    rxHz = 0,
                    rxWaveform = FloatArray(0)
                )
            }
        }
    }

    fun stopReceive() {
        if (released) return

        receiveGeneration.incrementAndGet()

        receiver.stop()

        _state.update {
            it.copy(
                receiving = false,
                rxStatus = RX_STOPPED,
                rxLevel = 0f,
                rxHz = 0,
                rxWaveform = FloatArray(0)
            )
        }
    }

    fun onMicrophoneDenied() {
        if (released) return

        receiveGeneration.incrementAndGet()

        receiver.stop()

        _state.update {
            it.copy(
                receiving = false,
                rxStatus = RX_IDLE,
                rxNotice =
                    "마이크 권한이 거부됐어. 기기 설정에서 마이크 권한을 허용해 줘.",
                rxLevel = 0f,
                rxHz = 0,
                rxWaveform = FloatArray(0)
            )
        }
    }

    fun clearChat() {
        if (released) return

        _state.update {
            it.copy(bubbles = emptyList())
        }
    }

    fun release() {
        if (released) return

        released = true

        sendGeneration.incrementAndGet()
        receiveGeneration.incrementAndGet()

        player.stop()
        receiver.stop()

        _state.update {
            it.copy(
                sending = false,
                sendPercent = 0,
                sendPhase = "",
                sendStatus = SEND_IDLE,
                sendNotice = "",
                txWaveform = FloatArray(0),
                receiving = false,
                rxStatus = RX_STOPPED,
                rxNotice = "",
                rxLevel = 0f,
                rxHz = 0,
                rxWaveform = FloatArray(0)
            )
        }
    }

    private fun handleSendError(
        generation: Long,
        message: String
    ) {
        updateSend(generation) { ui ->
            ui.copy(
                sending = false,
                sendPercent = 0,
                sendPhase = "",
                sendStatus = SEND_FAILED,
                sendNotice = message,
                txWaveform = FloatArray(0)
            )
        }
    }

    private inline fun updateSend(
        generation: Long,
        transform: (SoundChatUiState) -> SoundChatUiState
    ) {
        _state.update { current ->
            if (
                !released &&
                sendGeneration.get() == generation &&
                current.tab == ChatTab.SEND
            ) {
                transform(current)
            } else {
                current
            }
        }
    }

    private inline fun updateReceive(
        generation: Long,
        transform: (SoundChatUiState) -> SoundChatUiState
    ) {
        _state.update { current ->
            if (
                !released &&
                receiveGeneration.get() == generation &&
                current.tab == ChatTab.RECEIVE
            ) {
                transform(current)
            } else {
                current
            }
        }
    }
}
