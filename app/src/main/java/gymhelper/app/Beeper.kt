package gymhelper.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Two groups of three short beeps on the alarm stream (speaker and headphones together, follows the alarm
 * volume), briefly ducking any music, plus a vibration.
 */
object Beeper {
    private val handler = Handler(Looper.getMainLooper())
    private var current: AudioTrack? = null
    private var currentFocus: Pair<AudioManager, AudioFocusRequest>? = null
    private var vibrator: Vibrator? = null

    /** Cut the alert short (you tapped Start / I'm ready / Set done). */
    fun stop() {
        handler.post {
            handler.removeCallbacksAndMessages(null)
            current?.let { runCatching { it.stop() }; it.release() }
            current = null
            currentFocus?.let { (am, f) -> am.abandonAudioFocusRequest(f) }
            currentFocus = null
            vibrator?.cancel()
        }
    }

    fun beep(context: Context, settings: Settings) {
        handler.post {
            if (!settings.muted) playTones(context)
            if (settings.vibrate) vibrate(context)
        }
    }

    private fun playTones(context: Context) {
        val am = context.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .build()
        am.requestAudioFocus(focus)
        // The whole pattern is rendered into one sound clip, so the beeps are evenly spaced
        // (timed separately, the last beep of a group tended to come late).
        val pcm = pattern
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (e: Exception) {
            am.abandonAudioFocusRequest(focus)
            return
        }
        current?.let { runCatching { it.stop() }; it.release() }
        track.write(pcm, 0, pcm.size)
        track.play()
        current = track
        currentFocus = am to focus
        handler.postDelayed({
            if (current === track) {
                track.release()
                current = null
                am.abandonAudioFocusRequest(focus)
                currentFocus = null
            }
        }, pcm.size * 1000L / RATE + 300)
    }

    private const val RATE = 44100

    /** Three beeps, a pause, three more. Beep 200 ms every 400 ms; 1 s between the groups. */
    private val pattern: ShortArray by lazy {
        val beepMs = 200
        val starts = listOf(0, 400, 800, 1800, 2200, 2600)
        val total = (starts.last() + beepMs + 50) * RATE / 1000
        val out = ShortArray(total)
        val beepLen = beepMs * RATE / 1000
        val fade = 5 * RATE / 1000
        for (startMs in starts) {
            val off = startMs * RATE / 1000
            for (i in 0 until beepLen) {
                val env = minOf(1.0, i / fade.toDouble(), (beepLen - i) / fade.toDouble())
                val v = kotlin.math.sin(2 * Math.PI * 1000.0 * i / RATE) * env * 0.9
                out[off + i] = (v * Short.MAX_VALUE).toInt().toShort()
            }
        }
        out
    }

    private fun vibrate(context: Context) {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = v
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 200, 200, 200, 200, 800, 200, 200, 200, 200, 200), -1))
    }
}
