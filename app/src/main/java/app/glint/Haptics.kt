package app.glint

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Glint's own vibrations, played on the vibrator directly instead of through Android's
 * "touch feedback". They're marked as alarm vibrations: Android lets those through in sound,
 * vibrate and silent mode, in Do Not Disturb (unless set to "total silence"), in battery saver,
 * and whatever the touch-feedback setting is. Touch and notification vibrations are muted by
 * silent mode on many phones, which is why Glint doesn't use them.
 *
 * Android still has the last word: with all vibration switched off ("Vibration & haptics" off),
 * no app can vibrate.
 *
 * All intensities are kept deliberately subtle: short durations and low amplitudes so the
 * vibration is felt as a gentle confirmation rather than a buzz.
 */
object Haptics {
    private var vib: Vibrator? = null
    private var lastTick = 0L

    private fun vibrator(c: Context): Vibrator? {
        vib?.let { return it }
        val v = if (Build.VERSION.SDK_INT >= 31)
            (c.applicationContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (c.applicationContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
        vib = v?.takeIf { it.hasVibrator() }
        return vib
    }

    /**
     * Builds a subtle vibration effect. Amplitudes are well below the maximum (255): tick ~70,
     * click ~110, hold ~160. Durations are short: 10–25 ms.
     */
    private fun effect(v: Vibrator, kind: Int): VibrationEffect {
        // (durationMs, amplitude)
        val (ms0, amp0) = when (kind) {
            0 -> 8L to 50    // light tick for ruler / picker steps — very subtle
            1 -> 12L to 85   // tap that did something — gentle confirmation
            else -> 20L to 120 // hold that did something — noticeable but not heavy
        }
        // "Strong" in Display & accessibility: longer and firmer; "Light" keeps the values above
        val strong = Prefs.hapticLevel == 2
        val ms = if (strong) ms0 + 6 else ms0
        val amp = if (strong) (amp0 * 2).coerceAtMost(255) else amp0
        if (Build.VERSION.SDK_INT >= 29 && v.hasAmplitudeControl()) {
            return VibrationEffect.createOneShot(ms, amp)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            return VibrationEffect.createPredefined(when (kind) {
                0, 1 -> VibrationEffect.EFFECT_CLICK
                else -> VibrationEffect.EFFECT_HEAVY_CLICK
            })
        }
        @Suppress("DEPRECATION")
        return VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
    }

    private fun play(c: Context, kind: Int) {
        Prefs.init(c)
        if (Prefs.hapticLevel == 0) return
        val v = vibrator(c) ?: return
        val e = effect(v, kind)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                // vibrate(effect, VibrationAttributes) only exists from Android 13; before that, audio attributes
                @Suppress("DEPRECATION")
                v.vibrate(e, AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            }
        }
    }

    /**
     * A light tick for each step: on a ruler, a picker or a list being reordered (these follow the
     * Corners "Haptic ticks" switch), and on Glint's own sliders ([always]). Subtle: ~50 amplitude,
     * 8 ms.
     */
    fun tick(c: Context, always: Boolean = false) {
        if (!always && !CornerPrefs.haptics) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 12) return
        lastTick = now
        play(c, 0)
    }

    /** A tap that did something. Subtle: ~85 amplitude, 12 ms. */
    fun click(c: Context) = play(c, 1)

    /** A hold that did something. Subtle but firmer: ~120 amplitude, 20 ms. */
    fun heavy(c: Context) = play(c, 2)
}
