package com.pixelkarma.vectrox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.max
import kotlin.math.sin

@Suppress("DEPRECATION")
internal class CrtOverlay(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val scanlines = Paint().apply { color = Color.BLACK }
    private val static = resources.openRawResource(R.raw.tv_static).use(Movie::decodeStream)
    private val tile = Bitmap.createBitmap(250, 250, Bitmap.Config.ARGB_8888)
    private val tileCanvas = Canvas(tile)
    private val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
        setLocalMatrix(Matrix().apply { setScale(2 * density, 2 * density) })
    }
    private val noise = Paint().apply {
        this.shader = this@CrtOverlay.shader
        alpha = 38
        blendMode = BlendMode.OVERLAY
    }
    private var lastFrame = -1L
    var animationActive = false
        set(value) {
            field = value
            invalidate()
        }
    var scanlinesOn = true
        set(value) {
            field = value
            invalidate()
        }
    var staticOn = true
        set(value) {
            field = value
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        tileCanvas.scale(0.5f, 0.5f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (scanlinesOn && height > 0) {
            val lineHeight = 2 * density
            val sweep = (now * 0.30 * density) % height
            var y = 0f
            var line = 0
            while (y < height) {
                val behind = (sweep - y + height) % height
                val brightness = max(0.0, 1.0 - behind / (60 * density))
                scanlines.alpha = ((1 - brightness) * 32 + 4 * sin(now * 0.0126 + line * 2.399))
                    .toInt().coerceIn(0, 255)
                canvas.drawRect(0f, y, width.toFloat(), y + lineHeight, scanlines)
                line++
                y += 2 * lineHeight
            }
        }
        if (staticOn && static != null) {
            val frame = now / 55
            if (frame != lastFrame) {
                static.setTime((frame * 55 % static.duration().coerceAtLeast(1)).toInt())
                tile.eraseColor(Color.GRAY)
                static.draw(tileCanvas, 0f, 0f)
                lastFrame = frame
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), noise)
        }
        if (animationActive && (scanlinesOn || staticOn)) postInvalidateOnAnimation()
    }
}
