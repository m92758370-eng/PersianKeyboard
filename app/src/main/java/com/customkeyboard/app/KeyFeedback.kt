package com.customkeyboard.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * لرزش و صدای ضربه‌ی کلیدها. هر دو از تنظیمات برنامه کنترل می‌شن (مقدارِ ۰ یعنی خاموش).
 * صدا یه «تیک» کوتاهه که خودمون می‌سازیمش؛ پس به تنظیمِ «صدای لمس»‌ِ گوشی بستگی نداره.
 */
object KeyFeedback {

    private const val SAMPLE_RATE = 44100

    private var vibrator: Vibrator? = null
    private var track: AudioTrack? = null
    private var trackStyle = -1

    private var vibMs = 0
    private var vibStrength = 60
    private var volume = 0
    private var style = 0

    @Suppress("DEPRECATION")
    fun refresh(context: Context) {
        vibMs = PrefsHelper.getVibrationMs(context)
        vibStrength = PrefsHelper.getVibrationStrength(context)
        volume = PrefsHelper.getSoundVolume(context)
        val newStyle = PrefsHelper.getSoundStyle(context)
        if (vibrator == null) {
            vibrator = context.applicationContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (newStyle != style || (volume > 0 && track == null)) {
            style = newStyle
            buildTrack()
        }
    }

    /** با هر ضربه به کلید صدا زده می‌شه */
    @Suppress("DEPRECATION")
    fun onKeyDown() {
        if (vibMs > 0) {
            try {
                val v = vibrator
                if (v != null) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        val amplitude = (vibStrength * 255 / 100).coerceIn(1, 255)
                        v.vibrate(VibrationEffect.createOneShot(vibMs.toLong(), amplitude))
                    } else {
                        v.vibrate(vibMs.toLong())
                    }
                }
            } catch (t: Throwable) {
            }
        }
        if (volume > 0) {
            try {
                val t = track ?: return
                t.stop()
                t.reloadStaticData()
                t.setVolume(volume / 100f)
                t.play()
            } catch (t: Throwable) {
            }
        }
    }

    // سه نوع صدا: ۰ نرم، ۱ تیز، ۲ ضربه‌ای (کلفت)
    private fun buildTrack() {
        try {
            track?.release()
            track = null
            val (freq, ms, decay) = when (style) {
                1 -> Triple(2600.0, 18, 220.0)
                2 -> Triple(170.0, 45, 70.0)
                else -> Triple(950.0, 28, 120.0)
            }
            val n = SAMPLE_RATE * ms / 1000
            val data = ShortArray(n)
            for (i in 0 until n) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-decay * t)
                data[i] = (sin(2 * PI * freq * t) * env * 26000).toInt().toShort()
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val t = AudioTrack(attrs, format, data.size * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE)
            t.write(data, 0, data.size)
            track = t
        } catch (t: Throwable) {
            track = null
        }
    }
}
