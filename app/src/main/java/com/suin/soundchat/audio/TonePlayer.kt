package com.suin.soundchat.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.suin.soundchat.modem.ModemMode

class TonePlayer {

    interface Listener {
        fun onProgress(percent: Int, phase: String)
        fun onWaveform(samples: FloatArray)
        fun onCompleted()
        fun onError(message: String)
    }

    private class Session(
        val track: AudioTrack,
        val pcm: FloatArray,
        val mode: ModemMode,
        val rate: Int,
        val listener: Listener
    ) {
        @Volatile
        var cancelled = false

        var thread: Thread? = null
        var released = false
    }

    private val lock = Any()

    @Volatile
    private var session: Session? = null

    val isPlaying: Boolean
        get() = session?.cancelled == false

    fun play(
        pcm: FloatArray,
        mode: ModemMode,
        sampleRate: Int,
        listener: Listener
    ): Boolean {
        stop()

        if (sampleRate <= 2.0 * mode.bandHigh) {
            notifySafely {
                listener.onError(
                    "이 기기의 샘플레이트로는 선택한 대역을 재생할 수 없어."
                )
            }
            return false
        }

        if (pcm.isEmpty()) {
            notifySafely {
                listener.onError(
                    "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."
                )
            }
            return false
        }

        val track = createTrack(
            pcmSize = pcm.size,
            sampleRate = sampleRate
        )

        if (track == null) {
            notifySafely {
                listener.onError(
                    "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."
                )
            }
            return false
        }

        val current = Session(
            track = track,
            pcm = pcm,
            mode = mode,
            rate = sampleRate,
            listener = listener
        )

        val worker = Thread(
            { playbackLoop(current) },
            "SoundChat-TonePlayer"
        )

        current.thread = worker

        synchronized(lock) {
            if (session != null) {
                releaseTrack(current)
                return false
            }

            session = current

            try {
                worker.start()
            } catch (_: Exception) {
                session = null
                releaseTrack(current)

                notifySafely {
                    listener.onError(
                        "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."
                    )
                }

                return false
            }
        }

        return true
    }

    fun stop() {
        val current = synchronized(lock) {
            val active = session ?: return

            active.cancelled = true
            session = null

            active
        }

        current.thread?.interrupt()

        releaseTrack(current)

        val worker = current.thread

        if (worker != null && worker !== Thread.currentThread()) {
            try {
                worker.join(500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun createTrack(
        pcmSize: Int,
        sampleRate: Int
    ): AudioTrack? {
        var track: AudioTrack? = null

        return try {
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            )

            if (minBuffer <= 0) {
                return null
            }

            val bufferSize = maxOf(
                pcmSize * 4,
                minBuffer * 2
            )

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(
                    AudioAttributes.CONTENT_TYPE_SONIFICATION
                )
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setPerformanceMode(
                    AudioTrack.PERFORMANCE_MODE_NONE
                )
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                null
            } else {
                track
            }
        } catch (_: Exception) {
            try {
                track?.release()
            } catch (_: Exception) {
            }

            null
        }
    }

    private fun playbackLoop(current: Session) {
        val track = current.track
        val pcm = current.pcm
        val rate = current.rate

        var completed = false
        var error: String? = null

        try {
            if (current.cancelled) {
                return
            }

            val written = track.write(
                pcm,
                0,
                pcm.size,
                AudioTrack.WRITE_BLOCKING
            )

            if (current.cancelled) {
                return
            }

            if (written != pcm.size) {
                throw IllegalStateException(
                    "AudioTrack write failed: $written"
                )
            }

            synchronized(current) {
                if (current.cancelled || current.released) {
                    return
                }

                track.play()
            }

            val symbolSeconds = Math.round(
                rate * current.mode.symbolMs / 1000.0
            ).toDouble() / rate

            val durationSeconds = pcm.size.toDouble() / rate

            while (!current.cancelled) {
                val rawHead = track.playbackHeadPosition
                    .toLong() and 0xFFFFFFFFL

                val head = rawHead
                    .coerceIn(0L, pcm.size.toLong())
                    .toInt()

                val elapsedMs = head * 1000L / rate
                val elapsedSeconds = elapsedMs / 1000.0

                val percent = (
                    head * 100L / pcm.size
                ).toInt().coerceIn(0, 100)

                val symbolIndex =
                    elapsedSeconds / symbolSeconds

                val phase = when {
                    symbolIndex < 16.0 -> "프리앰블"
                    symbolIndex < 20.0 -> "헤더"
                    elapsedSeconds <
                        durationSeconds - 4.0 * symbolSeconds ->
                        "데이터"
                    else -> "CRC"
                }

                dispatch(current) {
                    current.listener.onProgress(percent, phase)
                }

                val waveform = pcm.copyOfRange(
                    head,
                    minOf(head + 1024, pcm.size)
                )

                dispatch(current) {
                    current.listener.onWaveform(waveform)
                }

                if (
                    head >= pcm.size ||
                    track.playState != AudioTrack.PLAYSTATE_PLAYING
                ) {
                    completed = true
                    break
                }

                Thread.sleep(40L)
            }
        } catch (_: InterruptedException) {
            if (!current.cancelled) {
                error =
                    "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."
            }

            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            if (!current.cancelled) {
                error =
                    "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."
            }
        } finally {
            synchronized(lock) {
                if (session === current && !current.cancelled) {
                    session = null

                    if (completed) {
                        notifySafely {
                            current.listener.onProgress(100, "CRC")
                        }

                        notifySafely {
                            current.listener.onCompleted()
                        }
                    } else if (error != null) {
                        notifySafely {
                            current.listener.onError(error)
                        }
                    }
                }
            }

            releaseTrack(current)
        }
    }

    private fun releaseTrack(current: Session) {
        synchronized(current) {
            if (current.released) {
                return
            }

            current.released = true

            try {
                current.track.pause()
            } catch (_: Exception) {
            }

            try {
                current.track.flush()
            } catch (_: Exception) {
            }

            try {
                current.track.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun dispatch(
        current: Session,
        block: () -> Unit
    ) {
        synchronized(lock) {
            if (session === current && !current.cancelled) {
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
