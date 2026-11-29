package com.nida.nidaplayer

import android.app.Service
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs

/**
 * OPPO-style edge player: a persistent cover-art handle that opens inward.
 * Tapping outside the expanded panel collapses it back to the edge handle.
 */
class PlayerOverlayController(
    private val service: Service,
    private val player: ExoPlayer
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val preferences = service.getSharedPreferences("player_overlay", Context.MODE_PRIVATE)
    private var root: LinearLayout? = null
    private var expanded = false
    private var rightEdge = preferences.getBoolean("right_edge", false)
    private var startRawX = 0f
    private var startRawY = 0f
    private var startWindowX = 0
    private var startWindowY = 0
    private var moved = false
    private var openedBySwipe = false

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = preferences.getInt("x", 0).coerceAtLeast(0)
        y = preferences.getInt("y", 220).coerceAtLeast(0)
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = refresh()
        override fun onPlaybackStateChanged(playbackState: Int) = refresh()
    }

    fun toggle(): Boolean {
        if (!Settings.canDrawOverlays(service)) return false
        if (root != null) {
            preferences.edit().putBoolean("enabled", false).apply()
            hide()
        } else {
            if (!show()) {
                preferences.edit().putBoolean("enabled", false).apply()
                return false
            }
            preferences.edit().putBoolean("enabled", true).apply()
        }
        return true
    }

    fun show(): Boolean {
        if (!Settings.canDrawOverlays(service)) return false
        if (root != null) return true
        expanded = false
        val metrics = service.resources.displayMetrics
        val handleWidth = dp(52)
        params.x = if (rightEdge) (metrics.widthPixels - handleWidth).coerceAtLeast(0) else 0
        params.y = params.y.coerceIn(0, (metrics.heightPixels - dp(90)).coerceAtLeast(0))
        val view = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && expanded) {
                    collapse()
                    true
                } else {
                    false
                }
            }
        }
        root = view
        buildContent()
        runCatching {
            windowManager.addView(view, params)
            player.addListener(listener)
            refresh()
        }.onFailure {
            player.removeListener(listener)
            root = null
            return false
        }
        return true
    }

    fun hide() {
        val view = root ?: return
        player.removeListener(listener)
        runCatching { windowManager.removeView(view) }
        root = null
    }

    fun dispose() = hide()

    private fun collapse() {
        if (!expanded) return
        expanded = false
        buildContent()
    }

    private fun expand() {
        if (expanded) return
        expanded = true
        buildContent()
    }

    private fun buildContent() {
        val view = root ?: return
        view.removeAllViews()
        view.orientation = LinearLayout.HORIZONTAL

        val handle = ImageView(service).apply {
            tag = "overlay-edge-art"
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(0xFF292930.toInt(), 15)
            clipToOutline = true
            contentDescription = if (expanded) "NidaPlayerサイドバーを閉じる" else "NidaPlayerサイドバーを開く"
            setOnTouchListener { _, event -> handleTouch(event) }
        }

        val panel = if (expanded) createPanel() else null
        if (expanded && rightEdge) {
            view.addView(panel, LinearLayout.LayoutParams(dp(218), dp(224)))
            view.addView(handle, LinearLayout.LayoutParams(dp(52), dp(66)))
        } else {
            view.addView(handle, LinearLayout.LayoutParams(dp(52), dp(66)))
            if (panel != null) view.addView(panel, LinearLayout.LayoutParams(dp(218), dp(224)))
        }

        val metrics = service.resources.displayMetrics
        val occupiedWidth = dp(if (expanded) 270 else 52)
        params.x = if (rightEdge) (metrics.widthPixels - occupiedWidth).coerceAtLeast(0)
            else params.x.coerceIn(0, (metrics.widthPixels - occupiedWidth).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (metrics.heightPixels - dp(if (expanded) 240 else 90)).coerceAtLeast(0))
        if (view.isAttachedToWindow) runCatching { windowManager.updateViewLayout(view, params) }
        refresh()
    }

    private fun createPanel(): LinearLayout = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(12), dp(10), dp(12), dp(8))
        background = rounded(0xF2222228.toInt(), 18)

        val header = TextView(service).apply {
            text = "NidaPlayer   ⠿"
            textSize = 12f
            setTextColor(0xFFBDBDC6.toInt())
            gravity = Gravity.CENTER
            setOnTouchListener { _, event -> dragTouch(event) }
        }
        addView(header, LinearLayout.LayoutParams(dp(194), dp(26)))

        val art = ImageView(service).apply {
            tag = "overlay-art"
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(0xFF383840.toInt(), 13)
            clipToOutline = true
        }
        addView(art, LinearLayout.LayoutParams(dp(88), dp(88)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(5)
            bottomMargin = dp(7)
        })

        val title = TextView(service).apply {
            tag = "overlay-title"
            textSize = 14f
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        }
        addView(title, LinearLayout.LayoutParams(dp(194), dp(22)))

        val artist = TextView(service).apply {
            tag = "overlay-artist"
            textSize = 11f
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(0xFFB8B8C0.toInt())
        }
        addView(artist, LinearLayout.LayoutParams(dp(194), dp(18)))

        val controls = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(control("⏮") { player.seekToPreviousMediaItem() })
        controls.addView(control(if (player.isPlaying) "Ⅱ" else "▶") {
            if (player.isPlaying) player.pause() else player.play()
            refresh()
        }.apply { tag = "overlay-play" }, LinearLayout.LayoutParams(dp(52), dp(42)))
        controls.addView(control("⏭") { player.seekToNextMediaItem() })
        addView(controls, LinearLayout.LayoutParams(dp(194), dp(42)))

        val shuffle = control(if (player.shuffleModeEnabled) "⤨ シャッフル ON" else "⤨ シャッフル") {
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            refresh()
        }.apply { tag = "overlay-shuffle"; textSize = 12f }
        addView(shuffle, LinearLayout.LayoutParams(dp(194), dp(28)))
    }

    private fun control(label: String, action: () -> Unit): TextView =
        TextView(service).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { action() }
        }

    private fun handleTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = event.rawX
                startRawY = event.rawY
                startWindowX = params.x
                startWindowY = params.y
                moved = false
                openedBySwipe = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - startRawX
                val dy = event.rawY - startRawY
                val inward = if (rightEdge) dx < -dp(28) else dx > dp(28)
                if (!expanded && inward && abs(dy) < dp(90)) {
                    openedBySwipe = true
                    expand()
                    return true
                }
                if (openedBySwipe) return true
                if (abs(dx) > dp(7) || abs(dy) > dp(7)) {
                    moved = true
                    moveWindow(startWindowX + dx.toInt(), startWindowY + dy.toInt())
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!openedBySwipe && !moved && !expanded) {
                    expand()
                } else if (!openedBySwipe && !moved && expanded) {
                    collapse()
                } else if (moved) {
                    snapToNearestEdge()
                }
                savePosition()
                return true
            }
        }
        return true
    }

    private fun dragTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = event.rawX
                startRawY = event.rawY
                startWindowX = params.x
                startWindowY = params.y
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - startRawX).toInt()
                val dy = (event.rawY - startRawY).toInt()
                if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                    moved = true
                    moveWindow(startWindowX + dx, startWindowY + dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (moved) snapToNearestEdge()
                savePosition()
                return true
            }
        }
        return true
    }

    private fun moveWindow(x: Int, y: Int) {
        val metrics = service.resources.displayMetrics
        val occupiedWidth = dp(if (expanded) 270 else 52)
        params.x = x.coerceIn(0, (metrics.widthPixels - occupiedWidth).coerceAtLeast(0))
        params.y = y.coerceIn(0, (metrics.heightPixels - dp(if (expanded) 240 else 90)).coerceAtLeast(0))
        root?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private fun snapToNearestEdge() {
        val metrics = service.resources.displayMetrics
        val width = dp(if (expanded) 270 else 52)
        rightEdge = params.x + width / 2 >= metrics.widthPixels / 2
        params.x = if (rightEdge) (metrics.widthPixels - width).coerceAtLeast(0) else 0
        preferences.edit().putBoolean("right_edge", rightEdge).apply()
        root?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private fun savePosition() {
        preferences.edit().putInt("x", params.x).putInt("y", params.y).apply()
    }

    private fun refresh() {
        val view = root ?: return
        val metadata = player.currentMediaItem?.mediaMetadata
        val bytes = metadata?.artworkData
        val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        view.findViewWithTag<ImageView>("overlay-edge-art")?.apply {
            if (bitmap != null) setImageBitmap(bitmap)
            else setImageResource(android.R.drawable.ic_media_play)
        }
        view.findViewWithTag<ImageView>("overlay-art")?.apply {
            if (bitmap != null) setImageBitmap(bitmap)
            else setImageResource(android.R.drawable.ic_media_play)
        }
        view.findViewWithTag<TextView>("overlay-title")?.text =
            metadata?.title?.toString()?.ifBlank { null } ?: "再生中の曲はありません"
        view.findViewWithTag<TextView>("overlay-artist")?.text =
            metadata?.artist?.toString().orEmpty()
        view.findViewWithTag<TextView>("overlay-play")?.text =
            if (player.isPlaying) "Ⅱ" else "▶"
        view.findViewWithTag<TextView>("overlay-shuffle")?.text =
            if (player.shuffleModeEnabled) "⤨ シャッフル ON" else "⤨ シャッフル"
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).toInt()
}
