package dev.rowcoach.service

import android.media.AudioManager
import android.media.ToneGenerator
import dev.rowcoach.workout.Cue

/**
 * Audible cues for the cox. Uses the alarm stream so beeps are heard even when media volume is
 * down; ToneGenerator needs no permission.
 */
class Beeper {
    var enabled = true
    private var tg: ToneGenerator? = null

    fun play(cue: Cue) {
        if (!enabled) return
        val gen = tg ?: runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()?.also { tg = it } ?: return
        when (cue) {
            Cue.TICK -> gen.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            Cue.GO -> gen.startTone(ToneGenerator.TONE_DTMF_D, 700)
            Cue.PIECE_END -> gen.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
            Cue.WORKOUT_END -> gen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900)
        }
    }

    fun release() {
        tg?.release()
        tg = null
    }
}
