package com.piotrgebski.stackandblast.services

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.SoundPool
import com.piotrgebski.stackandblast.BuildConfig
import com.piotrgebski.stackandblast.data.Settings
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The sound effects, with their volume. */
enum class Sound(val volume: Float) {
    PICKUP_1(0.12f), PICKUP_2(0.12f), PICKUP_3(0.12f), PICKUP_4(0.12f), PICKUP_5(0.12f),
    PLACE(0.30f), CHIME(0.25f), BLAST(0.40f), UNDO(0.25f), GAME_OVER(0.35f),
    ROW_BLAST(0.30f), COLUMN_BLAST(0.30f), COLOR_BOMB(0.30f),
    CHAIN_1(0.24f), CHAIN_2(0.28f), CHAIN_3(0.32f), CHAIN_4(0.36f), CHAIN_5(0.40f),
}

/**
 * Plays the game's sounds and music. Everything is computed by [Synth] on the first launch and
 * kept in the cache, so the app ships without audio files.
 */
class Audio(private val context: Context, private val settings: Settings, private val scope: CoroutineScope) {
    private val system = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attributes).build()
    private val ids = HashMap<Sound, Int>()
    private var track: AudioTrack? = null
    private var isComposing = false
    private var retry: Job? = null

    /** Set while the app is on screen. */
    var isInForeground = false
        set(value) {
            field = value
            updateMusic()
        }

    /** Set while a full-screen ad plays its own sound. */
    var isSuspended = false
        set(value) {
            field = value
            updateMusic()
        }

    init {
        scope.launch {
            val files = withContext(Dispatchers.IO) { Sound.entries.mapNotNull { sound -> soundFile(sound)?.let { sound to it } } }
            for ((sound, file) in files) ids[sound] = pool.load(file.path, 1)
        }
    }

    fun play(sound: Sound) {
        if (!settings.sound || isSuspended) return
        ids[sound]?.let { pool.play(it, sound.volume, sound.volume, 1, 0, 1f) }
    }

    fun pickUp(cellCount: Int) = play(Sound.entries[Sound.PICKUP_1.ordinal + cellCount.coerceIn(1, 5) - 1])
    fun chain(level: Int) = play(Sound.entries[Sound.CHAIN_1.ordinal + level.coerceIn(1, 5) - 1])

    /** Start or stop the music to match the settings. Never plays over the player's own music. */
    fun updateMusic() {
        retry?.cancel()
        val current = track
        if (!settings.music || !isInForeground || isSuspended) {
            if (current?.playState == AudioTrack.PLAYSTATE_PLAYING) current.pause()
            return
        }
        if (current?.playState == AudioTrack.PLAYSTATE_PLAYING) return
        if (system.isMusicActive) {
            // The player's own music, or the last second of an ad or sound effect: look again later
            retry = scope.launch {
                delay(5_000)
                updateMusic()
            }
            return
        }
        if (current != null) {
            current.play()
            return
        }
        if (isComposing) return
        isComposing = true
        scope.launch {
            val samples = withContext(Dispatchers.Default) { Synth.music() }
            track = musicTrack(samples)
            isComposing = false
            // Without audio output there is no track, and trying again would never end
            if (track != null) updateMusic()
        }
    }

    private fun musicTrack(samples: ShortArray): AudioTrack? {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(Synth.MUSIC_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        return try {
            val track = AudioTrack.Builder().setAudioAttributes(music).setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 2).build()
            track.write(samples, 0, samples.size)
            // Android can hand out a track that doesn't work, e.g. when other apps use all of them.
            // Playing it would crash.
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.setLoopPoints(0, samples.size, -1)
                track.setVolume(0.10f)
                track
            } else {
                track.release()
                null
            }
        } catch (_: UnsupportedOperationException) {
            null // no audio output on this device: play on without music
        }
    }

    /** SoundPool only reads files, so each sound is written once as a WAV. */
    private fun soundFile(sound: Sound): File? {
        // The version in the name makes an update with changed sounds write new files
        val directory = File(context.cacheDir, "sounds-${BuildConfig.VERSION_CODE}")
        val file = File(directory, "${sound.name.lowercase()}.wav")
        if (file.exists()) return file
        return try {
            directory.mkdirs()
            val temporary = File(directory, "${file.name}.tmp")
            temporary.writeBytes(wav(Synth.render(sound), Synth.RATE))
            if (temporary.renameTo(file)) file else null
        } catch (_: IOException) {
            null // full storage: the game works without this sound
        }
    }

    private fun wav(samples: ShortArray, rate: Int): ByteArray {
        val size = samples.size * 2
        return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(size)
            for (sample in samples) putShort(sample)
        }.array()
    }
}
