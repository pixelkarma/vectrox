package com.pixelkarma.vectrox

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTest {
    @Test fun cutClaimsOnlySpaceWithoutABaton() {
        val board = Board(9, 7)
        val trail = (1..5).map { board.index(3, it) }
        trail.forEach { board.cells[it] = Board.TRAIL }

        assertEquals(10, board.closeTrail(trail, listOf(board.index(6, 2))))
        assertEquals(10, board.claimed)
        assertEquals(Board.WALL, board.cells[board.index(3, 3)])
        assertEquals(Board.OPEN, board.cells[board.index(5, 3)])
        assertEquals(Board.FIRST_PATTERN, board.cells[board.index(2, 3)])
    }

    @Test fun cutBetweenTwoBatonsRollsBackItsTrail() {
        val board = Board(9, 7)
        val trail = (1..5).map { board.index(3, it) }
        trail.forEach { board.cells[it] = Board.TRAIL }

        assertEquals(0, board.closeTrail(trail, listOf(board.index(1, 2), board.index(6, 2))))
        assertTrue(trail.all { board.cells[it] == Board.OPEN })
        assertEquals(0, board.claimed)
    }

    @Test fun swipesCloseACutThroughTheNormalGameLoop() {
        val game = quietGame()
        game.steer(Direction.UP)
        advance(game, 0.5)
        assertEquals(7, game.trail.size)
        game.steer(Direction.RIGHT)
        advance(game, 3.0)
        assertTrue(game.trail.isEmpty())
        assertEquals(6 * 37, game.board.claimed)
        assertEquals(38L, game.score)
        assertEquals(3, game.lives)
    }

    @Test fun completingLevelAwardsScoreAndCreatesNextLevelCheckpoint() {
        val initial = quietGame()
        val checkpoint = requireNotNull(initial.snapshot()).copy(
            player = initial.board.index(0, 95),
            sparks = listOf(Spark(initial.board.index(2, 0), Direction.RIGHT))
        )
        val game = Game(random = Random(43)).apply { restore(checkpoint) }
        advance(game, 3.1)
        game.steer(Direction.RIGHT)
        advance(game, 5.3)

        assertEquals(Phase.LEVEL_COMPLETE, game.phase)
        assertTrue(game.percent >= 50)
        assertTrue(game.bonus > 0)
        val saved = requireNotNull(game.snapshot())
        val resumed = Game(random = Random(43)).apply { restore(saved) }
        assertEquals(2, resumed.level)
        assertEquals(52, resumed.target)
        assertEquals(game.score, resumed.score)
        assertEquals(0, resumed.board.claimed)
        assertEquals(Phase.COUNTDOWN, resumed.phase)
        assertEquals(resumed.batons.single().x, game.nextLevel().batons.single().x, 0.0)
        assertEquals(resumed.batons.single().y, game.nextLevel().batons.single().y, 0.0)
    }

    @Test fun aBatonHittingALiveTrailCostsALife() {
        val game = quietGame()
        game.steer(Direction.UP)
        advance(game, 0.5)
        game.batons.single().apply {
            x = game.player % game.board.width.toDouble()
            y = 144.0
            angle = 0.0
        }
        advance(game, 0.04)
        assertEquals(Phase.DEATH, game.phase)
        assertEquals(2, game.lives)
        assertTrue(game.trail.isEmpty())
        assertFalse(game.board.cells.contains(Board.TRAIL))
        advance(game, 1.6)
        assertEquals(Phase.PLAYING, game.phase)
        assertTrue(game.board.activeWall(game.player))
    }

    @Test fun sparkyCanCrossTheTrailAnchorWithoutCostingALife() {
        val game = quietGame()
        val spark = game.sparks.single()
        game.steer(Direction.UP)
        advance(game, 0.25)
        spark.cell = game.anchor - 1
        spark.heading = Direction.RIGHT
        spark.movement = 0.9
        game.tick(1.0 / 120)

        assertEquals(game.anchor, spark.cell)
        assertEquals(Phase.PLAYING, game.phase)
        assertEquals(3, game.lives)
        assertTrue(game.trail.isNotEmpty())
    }

    @Test fun aSparkyHittingThePlayerCostsALife() {
        val game = quietGame()
        game.sparks.single().apply {
            cell = game.player - 1
            heading = Direction.RIGHT
            movement = 0.9
        }
        game.tick(1.0 / 120)

        assertEquals(Phase.DEATH, game.phase)
        assertEquals(2, game.lives)
    }

    @Test fun walkingIntoASparkyCostsALifeEvenIfItWouldMoveOnTheSameTick() {
        val game = quietGame()
        game.steer(Direction.RIGHT)
        advance(game, 7.0 / 120)
        game.sparks.single().apply {
            cell = game.player + 1
            heading = Direction.RIGHT
            movement = 0.9
        }
        game.tick(1.0 / 120)

        assertEquals(Phase.DEATH, game.phase)
        assertEquals(2, game.lives)
    }

    @Test fun sparkyCanPatrolAroundCorners() {
        val patrol = Game(random = Random(20))
        advance(patrol, 5.1)
        val patroller = patrol.sparks.single()
        assertEquals(0, patroller.cell % patrol.board.width)
        assertTrue(patroller.cell / patrol.board.width > 0)
    }

    @Test fun resumingAnActiveCutRestoresItsSafeAnchor() {
        val game = quietGame()
        game.steer(Direction.UP)
        advance(game, 0.5)
        val snapshot = requireNotNull(game.snapshot())
        val restored = Game(random = Random(17)).apply { restore(snapshot) }

        assertEquals(game.anchor, restored.player)
        assertTrue(restored.board.activeWall(restored.player))
        assertFalse(restored.board.cells.contains(Board.TRAIL))
        assertEquals(Phase.COUNTDOWN, restored.phase)
    }

    private fun quietGame() = Game(random = Random(42)).apply {
        batons.single().apply {
            x = 25.0
            y = 113.0
            vx = 0.0
            vy = 0.0
            radius = 1.0
        }
        advance(this, 3.1)
    }

    private fun advance(game: Game, seconds: Double) {
        repeat((seconds * 120).toInt()) { game.tick(1.0 / 120) }
    }
}
