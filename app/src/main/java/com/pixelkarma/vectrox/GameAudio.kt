package com.pixelkarma.vectrox

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

internal class GameAudio(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val samples = mapOf(
        Cue.COUNTDOWN to R.raw.countdown, Cue.GO to R.raw.countdown_final,
        Cue.LINE_START to R.raw.line_start, Cue.TURN to R.raw.turn, Cue.LINE_END to R.raw.line_complete,
        Cue.CAPTURE to R.raw.area_capture, Cue.WALL_HIT to R.raw.enemy_wall_hit, Cue.DEATH to R.raw.death,
        Cue.LEVEL_COMPLETE to R.raw.level_win, Cue.GAME_OVER to R.raw.game_over
    ).mapValues { (_, resource) -> pool.load(context, resource, 1) }
    private val click = pool.load(context, R.raw.menu_select, 1)
    private val move = pool.load(context, R.raw.move_loop, 1)
    private var movement = 0
    var enabled = true
        set(value) {
            field = value
            if (!value) moving(false)
        }

    fun play(cue: Cue) {
        val volume = when (cue) {
            Cue.WALL_HIT, Cue.TURN -> 0.27f
            Cue.LINE_START, Cue.LINE_END -> 0.40f
            else -> 0.58f
        }
        samples[cue]?.let { play(it, volume) }
    }

    fun click() = play(click, 0.38f)

    fun moving(active: Boolean) {
        if (enabled && active) {
            if (movement == 0) movement = pool.play(move, 0.15f, 0.15f, 0, -1, 1f)
        } else if (movement != 0) {
            pool.stop(movement)
            movement = 0
        }
    }

    fun suspend() {
        moving(false)
        pool.autoPause()
    }

    fun release() = pool.release()

    private fun play(sample: Int, volume: Float) {
        if (enabled) pool.play(sample, volume, volume, 1, 0, 1f)
    }
}
