package com.pixelkarma.vectrox

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal enum class Phase { COUNTDOWN, PLAYING, DEATH, LEVEL_COMPLETE, GAME_OVER }

internal enum class Cue {
    COUNTDOWN, GO, LINE_START, TURN, LINE_END, CAPTURE, WALL_HIT, DEATH, LEVEL_COMPLETE, GAME_OVER
}

internal class Game(
    val board: Board = Board(),
    private val random: Random = Random.Default,
    private val playCue: (Cue) -> Unit = {}
) {
    var phase = Phase.COUNTDOWN
        private set
    var level = 1
        private set
    var lives = 3
        private set
    var score = 0L
        private set
    var bonus = 0L
        private set
    var bonusLife = false
        private set
    val target get() = (50L + 2L * (level - 1)).coerceAtMost(75L).toInt()
    val percent get() = board.claimed * 100.0 / board.interiorSize
    val countdown get() = ceil(remaining).toInt().coerceAtLeast(1)
    private val speed get() = (1.0 + 0.03 * (level - 1)).coerceAtMost(2.0)

    var player = startCell()
        private set
    var anchor = player
        private set
    val trail = mutableListOf<Int>()
    var direction: Direction? = null
        private set
    var deathReason = ""
        private set
    var deathCell = player
        private set
    var clock = 0.0
        private set
    var remaining = 3.0
        private set
    private var movement = 0.0
    private var nextRun: Game? = null

    val batons = mutableListOf<Baton>()
    val sparks = mutableListOf<Spark>()
    val impacts = ArrayDeque<Impact>()
    private val halfBaton get() = minOf(14.0, (board.width - 4) * 0.25, (board.height - 4) * 0.25)

    init {
        spawnEnemies()
    }

    private fun startCell() = board.index(board.width / 2, board.height - 1)

    private fun spawnEnemies() {
        repeat(if (level >= 10) 2 else 1) { index ->
            val x = if (level < 10) board.width * (0.35 + random.nextDouble() * 0.30)
                else board.width * (if (index == 0) 0.30 else 0.70)
            val y = board.height * (0.18 + random.nextDouble() * 0.10)
            val heading = random.nextDouble() * Math.PI * 2
            batons += Baton(x, y, cos(heading), sin(heading), heading, if (index == 0) 1 else -1, halfBaton)
        }
        val count = (1 + level / 3).coerceAtMost(6)
        repeat(count) { index ->
            sparks += Spark(board.index((index + 1) * board.width / (count + 1), 0),
                if (index % 2 == 0) Direction.LEFT else Direction.RIGHT)
        }
    }

    fun startCountdown() = playCue(Cue.COUNTDOWN)

    fun steer(next: Direction) {
        if (phase != Phase.PLAYING || next == direction) return
        val previous = direction
        if (trail.isNotEmpty() && previous?.rotate(2) == next) return
        direction = next
        if (previous != null) playCue(Cue.TURN)
    }

    fun tick(seconds: Double) {
        clock += seconds
        while (impacts.firstOrNull()?.let { clock - it.time > 0.65 } == true) impacts.removeFirst()

        when (phase) {
            Phase.COUNTDOWN -> {
                val previous = countdown
                remaining -= seconds
                if (remaining <= 0.0) {
                    phase = Phase.PLAYING
                    playCue(Cue.GO)
                } else if (countdown != previous) playCue(Cue.COUNTDOWN)
            }
            Phase.DEATH -> {
                remaining -= seconds
                if (remaining <= 0.0) finishDeath()
            }
            Phase.PLAYING -> playStep(seconds)
            Phase.LEVEL_COMPLETE, Phase.GAME_OVER -> Unit
        }
    }

    private fun playStep(seconds: Double) {
        val next = direction
        if (next != null) {
            movement += 15 * speed * seconds
            while (movement >= 1) {
                movement--
                stepPlayer(next)
                if (phase != Phase.PLAYING || direction == null) break
            }
        }
        if (phase != Phase.PLAYING) return
        for (baton in batons) {
            updateBaton(baton, seconds)
            if (phase != Phase.PLAYING) return
        }
        for ((index, spark) in sparks.withIndex()) {
            spark.movement += (24 + minOf(10, index * 2)) * speed * seconds
            while (spark.movement >= 1) {
                spark.movement--
                stepSpark(spark)
                if (checkSpark(spark)) return
            }
            if (checkSpark(spark)) return
        }
    }

    private fun stepPlayer(next: Direction) {
        val destination = board.step(player, next)
        when (board.cells.getOrNull(destination)) {
            Board.OPEN -> {
                if (trail.isEmpty()) {
                    anchor = player
                    playCue(Cue.LINE_START)
                }
                player = destination
                trail += destination
                board.cells[destination] = Board.TRAIL
                if (sparks.any { it.cell == anchor }) loseLife("A Sparky hit your trail.")
            }
            Board.TRAIL -> loseLife("You crossed your own trail.")
            Board.WALL -> {
                if (trail.isNotEmpty()) {
                    player = destination
                    if (sparks.any { it.cell == destination }) loseLife("A Sparky caught you.")
                    else if (batons.any { touches(it.x, it.y, it.angle, it.radius, Board.TRAIL) }) {
                        loseLife("A Baton hit your trail.")
                    } else completeCut()
                } else if (board.activeWall(destination)) {
                    player = destination
                    anchor = destination
                } else stopPlayer()
            }
            else -> stopPlayer()
        }
    }

    private fun stopPlayer() {
        direction = null
        movement = 0.0
    }

    private fun completeCut() {
        stopPlayer()
        val captured = board.closeTrail(trail, batons.map { board.index(it.x.roundToInt(), it.y.roundToInt()) })
        trail.clear()
        if (!board.activeWall(player)) player = board.nearestWall(player) { cell -> sparks.none { it.cell == cell } }
        anchor = player
        playCue(Cue.LINE_END)
        if (captured == 0) return

        val capturedPercent = captured * 100.0 / board.interiorSize
        score += (10.0 * capturedPercent * capturedPercent).roundToInt()
        for (spark in sparks) {
            if (!board.activeWall(spark.cell)) {
                spark.cell = farWall(spark.cell)
                spark.movement = 0.0
            }
        }
        playCue(Cue.CAPTURE)
        if (percent >= target) {
            bonus = ((percent - target) * 1000).roundToInt().toLong()
            score += bonus
            bonusLife = lives < 3
            if (bonusLife) lives++
            phase = Phase.LEVEL_COMPLETE
            playCue(Cue.LEVEL_COMPLETE)
        }
    }

    private fun loseLife(reason: String) {
        deathReason = reason
        deathCell = player
        lives--
        trail.forEach { board.cells[it] = Board.OPEN }
        trail.clear()
        stopPlayer()
        phase = Phase.DEATH
        remaining = 1.5
        playCue(Cue.DEATH)
    }

    private fun finishDeath() {
        if (lives == 0) {
            phase = Phase.GAME_OVER
            playCue(Cue.GAME_OVER)
            return
        }
        player = board.nearestWall(deathCell) { cell -> sparks.none { distance(cell, it.cell) < 8 } }
        anchor = player
        for (spark in sparks) {
            if (distance(player, spark.cell) < 16) spark.cell = farWall(player)
        }
        for (baton in batons) {
            if (abs(baton.x - player % board.width) + abs(baton.y - player / board.width) < 20) {
                repositionBaton(baton)
            }
        }
        phase = Phase.PLAYING
    }

    private fun distance(a: Int, b: Int) =
        abs(a % board.width - b % board.width) + abs(a / board.width - b / board.width)

    private fun farWall(from: Int): Int =
        board.cells.indices.asSequence().filter(board::activeWall)
            .maxByOrNull { distance(it, from) } ?: from

    private fun repositionBaton(baton: Baton) {
        var bestCell = Board.OUTSIDE
        var bestDistance = -1
        for (cell in board.cells.indices) {
            if (board.cells[cell] != Board.OPEN) continue
            val distance = distance(cell, player)
            if (distance > bestDistance && fits((cell % board.width).toDouble(), (cell / board.width).toDouble(), baton.angle, baton.radius)) {
                bestCell = cell
                bestDistance = distance
            }
        }
        if (bestCell != Board.OUTSIDE) {
            baton.x = (bestCell % board.width).toDouble()
            baton.y = (bestCell / board.width).toDouble()
            baton.ghosts.clear()
        }
    }

    private fun stepSpark(spark: Spark) {
        // Follow the edge with alternating turn preference for the two patrol directions.
        val turns = if (spark.clockwise) CLOCKWISE_TURNS else COUNTERCLOCKWISE_TURNS
        for (turn in turns) {
            val next = spark.heading.rotate(turn)
            val destination = board.step(spark.cell, next)
            if (board.activeWall(destination)) {
                spark.cell = destination
                spark.heading = next
                return
            }
        }
    }

    private fun checkSpark(spark: Spark): Boolean {
        if (spark.cell == player) loseLife("A Sparky caught you.")
        else if (trail.isNotEmpty() && spark.cell == anchor) loseLife("A Sparky hit your trail.")
        return phase == Phase.DEATH
    }

    private fun updateBaton(baton: Baton, seconds: Double) {
        if (clock >= baton.nextGhost) {
            baton.nextGhost = clock + 0.2
            baton.ghosts.addLast(Pose(baton.x, baton.y, baton.angle, baton.radius, clock))
            while (baton.ghosts.firstOrNull()?.let { clock - it.time >= 1.0 } == true) baton.ghosts.removeFirst()
        }
        val stride = minOf(32.0, 14 * speed) * seconds
        val spin = baton.spin * 2 * seconds
        val rotated = baton.angle + spin
        val x = baton.x + baton.vx * stride
        val y = baton.y + baton.vy * stride
        if (fits(x, y, rotated, baton.radius)) {
            baton.x = x
            baton.y = y
            baton.angle = rotated
        } else {
            // Reflect each blocked component separately. Rotation can continue along a wall if it fits.
            bounce(baton, x, y, rotated, stride)
        }
        if (trail.isNotEmpty() && touches(baton.x, baton.y, baton.angle, baton.radius, Board.TRAIL)) {
            loseLife("A Baton hit your trail.")
        }
    }

    private fun bounce(baton: Baton, x: Double, y: Double, rotated: Double, stride: Double) {
        var impact = !fits(x, baton.y, baton.angle, baton.radius)
        if (impact) baton.vx = -baton.vx
        if (!fits(baton.x, y, baton.angle, baton.radius)) {
            baton.vy = -baton.vy
            impact = true
        }
        if (fits(baton.x, baton.y, rotated, baton.radius)) baton.angle = rotated
        else baton.spin = -baton.spin

        val backX = baton.x + baton.vx * stride
        val backY = baton.y + baton.vy * stride
        if (fits(backX, backY, baton.angle, baton.radius)) {
            baton.x = backX
            baton.y = backY
        } else {
            // Let a Baton escape a pocket that is narrower than its full length.
            val angle = random.nextDouble() * Math.PI * 2
            baton.vx = cos(angle)
            baton.vy = sin(angle)
            baton.radius = (baton.radius - 0.12).coerceAtLeast(1.0)
        }
        if (baton.radius < halfBaton && fits(baton.x, baton.y, baton.angle, baton.radius + 0.04)) {
            baton.radius = (baton.radius + 0.04).coerceAtMost(halfBaton)
        }
        if (impact && clock >= baton.nextImpact) {
            baton.nextImpact = clock + 0.12
            val side = if (baton.vx * cos(baton.angle) + baton.vy * sin(baton.angle) > 0) -1 else 1
            impacts.addLast(Impact(baton.x + cos(baton.angle) * baton.radius * side,
                baton.y + sin(baton.angle) * baton.radius * side, clock, random.nextInt()))
            playCue(Cue.WALL_HIT)
        }
    }

    private fun fits(x: Double, y: Double, angle: Double, radius: Double) =
        !scan(x, y, angle, radius) { cell -> cell == Board.OUTSIDE || board.cells[cell] >= Board.WALL }

    private fun touches(x: Double, y: Double, angle: Double, radius: Double, kind: Int) =
        scan(x, y, angle, radius) { cell -> board.cells.getOrNull(cell) == kind }

    private inline fun scan(x: Double, y: Double, angle: Double, radius: Double, predicate: (Int) -> Boolean): Boolean {
        val samples = ceil(radius * 4).toInt()
        val dx = cos(angle)
        val dy = sin(angle)
        for (step in 0..samples) {
            val offset = radius * (2.0 * step / samples - 1.0)
            if (predicate(board.index((x + dx * offset).roundToInt(), (y + dy * offset).roundToInt()))) return true
        }
        return false
    }

    fun nextLevel(): Game {
        check(phase == Phase.LEVEL_COMPLETE)
        nextRun?.let { return it }
        return Game(Board(board.width, board.height), random, playCue).also {
            it.level = level + 1
            it.score = score
            it.lives = lives
            it.batons.clear()
            it.sparks.clear()
            it.spawnEnemies()
            nextRun = it
        }
    }

    fun restore(snapshot: RunSnapshot) {
        board.restore(snapshot.cells, snapshot.pattern)
        require(snapshot.level in 1 until Int.MAX_VALUE && snapshot.lives in 1..3 && snapshot.score >= 0)
        require(snapshot.player in board.cells.indices && board.activeWall(snapshot.player))
        require(snapshot.batons.size == if (snapshot.level >= 10) 2 else 1)
        require(snapshot.sparks.size == (1 + snapshot.level / 3).coerceAtMost(6))
        require(snapshot.sparks.all { board.activeWall(it.cell) })
        require(snapshot.batons.all {
            it.x.isFinite() && it.y.isFinite() && it.angle.isFinite() && it.vx.isFinite() && it.vy.isFinite() &&
                it.radius in 1.0..halfBaton && board.index(it.x.roundToInt(), it.y.roundToInt()) in board.cells.indices &&
                board.cells[board.index(it.x.roundToInt(), it.y.roundToInt())] == Board.OPEN
        })
        level = snapshot.level
        lives = snapshot.lives
        score = snapshot.score
        phase = Phase.COUNTDOWN
        player = snapshot.player
        anchor = player
        batons.clear()
        batons.addAll(snapshot.batons)
        sparks.clear()
        sparks.addAll(snapshot.sparks)
    }

    fun snapshot(): RunSnapshot? {
        if (lives == 0 || phase == Phase.GAME_OVER) return null
        val checkpoint = when (phase) {
            Phase.LEVEL_COMPLETE -> return nextLevel().snapshot()
            Phase.DEATH -> board.nearestWall(deathCell) { cell -> sparks.none { distance(cell, it.cell) < 8 } }
            else -> anchor
        }
        return RunSnapshot(level, lives, score, checkpoint, board.nextPattern,
            ByteArray(board.size) { if (board.cells[it] == Board.TRAIL) 0 else board.cells[it].toByte() },
            batons, sparks)
    }

    companion object {
        private val CLOCKWISE_TURNS = intArrayOf(1, 0, -1, 2)
        private val COUNTERCLOCKWISE_TURNS = intArrayOf(-1, 0, 1, 2)
    }
}

internal data class Pose(val x: Double, val y: Double, val angle: Double, val radius: Double, val time: Double)
internal data class Impact(val x: Double, val y: Double, val time: Double, val seed: Int)

internal class Baton(
    var x: Double, var y: Double, var vx: Double, var vy: Double, var angle: Double, var spin: Int, var radius: Double
) {
    val ghosts = ArrayDeque<Pose>()
    var nextGhost = 0.0
    var nextImpact = 0.0
}

internal class Spark(var cell: Int, var heading: Direction, val clockwise: Boolean = heading == Direction.LEFT) {
    var movement = 0.0
}

internal data class RunSnapshot(
    val level: Int, val lives: Int, val score: Long, val player: Int, val pattern: Int,
    val cells: ByteArray, val batons: List<Baton>, val sparks: List<Spark>
)
