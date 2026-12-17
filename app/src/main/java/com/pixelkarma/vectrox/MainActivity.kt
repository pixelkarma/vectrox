package com.pixelkarma.vectrox

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher

class MainActivity : Activity() {
    private enum class Screen { MENU, GAME, PAUSE, SETTINGS, HELP }

    private lateinit var preferences: SharedPreferences
    private lateinit var store: RunStore
    private lateinit var audio: GameAudio
    private lateinit var root: FrameLayout
    private lateinit var arcade: ArcadeView
    private lateinit var crt: CrtOverlay
    private lateinit var controls: FrameLayout
    private lateinit var pause: Button
    private var screen = Screen.MENU
    private var returnScreen = Screen.MENU
    private var game: Game? = null
    private var loadedFromDisk = false
    private var active = false
    private var highScore = 0L
    private var newRecord = false
    private var saveTime = 0.0
    private var displayState: Phase? = null
    private var displayCount = -1
    private var frameTime = 0L
    private var frameBalance = 0.0
    private var top = 0
    private var bottom = 0
    private var left = 0
    private var right = 0

    private val frame = Choreographer.FrameCallback(::onFrame)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        preferences = getSharedPreferences("arcade", MODE_PRIVATE)
        store = RunStore(this)
        audio = GameAudio(this).apply { enabled = preferences.getBoolean(SOUND, true) }
        highScore = preferences.getLong("high_score", 0)
        newGame().takeIf(store::read)?.let {
            game = it
            loadedFromDisk = true
        }

        root = FrameLayout(this)
        arcade = ArcadeView(this) { game?.steer(it) }
        crt = CrtOverlay(this).apply {
            scanlinesOn = preferences.getBoolean(SCANLINES, true)
            staticOn = preferences.getBoolean(STATIC, true)
        }
        controls = FrameLayout(this)
        pause = button("Ⅱ") { this.pauseGame() }.apply {
            contentDescription = "Pause"
            textSize = 17f
            gravity = Gravity.CENTER
            minWidth = 0
            minHeight = 0
            minimumHeight = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
        }
        root.addView(arcade, match())
        root.addView(controls, match())
        root.addView(pause, FrameLayout.LayoutParams(dp(52), dp(48), Gravity.TOP or Gravity.RIGHT))
        root.addView(crt, match())
        root.setOnApplyWindowInsetsListener { _, insets ->
            val previous = listOf(top, bottom, left, right)
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = safe.top
                bottom = safe.bottom
                left = safe.left
                right = safe.right
            } else {
                @Suppress("DEPRECATION")
                insets.run {
                    top = systemWindowInsetTop
                    bottom = systemWindowInsetBottom
                    left = systemWindowInsetLeft
                    right = systemWindowInsetRight
                }
            }
            if (previous != listOf(top, bottom, left, right)) {
                arcade.topInset = top
                arcade.bottomInset = bottom
                arcade.layoutParams = match().apply { leftMargin = left; rightMargin = right }
                pause.layoutParams = FrameLayout.LayoutParams(dp(52), dp(48), Gravity.TOP or Gravity.RIGHT).apply {
                    topMargin = (top - dp(8)).coerceAtLeast(0)
                    rightMargin = right + dp(8)
                }
                refresh()
            }
            insets
        }
        setContentView(root)
        window.setDecorFitsSystemWindowsCompat()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (!navigateBack()) finish()
            }
        }
        refresh()
    }

    private fun android.view.Window.setDecorFitsSystemWindowsCompat() {
        if (Build.VERSION.SDK_INT >= 30) {
            setDecorFitsSystemWindows(false)
            decorView.windowInsetsController?.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        } else {
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        @Suppress("DEPRECATION")
        statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        navigationBarColor = Color.TRANSPARENT
        isNavigationBarContrastEnforced = false
        isStatusBarContrastEnforced = false
    }

    override fun onResume() {
        super.onResume()
        active = true
        crt.animationActive = true
        frameTime = 0
        Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onPause() {
        super.onPause()
        active = false
        Choreographer.getInstance().removeFrameCallback(frame)
        crt.animationActive = false
        audio.suspend()
        pauseGame()
    }

    override fun onDestroy() {
        audio.release()
        super.onDestroy()
    }

    @Deprecated("Used below Android 13")
    override fun onBackPressed() {
        if (!navigateBack()) super.onBackPressed()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (screen == Screen.GAME && game?.phase == Phase.PLAYING) {
            val direction = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> Direction.UP
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> Direction.RIGHT
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> Direction.DOWN
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> Direction.LEFT
                else -> null
            }
            if (direction != null) {
                game?.steer(direction)
                return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_P) {
            if (event.repeatCount == 0) navigateBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun navigateBack(): Boolean {
        when (screen) {
            Screen.MENU -> return false
            Screen.GAME -> pauseGame()
            Screen.PAUSE -> resumeGame()
            Screen.HELP, Screen.SETTINGS -> show(returnScreen)
        }
        return true
    }

    private fun onFrame(time: Long) {
        if (!active) return
        val run = game
        if (run != null && screen == Screen.GAME) {
            if (frameTime != 0L) frameBalance += ((time - frameTime) / 1e9).coerceAtMost(0.10)
            while (frameBalance >= GAME_STEP) {
                run.tick(GAME_STEP)
                frameBalance -= GAME_STEP
            }
            if (run.phase != displayState) {
                when (run.phase) {
                    Phase.DEATH -> saveRun()
                    Phase.LEVEL_COMPLETE -> {
                        newRecord = run.score > highScore
                        if (newRecord) {
                            highScore = run.score
                            preferences.edit().putLong("high_score", highScore).apply()
                        }
                        saveRun()
                    }
                    Phase.GAME_OVER -> store.clear()
                    Phase.COUNTDOWN, Phase.PLAYING -> Unit
                }
                refresh()
            } else if (run.phase == Phase.COUNTDOWN && run.countdown != displayCount) refresh()
            if (run.phase == Phase.PLAYING && run.clock - saveTime >= 10) {
                saveRun()
                saveTime = run.clock
            }
            audio.moving(run.phase == Phase.PLAYING && run.trail.isNotEmpty() && run.direction != null)
            arcade.invalidate()
        }
        frameTime = time
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun newGame() = Game(playCue = ::playCue)

    private fun begin(run: Game) {
        game = run
        loadedFromDisk = false
        newRecord = false
        saveTime = 0.0
        show(Screen.GAME)
        saveRun()
        run.startCountdown()
    }

    private fun pauseGame() {
        if (screen != Screen.GAME) return
        when (game?.phase) {
            Phase.GAME_OVER -> finishRun()
            Phase.LEVEL_COMPLETE -> {
                saveRun()
                if (active) show(Screen.PAUSE)
            }
            else -> {
                saveRun()
                show(Screen.PAUSE)
            }
        }
    }

    private fun resumeGame() {
        val run = game ?: return
        val needsCountdown = loadedFromDisk || run.phase == Phase.COUNTDOWN
        loadedFromDisk = false
        show(Screen.GAME)
        if (needsCountdown) run.startCountdown()
    }

    private fun saveRun() {
        val checkpoint = game?.snapshot()
        if (checkpoint != null) store.write(checkpoint) else store.clear()
    }

    private fun finishRun() {
        game = null
        store.clear()
        show(Screen.MENU)
    }

    private fun requestNewGame() {
        if (game == null || game?.phase == Phase.GAME_OVER) {
            begin(newGame())
        } else {
            AlertDialog.Builder(this).setTitle("Start a new game?")
                .setMessage("Your current run will be replaced.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("New game") { _, _ -> begin(newGame()) }
                .show()
        }
    }

    private fun playCue(cue: Cue) {
        audio.play(cue)
        if (!preferences.getBoolean(VIBRATION, true)) return
        val feedback = when (cue) {
            Cue.WALL_HIT, Cue.TURN, Cue.LINE_START -> HapticFeedbackConstants.CLOCK_TICK
            Cue.CAPTURE, Cue.LEVEL_COMPLETE, Cue.DEATH -> HapticFeedbackConstants.LONG_PRESS
            else -> return
        }
        arcade.performHapticFeedback(feedback)
    }

    private fun show(next: Screen) {
        screen = next
        frameTime = 0
        frameBalance = 0.0
        if (next != Screen.GAME) audio.moving(false)
        refresh()
    }

    private fun refresh() {
        val run = game
        displayState = run?.phase
        displayCount = run?.countdown ?: -1
        val inGame = screen == Screen.GAME
        val overBoard = inGame || screen == Screen.PAUSE || returnScreen == Screen.PAUSE &&
            (screen == Screen.SETTINGS || screen == Screen.HELP)
        arcade.game = run.takeIf { overBoard }
        arcade.acceptsSwipes = inGame && run?.phase == Phase.PLAYING
        arcade.invalidate()
        pause.visibility = if (arcade.acceptsSwipes) View.VISIBLE else View.GONE
        controls.removeAllViews()
        controls.setBackgroundColor(if (overBoard && !inGame) 0xD98D010C.toInt() else Color.TRANSPARENT)
        when (screen) {
            Screen.MENU, Screen.PAUSE -> renderMenu()
            Screen.SETTINGS -> renderSettings()
            Screen.HELP -> renderHelp()
            Screen.GAME -> run?.let(::renderGameOverlay)
        }
    }

    private fun renderMenu() {
        panel(Gravity.TOP, dp(52)) {
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.vectrox_logo)
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Vectrox"
                elevation = dp(8).toFloat()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))
            space(30)
            addView(label("HIGH SCORE", 15f, ARCADE_GOLD))
            addView(label(highScore.toString(), 30f))
            space(30)
            if (game != null) addView(button("CONTINUE", ::resumeGame))
            addView(button("NEW GAME", ::requestNewGame))
            addView(button("HOW TO PLAY") { openPanel(Screen.HELP) })
            addView(button("SETTINGS") { openPanel(Screen.SETTINGS) })
        }
    }

    private fun openPanel(next: Screen) {
        returnScreen = screen
        show(next)
    }

    private fun renderSettings() {
        panel {
            addView(label("SETTINGS", 33f, ARCADE_GOLD))
            space(24)
            for ((name, key) in listOf("SOUND" to SOUND, "VIBRATION" to VIBRATION, "CRT" to SCANLINES, "TV STATIC" to STATIC)) {
                fun settingText() = "$name    " + if (preferences.getBoolean(key, true)) "ON" else "OFF"
                val toggle = Button(this@MainActivity)
                styleButton(toggle, settingText())
                toggle.setOnClickListener {
                    val value = !preferences.getBoolean(key, true)
                    preferences.edit().putBoolean(key, value).apply()
                    when (key) {
                        SOUND -> audio.enabled = value
                        SCANLINES -> crt.scanlinesOn = value
                        STATIC -> crt.staticOn = value
                    }
                    toggle.text = settingText()
                    audio.click()
                }
                addView(toggle)
            }
            space(18)
            addView(button("BACK") { show(returnScreen) })
        }
    }

    private fun renderHelp() {
        panel {
            addView(label("HOW TO PLAY", 28f, ARCADE_GOLD))
            space(22)
            addView(paragraph("Swipe to steer the white block. Leave an edge to draw a trail, then reconnect to an edge to capture territory. Reach the target shown at the top to clear the level."))
            space(18)
            addView(paragraph("BATON", ARCADE_GOLD))
            addView(paragraph("The spinning Baton bounces through open space. If it touches your live trail, you lose a life."))
            space(12)
            addView(paragraph("SPARKY", ARCADE_GOLD))
            addView(paragraph("Sparkies patrol the edges. You lose a life if one touches you. Your trail is safe from Sparkies."))
            space(12)
            addView(paragraph("Your high score updates when you complete a level."))
            space(16)
            addView(button("BACK") { show(returnScreen) })
        }
    }

    private fun renderGameOverlay(run: Game) {
        when (run.phase) {
            Phase.PLAYING -> Unit
            Phase.COUNTDOWN -> panel {
                addView(label(run.countdown.toString(), 75f))
            }
            Phase.DEATH -> {
                controls.setBackgroundColor(0x7A110003)
                panel {
                    addView(label("DEATH", 37f))
                    space(12)
                    addView(label(run.deathReason, 14f))
                    space(18)
                    addView(label("LIVES  ${run.lives}", 16f, ARCADE_GOLD))
                }
            }
            Phase.LEVEL_COMPLETE -> {
                controls.setBackgroundColor(0xC9110003.toInt())
                panel {
                    if (newRecord) addView(label("HIGH SCORE!", 18f, ARCADE_GOLD))
                    addView(label("LEVEL ${run.level}\nCOMPLETE", 34f))
                    space(20)
                    val captured = String.format(java.util.Locale.ROOT, "%.1f", run.percent)
                    addView(label("$captured% CAPTURED", 18f))
                    addView(label("SCORE  ${run.score}", 18f))
                    addView(label("BONUS  ${run.bonus}", 18f))
                    if (run.bonusLife) addView(label("BONUS LIFE", 18f, ARCADE_GOLD))
                    space(20)
                    addView(button("CONTINUE") { begin(run.nextLevel()) })
                }
            }
            Phase.GAME_OVER -> {
                controls.setBackgroundColor(0xC9110003.toInt())
                panel {
                    addView(label("GAME OVER", 37f))
                    space(15)
                    addView(label("FINAL SCORE  ${run.score}", 18f))
                    space(20)
                    addView(button("MAIN MENU", ::finishRun))
                }
            }
        }
    }

    private fun panel(gravity: Int = Gravity.CENTER_VERTICAL, topSpace: Int = 0, contents: LinearLayout.() -> Unit) {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            setPadding(left + dp(26), top + topSpace, right + dp(26), bottom + dp(12))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity or Gravity.CENTER_HORIZONTAL
            contents()
        }
        scroll.addView(column, FrameLayout.LayoutParams(-1, -2))
        controls.addView(scroll, match())
    }

    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        typeface = resources.getFont(R.font.pixeloid_bold)
        setTextColor(color)
        gravity = Gravity.CENTER
        setShadowLayer(dp(5).toFloat(), 0f, 0f, if (color == ARCADE_GOLD) 0x95E5B955.toInt() else 0x66FFFFFF)
        setPadding(dp(1), dp(3), dp(1), dp(3))
    }

    private fun paragraph(value: String, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = 15f
        setTextColor(color)
        typeface = resources.getFont(R.font.pixeloid_mono)
        setLineSpacing(dp(3).toFloat(), 1.0f)
    }

    private fun button(name: String, action: () -> Unit) = Button(this).apply {
        styleButton(this, name)
        setOnClickListener { audio.click(); action() }
    }

    private fun styleButton(button: Button, name: String) = with(button) {
        text = name
        isAllCaps = false
        textSize = 19f
        typeface = resources.getFont(R.font.pixeloid_bold)
        setTextColor(ARCADE_GOLD)
        setShadowLayer(dp(5).toFloat(), 0f, 0f, 0x80E5B955.toInt())
        minimumHeight = dp(50)
        background = RippleDrawable(ColorStateList.valueOf(0x55E5B955), null,
            GradientDrawable().apply { setColor(Color.WHITE) })
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }

    private fun LinearLayout.space(size: Int) = addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(size)))
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun match() = FrameLayout.LayoutParams(-1, -1)

    companion object {
        private const val GAME_STEP = 1.0 / 120.0
        private const val SOUND = "sound"
        private const val VIBRATION = "vibration"
        private const val SCANLINES = "scanlines"
        private const val STATIC = "static"
    }
}
