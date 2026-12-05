package gymhelper.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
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
 * Beeps on the alarm stream (speaker, follows the alarm volume), or only in the headphones when
 * they're connected (media volume), briefly ducking any music, plus a vibration.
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
            if (!settings.muted) playTones(context, settings.beeps)
            if (settings.vibrate) vibrate(context, settings.beeps)
        }
    }

    private fun playTones(context: Context, beeps: Int) {
        val am = context.getSystemService(AudioManager::class.java)
        // With headphones connected, play only there (media stream, routed to the headphones).
        // Otherwise use the alarm stream, which rings on the speaker even at low media volume.
        val phones = headphones(am)
        val attrs = AudioAttributes.Builder()
            .setUsage(if (phones != null) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .build()
        am.requestAudioFocus(focus)
        // The whole pattern is rendered into one sound clip, so the beeps are evenly spaced
        // (timed separately, the last beep of a group tended to come late).
        val pcm = pattern(beeps)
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
        phones?.let { track.setPreferredDevice(it) }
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

    /** Beep start times (ms) for 1, 3 or 6 beeps: 200 ms beeps every 400 ms; 6 = two groups of three. */
    private fun starts(beeps: Int): List<Int> = when (beeps) {
        1 -> listOf(0)
        3 -> listOf(0, 400, 800)
        else -> listOf(0, 400, 800, 1800, 2200, 2600)
    }

    private val patterns = mutableMapOf<Int, ShortArray>()

    private fun pattern(beeps: Int): ShortArray = patterns.getOrPut(beeps) {
        val beepMs = 200
        val starts = starts(beeps)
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

    private val headphoneTypes = buildSet {
        add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        add(AudioDeviceInfo.TYPE_USB_HEADSET)
        if (Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    /** A connected headphone output, if any. */
    private fun headphones(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in headphoneTypes }

    private fun vibrate(context: Context, beeps: Int) {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = v
        // Same rhythm as the beeps: off/on pairs.
        val timings = mutableListOf<Long>()
        var t = 0L
        for (st in starts(beeps)) {
            timings += st - t; timings += 200L; t = st + 200L
        }
        v.vibrate(VibrationEffect.createWaveform(timings.toLongArray(), -1))
    }
}
