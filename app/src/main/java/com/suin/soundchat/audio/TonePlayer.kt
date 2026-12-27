package com.suin.soundchat.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import com.suin.soundchat.modem.ModemMode

class TonePlayer {

    interface Listener {
        fun onProgress(percent: Int, phase: String)
        fun onWaveform(samples: FloatArray)
        fun onCompleted()
        fun onError(message: String)
    }

    companion object {
        private const val TAG = "TonePlayer"
        private const val CHUNK_SIZE = 2048
        private const val MIN_BUFFER_BYTES = 8192
        private const val PROGRESS_INTERVAL_MS = 40L
        private const val DRAIN_TIMEOUT_MS = 5000L

        private const val PLAYBACK_ERROR =
            "오디오를 재생할 수 없어. 출력 장치를 확인해 줘."

        private const val SAMPLE_RATE_ERROR =
            "이 기기의 샘플레이트로는 선택한 대역을 재생할 수 없어."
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
            Log.e(
                TAG,
                "Unsupported sample rate",
                IllegalArgumentException(
                    "rate=$sampleRate, bandHigh=${mode.bandHigh}"
                )
            )

            notifySafely {
                listener.onError(SAMPLE_RATE_ERROR)
            }

            return false
        }

        if (pcm.isEmpty()) {
            Log.e(
                TAG,
                "Empty PCM buffer",
                IllegalArgumentException("PCM buffer is empty")
            )

            notifySafely {
                listener.onError(PLAYBACK_ERROR)
            }

            return false
        }

        val track = createTrack(sampleRate)

        if (track == null) {
            notifySafely {
                listener.onError(PLAYBACK_ERROR)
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
                Log.e(
                    TAG,
                    "Another playback session is active",
                    IllegalStateException("Session already exists")
                )

                releaseTrack(current)

                notifySafely {
                    listener.onError(PLAYBACK_ERROR)
                }

                return false
            }

            session = current

            try {
                worker.start()
            } catch (exception: Exception) {
                Log.e(
                    TAG,
                    "Failed to start playback thread",
                    exception
                )

                session = null
                current.cancelled = true

                releaseTrack(current)

                notifySafely {
                    listener.onError(PLAYBACK_ERROR)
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

        // 블로킹 write를 해제한 뒤 워커 종료를 기다린다.
        pauseAndFlush(current)

        current.thread?.interrupt()

        val worker = current.thread

        if (
            worker != null &&
            worker !== Thread.currentThread()
        ) {
            try {
                worker.join(500L)
            } catch (exception: InterruptedException) {
                Log.e(
                    TAG,
                    "Interrupted while stopping playback",
                    exception
                )

                Thread.currentThread().interrupt()
            }
        }

        releaseTrack(current)
    }

    private fun createTrack(
        sampleRate: Int
    ): AudioTrack? {
        var track: AudioTrack? = null

        return try {
            var minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            if (minBuffer <= 0) {
                Log.e(
                    TAG,
                    "Invalid minimum buffer size; retrying PCM16",
                    IllegalStateException(
                        "rate=$sampleRate, minBuffer=$minBuffer"
                    )
                )

                minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }

            if (minBuffer <= 0) {
                throw IllegalStateException(
                    "PCM16 getMinBufferSize failed: $minBuffer"
                )
            }

            val bufferSize = maxOf(
                minBuffer * 2,
                MIN_BUFFER_BYTES
            )

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(
                    AudioAttributes.CONTENT_TYPE_SONIFICATION
                )
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(
                    AudioFormat.ENCODING_PCM_16BIT
                )
                .setSampleRate(sampleRate)
                .setChannelMask(
                    AudioFormat.CHANNEL_OUT_MONO
                )
                .build()

            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(
                    AudioTrack.PERFORMANCE_MODE_NONE
                )
                .build()

            if (
                track.state != AudioTrack.STATE_INITIALIZED
            ) {
                throw IllegalStateException(
                    "AudioTrack initialization failed: " +
                        "state=${track.state}, " +
                        "rate=$sampleRate, " +
                        "bufferBytes=$bufferSize"
                )
            }

            Log.i(
                TAG,
                "AudioTrack initialized: " +
                    "PCM16, MODE_STREAM, " +
                    "rate=$sampleRate, " +
                    "minBuffer=$minBuffer, " +
                    "bufferBytes=$bufferSize"
            )

            track
        } catch (exception: Exception) {
            Log.e(
                TAG,
                "Failed to create PCM16 streaming AudioTrack",
                exception
            )

            try {
                track?.release()
            } catch (releaseException: Exception) {
                Log.e(
                    TAG,
                    "Failed to release invalid AudioTrack",
                    releaseException
                )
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

            // Float32 PCM을 signed 16-bit PCM으로 변환한다.
            val pcm16 = ShortArray(pcm.size) { index ->
                (
                    pcm[index].coerceIn(-1f, 1f) * 32767f
                ).toInt().toShort()
            }

            synchronized(current) {
                if (
                    current.cancelled ||
                    current.released
                ) {
                    return
                }

                track.play()

                if (
                    track.playState !=
                    AudioTrack.PLAYSTATE_PLAYING
                ) {
                    throw IllegalStateException(
                        "AudioTrack.play failed: " +
                            "playState=${track.playState}"
                    )
                }
            }

            val symbolSamples = Math.round(
                rate * current.mode.symbolMs / 1000.0
            ).toInt().coerceAtLeast(1)

            var writtenSamples = 0
            var lastProgressAt = 0L
            var lastWriteAt = SystemClock.elapsedRealtime()

            publishProgress(
                current = current,
                head = 0,
                symbolSamples = symbolSamples
            )

            // 워커 스레드에서 PCM을 청크 단위로 공급한다.
            while (
                writtenSamples < pcm16.size &&
                !current.cancelled
            ) {
                val count = minOf(
                    CHUNK_SIZE,
                    pcm16.size - writtenSamples
                )

                val written = track.write(
                    pcm16,
                    writtenSamples,
                    count,
                    AudioTrack.WRITE_BLOCKING
                )

                if (current.cancelled) {
                    return
                }

                if (written < 0) {
                    throw IllegalStateException(
                        "AudioTrack.write failed: " +
                            "code=$written, " +
                            "offset=$writtenSamples, " +
                            "requested=$count"
                    )
                }

                val now = SystemClock.elapsedRealtime()

                if (written == 0) {
                    if (
                        now - lastWriteAt >= DRAIN_TIMEOUT_MS
                    ) {
                        throw IllegalStateException(
                            "AudioTrack.write stalled"
                        )
                    }

                    Thread.sleep(10L)
                } else {
                    writtenSamples += written
                    lastWriteAt = now
                }

                if (
                    now - lastProgressAt >=
                    PROGRESS_INTERVAL_MS
                ) {
                    val head = readPlaybackHead(current)

                    publishProgress(
                        current = current,
                        head = head,
                        symbolSamples = symbolSamples
                    )

                    lastProgressAt = now
                }

                if (
                    track.playState !=
                    AudioTrack.PLAYSTATE_PLAYING
                ) {
                    throw IllegalStateException(
                        "AudioTrack stopped while streaming: " +
                            "playState=${track.playState}"
                    )
                }
            }

            if (current.cancelled) {
                return
            }

            // write 완료와 실제 재생 완료를 구분한다.
            var lastHead = readPlaybackHead(current)
            var lastHeadAt = SystemClock.elapsedRealtime()

            while (!current.cancelled) {
                val head = readPlaybackHead(current)
                val now = SystemClock.elapsedRealtime()

                publishProgress(
                    current = current,
                    head = head,
                    symbolSamples = symbolSamples
                )

                if (head >= pcm.size) {
                    completed = true
                    break
                }

                if (
                    track.playState !=
                    AudioTrack.PLAYSTATE_PLAYING
                ) {
                    throw IllegalStateException(
                        "AudioTrack stopped before drain: " +
                            "head=$head, total=${pcm.size}"
                    )
                }

                if (head > lastHead) {
                    lastHead = head
                    lastHeadAt = now
                } else if (
                    now - lastHeadAt >= DRAIN_TIMEOUT_MS
                ) {
                    throw IllegalStateException(
                        "Playback head stalled: " +
                            "head=$head, total=${pcm.size}"
                    )
                }

                Thread.sleep(PROGRESS_INTERVAL_MS)
            }
        } catch (exception: InterruptedException) {
            if (!current.cancelled) {
                Log.e(
                    TAG,
                    "Playback thread interrupted",
                    exception
                )

                error = PLAYBACK_ERROR
            }

            Thread.currentThread().interrupt()
        } catch (exception: Exception) {
            if (!current.cancelled) {
                Log.e(
                    TAG,
                    "PCM16 streaming playback failed",
                    exception
                )

                error = PLAYBACK_ERROR
            }
        } finally {
            releaseTrack(current)

            synchronized(lock) {
                if (
                    session === current &&
                    !current.cancelled
                ) {
                    session = null

                    val failure = error

                    if (completed) {
                        notifySafely {
                            current.listener.onProgress(
                                100,
                                "CRC"
                            )
                        }

                        notifySafely {
                            current.listener.onWaveform(
                                FloatArray(0)
                            )
                        }

                        notifySafely {
                            current.listener.onCompleted()
                        }
                    } else if (failure != null) {
                        notifySafely {
                            current.listener.onError(failure)
                        }
                    }
                }
            }
        }
    }

    private fun readPlaybackHead(
        current: Session
    ): Int {
        val rawHead =
            current.track.playbackHeadPosition.toLong() and
                0xFFFFFFFFL

        return rawHead.coerceIn(
            0L,
            current.pcm.size.toLong()
        ).toInt()
    }

    private fun publishProgress(
        current: Session,
        head: Int,
        symbolSamples: Int
    ) {
        val pcm = current.pcm

        val position = head.coerceIn(0, pcm.size)

        val percent = (
            position * 100L / pcm.size
        ).toInt().coerceIn(0, 100)

        val symbolIndex = position / symbolSamples

        val crcStart = (
            pcm.size - 4L * symbolSamples
        ).coerceAtLeast(0L)

        val phase = when {
            symbolIndex < 16 -> "프리앰블"
            symbolIndex < 20 -> "헤더"
            position.toLong() < crcStart -> "데이터"
            else -> "CRC"
        }

        dispatch(current) {
            current.listener.onProgress(
                percent,
                phase
            )
        }

        val waveform = pcm.copyOfRange(
            position,
            minOf(position + 1024, pcm.size)
        )

        dispatch(current) {
            current.listener.onWaveform(waveform)
        }
    }

    private fun pauseAndFlush(current: Session) {
        synchronized(current) {
            if (current.released) {
                return
            }

            pauseAndFlushLocked(current)
        }
    }

    private fun pauseAndFlushLocked(
        current: Session
    ) {
        try {
            if (
                current.track.playState ==
                AudioTrack.PLAYSTATE_PLAYING
            ) {
                current.track.pause()
            }
        } catch (exception: Exception) {
            Log.e(
                TAG,
                "AudioTrack.pause failed",
                exception
            )
        }

        try {
            current.track.flush()
        } catch (exception: Exception) {
            Log.e(
                TAG,
                "AudioTrack.flush failed",
                exception
            )
        }
    }

    private fun releaseTrack(current: Session) {
        synchronized(current) {
            if (current.released) {
                return
            }

            current.released = true

            pauseAndFlushLocked(current)

            try {
                current.track.release()
            } catch (exception: Exception) {
                Log.e(
                    TAG,
                    "AudioTrack.release failed",
                    exception
                )
            }
        }
    }

    private fun dispatch(
        current: Session,
        block: () -> Unit
    ) {
        synchronized(lock) {
            if (
                session === current &&
                !current.cancelled
            ) {
                notifySafely(block)
            }
        }
    }

    private inline fun notifySafely(
        block: () -> Unit
    ) {
        try {
            block()
        } catch (exception: Exception) {
            Log.e(
                TAG,
                "Playback listener callback failed",
                exception
            )
        }
    }
}
