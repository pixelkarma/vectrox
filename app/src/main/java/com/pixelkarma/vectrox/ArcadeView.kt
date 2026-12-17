package com.pixelkarma.vectrox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val ARCADE_RED = Color.rgb(141, 1, 12)
internal val ARCADE_GOLD = Color.rgb(229, 185, 85)
internal val ARCADE_BLACK = Color.rgb(17, 17, 17)

internal class ArcadeView(context: Context, private val steer: (Direction) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val threshold = maxOf(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), 10 * density)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = resources.getFont(R.font.pixeloid_bold) }
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val field = RectF()
    private val heart = Path()
    private val trailPath = Path()
    private var pixelMap: Bitmap? = null
    private var paintedBoard: Board? = null
    private var paintedRevision = -1
    private var touchX = 0f
    private var touchY = 0f
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var unit = 1f
    var game: Game? = null
    var topInset = 0
    var bottomInset = 0
    var acceptsSwipes = false
    val hudBottom get() = topInset + 31 * density

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val run = game
        if (run == null) {
            canvas.drawColor(ARCADE_RED)
            return
        }
        canvas.drawColor(ARCADE_BLACK)
        field.set(0f, hudBottom, width.toFloat(), (height - bottomInset).toFloat())
        if (field.height() <= 0) return
        cellWidth = field.width() / run.board.width
        cellHeight = field.height() / run.board.height
        unit = minOf(cellWidth, cellHeight)
        drawHud(canvas, run)
        drawBoard(canvas, run.board)
        canvas.save()
        canvas.clipRect(field)
        drawTrail(canvas, run)
        for (baton in run.batons) {
            for (ghost in baton.ghosts) {
                val strength = (1.0 - (run.clock - ghost.time)).coerceIn(0.0, 1.0)
                drawBaton(canvas, ghost.x, ghost.y, ghost.angle, ghost.radius, (strength * 105).toInt())
            }
            drawBaton(canvas, baton.x, baton.y, baton.angle, baton.radius, 255)
        }
        for (impact in run.impacts) drawImpact(canvas, impact, run.clock)
        for ((i, spark) in run.sparks.withIndex()) drawSpark(canvas, run, spark, i)
        if (run.phase == Phase.DEATH || run.phase == Phase.GAME_OVER) {
            drawDeath(canvas, run)
        } else {
            drawPlayer(canvas, run)
        }
        canvas.restore()
    }

    private fun drawHud(canvas: Canvas, run: Game) {
        val size = minOf(width * 0.041f, 20 * density)
        letters.textSize = size
        letters.color = Color.WHITE
        letters.textAlign = Paint.Align.LEFT
        val middle = topInset + 15.5f * density
        val baseline = middle - (letters.ascent() + letters.descent()) / 2
        canvas.drawText(run.score.toString(), 10 * density, baseline, letters)
        for (index in 0 until run.lives) {
            val x = width * 0.45f + size * 1.28f * index
            drawHeart(canvas, x, middle, size * 0.82f)
        }
        letters.color = if (run.percent >= run.target) Color.rgb(0, 255, 102) else Color.WHITE
        letters.textAlign = Paint.Align.RIGHT
        canvas.drawText("${run.percent.toInt()}/${run.target}%", width * 0.83f, baseline, letters)
    }

    private fun drawHeart(canvas: Canvas, x: Float, y: Float, size: Float) {
        val p = size / 8f
        val left = x - size / 2
        val top = y - size / 2
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(p, p)
        heart.reset()
        heart.moveTo(0f, 2f)
        heart.lineTo(1f, 2f)
        heart.lineTo(1f, 1f)
        heart.lineTo(3f, 1f)
        heart.lineTo(3f, 2f)
        heart.lineTo(5f, 2f)
        heart.lineTo(5f, 1f)
        heart.lineTo(7f, 1f)
        heart.lineTo(7f, 2f)
        heart.lineTo(8f, 2f)
        heart.lineTo(8f, 5f)
        heart.lineTo(7f, 5f)
        heart.lineTo(7f, 6f)
        heart.lineTo(6f, 6f)
        heart.lineTo(6f, 7f)
        heart.lineTo(5f, 7f)
        heart.lineTo(5f, 8f)
        heart.lineTo(3f, 8f)
        heart.lineTo(3f, 7f)
        heart.lineTo(2f, 7f)
        heart.lineTo(2f, 6f)
        heart.lineTo(1f, 6f)
        heart.lineTo(1f, 5f)
        heart.lineTo(0f, 5f)
        heart.close()
        paint.color = Color.rgb(255, 68, 68)
        canvas.drawPath(heart, paint)
        canvas.restore()
    }

    private fun drawBoard(canvas: Canvas, board: Board) {
        if (paintedBoard !== board || paintedRevision != board.revision) {
            val bitmap = pixelMap?.takeIf { it.width == board.width && it.height == board.height }
                ?: Bitmap.createBitmap(board.width, board.height, Bitmap.Config.ARGB_8888)
            val data = IntArray(board.size) { cell ->
                val value = board.cells[cell]
                when {
                    value < Board.WALL -> ARCADE_RED
                    value == Board.WALL -> ARCADE_GOLD
                    else -> pattern(value - Board.FIRST_PATTERN, cell % board.width, cell / board.width)
                }
            }
            bitmap.setPixels(data, 0, board.width, 0, 0, board.width, board.height)
            pixelMap = bitmap
            paintedBoard = board
            paintedRevision = board.revision
        }
        pixelMap?.let { canvas.drawBitmap(it, null, field, pixels) }
    }

    private fun pattern(id: Int, x: Int, y: Int): Int {
        val bright = when (id % 8) {
            0 -> x % 5 == 0 || y % 5 == 0
            1 -> (x / 4 + y / 4) % 2 == 0
            2 -> (x + 2 * y) % 7 < 3
            3 -> y % 4 == 0
            4 -> (x * x + y * y) % 13 < 6
            5 -> (x xor y) % 5 < 2
            6 -> (x + y) % 4 == 0
            else -> (x + y) % 6 < 3
        }
        val color = PALETTE[id % PALETTE.size]
        if (bright) return color
        return Color.rgb(Color.red(color) * 38 / 100, Color.green(color) * 38 / 100, Color.blue(color) * 38 / 100)
    }

    private fun screenX(x: Double) = ((x + 0.5) * cellWidth).toFloat()
    private fun screenY(y: Double) = (field.top + (y + 0.5) * cellHeight).toFloat()
    private fun cellX(run: Game, cell: Int) = screenX((cell % run.board.width).toDouble())
    private fun cellY(run: Game, cell: Int) = screenY((cell / run.board.width).toDouble())

    private fun drawTrail(canvas: Canvas, run: Game) {
        if (run.trail.isEmpty()) return
        trailPath.reset()
        trailPath.moveTo(cellX(run, run.anchor), cellY(run, run.anchor))
        for (cell in run.trail) trailPath.lineTo(cellX(run, cell), cellY(run, cell))
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.SQUARE
        for (ring in 4 downTo 0) {
            paint.color = withAlpha(Color.WHITE, if (ring == 0) 255 else 34 - ring * 5)
            paint.strokeWidth = unit * (0.77f + ring * 0.72f)
            canvas.drawPath(trailPath, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawBaton(canvas: Canvas, x: Double, y: Double, angle: Double, radius: Double, opacity: Int) {
        val dx = cos(angle) * radius
        val dy = sin(angle) * radius
        val x1 = screenX(x - dx)
        val y1 = screenY(y - dy)
        val x2 = screenX(x + dx)
        val y2 = screenY(y + dy)
        paint.strokeCap = Paint.Cap.ROUND
        for (ring in 4 downTo 0) {
            paint.strokeWidth = unit * (1.05f + ring * 1.20f)
            paint.color = withAlpha(Color.WHITE, if (ring == 0) opacity else opacity / (8 + ring * 4))
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
    }

    private fun drawPlayer(canvas: Canvas, run: Game) {
        val pulse = (0.5 + 0.5 * sin(run.clock * 6)).toFloat()
        val x = cellX(run, run.player)
        val y = cellY(run, run.player)
        glowSquare(canvas, x, y, unit * 6.2f, Color.WHITE, (70 + pulse * 110).toInt())
        glowSquare(canvas, x, y, unit * 2.4f, Color.WHITE, 255)
    }

    private fun drawSpark(canvas: Canvas, run: Game, spark: Spark, index: Int) {
        val x = cellX(run, spark.cell)
        val y = cellY(run, spark.cell)
        for (i in 0..5) {
            val t = (run.clock * 8 + i / 6.0 + index * 0.7) % 1.0
            val travel = unit * t.toFloat() * 6
            val side = sin(i * 2.4 + run.clock * 4).toFloat() * travel
            glowSquare(canvas, x - spark.heading.dx * travel + spark.heading.dy * side,
                y - spark.heading.dy * travel + spark.heading.dx * side, unit * (1f - t.toFloat() * 0.55f),
                ARCADE_GOLD, ((1 - t) * 180).toInt())
        }
        canvas.save()
        canvas.rotate((run.clock * 420 + index * 40).toFloat(), x, y)
        val arm = unit * 2.25f
        paint.strokeCap = Paint.Cap.ROUND
        for (ring in 3 downTo 0) {
            paint.strokeWidth = unit * (0.75f + ring * 0.90f)
            paint.color = withAlpha(ARCADE_GOLD, if (ring == 0) 255 else 35 - ring * 7)
            canvas.drawLine(x - arm, y - arm, x + arm, y + arm, paint)
            canvas.drawLine(x - arm, y + arm, x + arm, y - arm, paint)
        }
        glowSquare(canvas, x, y, unit * 0.9f, Color.WHITE, 255)
        canvas.restore()
    }

    private fun drawImpact(canvas: Canvas, impact: Impact, time: Double) {
        val age = ((time - impact.time) / 0.42).coerceIn(0.0, 1.0)
        if (age >= 1.0) return
        val x = screenX(impact.x)
        val y = screenY(impact.y)
        for (i in 0..8) {
            val angle = (impact.seed % 360) * PI / 180 + i * 2.399
            val radius = unit * (3 + i % 4) * sqrt(age)
            glowSquare(canvas, x + (cos(angle) * radius).toFloat(), y + (sin(angle) * radius).toFloat(),
                unit * 0.65f, ARCADE_GOLD, ((1 - age) * 220).toInt())
        }
    }

    private fun drawDeath(canvas: Canvas, run: Game) {
        if (run.phase != Phase.DEATH) return
        val fraction = (1.5 - run.remaining) / 1.5
        val x = cellX(run, run.deathCell)
        val y = cellY(run, run.deathCell)
        for (i in 0..25) {
            val angle = i * 2.399
            val radius = unit * (7 + i % 9) * sqrt(fraction)
            val size = unit * (1.3 - fraction).toFloat()
            val color = if (i % 3 == 0) Color.CYAN else Color.WHITE
            glowSquare(canvas, x + (cos(angle) * radius).toFloat(), y + (sin(angle) * radius).toFloat(),
                size, color, ((1 - fraction) * 240).toInt())
        }
    }

    private fun glowSquare(canvas: Canvas, x: Float, y: Float, size: Float, color: Int, opacity: Int) {
        for (ring in 4 downTo 0) {
            val radius = unit * ring * 0.70f + size / 2
            paint.color = withAlpha(color, if (ring == 0) opacity else opacity / (8 + ring * 6))
            canvas.drawRect(x - radius, y - radius, x + radius, y + radius, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!acceptsSwipes) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0)
                touchX = event.x
                touchY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index != -1) readGesture(event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_UP -> {
                if (pointer != MotionEvent.INVALID_POINTER_ID) readGesture(event.x, event.y)
                pointer = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.getPointerId(event.actionIndex) == pointer) {
                    pointer = MotionEvent.INVALID_POINTER_ID
                }
            }
        }
        return true
    }

    private fun readGesture(x: Float, y: Float) {
        val dx = x - touchX
        val dy = y - touchY
        if (abs(dx) < threshold && abs(dy) < threshold) return
        steer(if (abs(dx) > abs(dy)) {
            if (dx > 0) Direction.RIGHT else Direction.LEFT
        } else if (dy > 0) Direction.DOWN else Direction.UP)
        touchX = x
        touchY = y
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    companion object {
        private val PALETTE = intArrayOf(0xFF28DCB4.toInt(), 0xFFDC7814.toInt(), 0xFF7828DC.toInt(),
            0xFFDCDC28.toInt(), 0xFF28DC78.toInt(), 0xFFDC28DC.toInt(), 0xFF2878DC.toInt(),
            0xFFDC5050.toInt(), 0xFF50DC50.toInt(), 0xFF5050DC.toInt(), 0xFFDCA028.toInt(), 0xFFDC2850.toInt())
    }
}
