package com.suin.soundchat.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import com.suin.soundchat.modem.Modem
import com.suin.soundchat.modem.ModemResult
import kotlin.math.ceil

class ToneReceiver(
    context: Context? = null
) {

    interface Listener {
        fun onStatus(status: String)
        fun onSignal(level: Float, hz: Int)
        fun onWaveform(samples: FloatArray)
        fun onDecoded(result: ModemResult)
        fun onNotice(message: String)
        fun onStopped(reason: String)
    }

    companion object {
        private const val DEFAULT_RATE = 48000
        private const val FALLBACK_RATE = 44100
        private const val CHUNK_SIZE = 2048
        private const val FFT_SIZE = 4096
        private const val RING_SECONDS = 124

        private const val STATUS_WAITING = "수신 대기 중"
        private const val STATUS_RECEIVING = "데이터 수신 중"
        private const val STATUS_COMPLETED = "수신 완료"
        private const val STATUS_STOPPED = "수신 중지"

        private const val PERMISSION_ERROR =
            "마이크 권한이 거부됐어. 설정에서 허용해 줘."

        private const val MICROPHONE_ERROR =
            "마이크를 열 수 없어. 마이크 사용 상태를 확인해 줘."

        private const val CRC_ERROR =
            "체크섬 오류 — 다시 보내 주세요"

        private const val INCOMPLETE_ERROR =
            "신호가 불완전해. 가까이에서 다시 보내 줘."

        private const val AUDIBLE_ONLY_NOTICE =
            "이 기기의 샘플레이트에서는 가청 모드만 수신할 수 있어."
    }

    private class Session(
        val record: AudioRecord,
        val rate: Int,
        val listener: Listener
    ) {
        @Volatile
        var running = true

        var thread: Thread? = null
        var released = false
    }

    private val appContext = context?.applicationContext
    private val lock = Any()

    @Volatile
    private var session: Session? = null

    @Volatile
    private var currentRate = DEFAULT_RATE

    val isRunning: Boolean
        get() = session?.running == true

    val sampleRate: Int
        get() = currentRate

    @SuppressLint("MissingPermission")
    fun start(listener: Listener): Boolean {
        synchronized(lock) {
            if (session?.running == true) {
                return true
            }

            val source = resolveAudioSource()

            val record = try {
                openRecord(DEFAULT_RATE, source)
                    ?: openRecord(FALLBACK_RATE, source)
            } catch (_: SecurityException) {
                notifySafely {
                    listener.onNotice(PERMISSION_ERROR)
                }
                return false
            }

            if (record == null) {
                notifySafely {
                    listener.onNotice(MICROPHONE_ERROR)
                }
                return false
            }

            val rate = record.sampleRate

            val current = Session(
                record = record,
                rate = rate,
                listener = listener
            )

            currentRate = rate
            session = current

            val worker = Thread(
                { receiveLoop(current) },
                "SoundChat-ToneReceiver"
            )

            current.thread = worker

            dispatch(current) {
                listener.onNotice(
                    if (rate <= 39000) {
                        AUDIBLE_ONLY_NOTICE
                    } else {
                        ""
                    }
                )
            }

            dispatch(current) {
                listener.onStatus(STATUS_WAITING)
            }

            if (!current.running || session !== current) {
                releaseRecord(current)
                return false
            }

            try {
                worker.start()
            } catch (_: Exception) {
                current.running = false
                session = null

                releaseRecord(current)

                notifySafely {
                    listener.onNotice(MICROPHONE_ERROR)
                }

                return false
            }

            return true
        }
    }

    fun stop() {
        val current = synchronized(lock) {
            val active = session ?: return

            active.running = false
            session = null

            active
        }

        val worker = current.thread

        if (worker != null && worker !== Thread.currentThread()) {
            try {
                worker.join(500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        releaseRecord(current)

        notifySafely {
            current.listener.onStopped(STATUS_STOPPED)
        }
    }

    private fun resolveAudioSource(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val supported = try {
                val manager = appContext?.getSystemService(
                    Context.AUDIO_SERVICE
                ) as? AudioManager

                manager?.getProperty(
                    AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED
                ) == "true"
            } catch (_: Exception) {
                false
            }

            if (supported) {
                return MediaRecorder.AudioSource.UNPROCESSED
            }
        }

        return MediaRecorder.AudioSource.VOICE_RECOGNITION
    }

    @SuppressLint("MissingPermission")
    private fun openRecord(
        rate: Int,
        source: Int
    ): AudioRecord? {
        var record: AudioRecord? = null

        return try {
            val minBuffer = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            )

            if (minBuffer <= 0) {
                return null
            }

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            record = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(format)
                .setBufferSizeInBytes(
                    maxOf(minBuffer, FFT_SIZE * 4)
                )
                .build()

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                disposeRecord(record)
                return null
            }

            record.startRecording()

            if (
                record.recordingState !=
                AudioRecord.RECORDSTATE_RECORDING
            ) {
                disposeRecord(record)
                return null
            }

            record
        } catch (exception: SecurityException) {
            record?.let { disposeRecord(it) }
            throw exception
        } catch (_: Exception) {
            record?.let { disposeRecord(it) }
            null
        }
    }

    private fun receiveLoop(current: Session) {
        val rate = current.rate
        val record = current.record
        val listener = current.listener

        val ring = FloatArray(rate * RING_SECONDS)
        val chunk = FloatArray(CHUNK_SIZE)

        var size = 0
        var added = 0L
        var active = false
        var lastStatus = STATUS_WAITING
        var failure: String? = null

        try {
            try {
                Process.setThreadPriority(
                    Process.THREAD_PRIORITY_AUDIO
                )
            } catch (_: Exception) {
            }

            while (current.running) {
                val count = record.read(
                    chunk,
                    0,
                    CHUNK_SIZE,
                    AudioRecord.READ_BLOCKING
                )

                if (!current.running) {
                    break
                }

                if (count < 0) {
                    failure = MICROPHONE_ERROR
                    break
                }

                if (count == 0) {
                    Thread.sleep(10L)
                    continue
                }

                // 최근 124초 분량의 PCM을 유지한다.
                if (size + count > ring.size) {
                    ring.copyInto(
                        destination = ring,
                        destinationOffset = 0,
                        startIndex = rate,
                        endIndex = size
                    )

                    size -= rate
                }

                chunk.copyInto(
                    destination = ring,
                    destinationOffset = size,
                    startIndex = 0,
                    endIndex = count
                )

                size += count
                added += count.toLong()

                val analysisSize = minOf(size, FFT_SIZE)

                val spectrum = AudioAnalyzer.analyze(
                    samples = ring,
                    offset = size - analysisSize,
                    size = analysisSize,
                    sampleRate = rate,
                    fftSize = FFT_SIZE
                )

                dispatch(current) {
                    listener.onSignal(
                        spectrum.level,
                        spectrum.peakHz
                    )
                }

                val waveformSize = minOf(size, CHUNK_SIZE)

                val waveform = ring.copyOfRange(
                    size - waveformSize,
                    size
                )

                dispatch(current) {
                    listener.onWaveform(waveform)
                }

                if (!current.running) {
                    break
                }

                val decodeInterval = rate *
                    if (active) 0.55 else 0.32

                if (added.toDouble() < decodeInterval) {
                    continue
                }

                added = 0L

                val result = Modem.decodeSamples(
                    samples = ring.copyOfRange(0, size),
                    rate = rate
                )

                if (!current.running) {
                    break
                }

                active = result.error == "INCOMPLETE"

                if (active) {
                    lastStatus = STATUS_RECEIVING

                    dispatch(current) {
                        listener.onStatus(lastStatus)
                    }

                    continue
                }

                if (result.ok) {
                    lastStatus = STATUS_COMPLETED

                    dispatch(current) {
                        listener.onDecoded(result)
                    }

                    dispatch(current) {
                        listener.onNotice("")
                    }

                    dispatch(current) {
                        listener.onStatus(STATUS_COMPLETED)
                    }
                } else {
                    if (
                        result.error != "NO_SYNC" ||
                        lastStatus == STATUS_RECEIVING
                    ) {
                        dispatch(current) {
                            listener.onNotice(
                                if (result.crcError) {
                                    CRC_ERROR
                                } else {
                                    INCOMPLETE_ERROR
                                }
                            )
                        }

                        lastStatus = STATUS_WAITING

                        dispatch(current) {
                            listener.onStatus(lastStatus)
                        }
                    }
                }

                // 성공한 프레임 또는 오래된 탐색 데이터를 제거한다.
                val drop = minOf(
                    size,
                    if (result.ok) {
                        result.end
                    } else {
                        maxOf(
                            0,
                            size - ceil(1.15 * rate).toInt()
                        )
                    }
                ).coerceAtLeast(0)

                if (drop > 0) {
                    ring.copyInto(
                        destination = ring,
                        destinationOffset = 0,
                        startIndex = drop,
                        endIndex = size
                    )

                    size -= drop
                }
            }
        } catch (_: SecurityException) {
            if (current.running) {
                failure = PERMISSION_ERROR
            }
        } catch (_: InterruptedException) {
            if (current.running) {
                failure = MICROPHONE_ERROR
            }

            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            if (current.running) {
                failure = MICROPHONE_ERROR
            }
        } finally {
            synchronized(lock) {
                if (session === current) {
                    current.running = false
                    session = null

                    releaseRecord(current)

                    if (failure != null) {
                        notifySafely {
                            listener.onNotice(failure)
                        }
                    }

                    notifySafely {
                        listener.onStopped(STATUS_STOPPED)
                    }
                }
            }

            releaseRecord(current)
        }
    }

    private fun releaseRecord(current: Session) {
        synchronized(current) {
            if (current.released) {
                return
            }

            current.released = true

            disposeRecord(current.record)
        }
    }

    private fun disposeRecord(record: AudioRecord) {
        try {
            if (
                record.recordingState ==
                AudioRecord.RECORDSTATE_RECORDING
            ) {
                record.stop()
            }
        } catch (_: Exception) {
        }

        try {
            record.release()
        } catch (_: Exception) {
        }
    }

    private fun dispatch(
        current: Session,
        block: () -> Unit
    ) {
        synchronized(lock) {
            if (session === current && current.running) {
                notifySafely(block)
            }
        }
    }

    private inline fun notifySafely(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
        }
    }
}
