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
 * A movable edge handle that expands into a compact player over other apps.
 * The overlay is owned by PlaybackService so it controls the same Media3 player.
 */
class PlayerOverlayController(
    private val service: Service,
    private val player: ExoPlayer
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val preferences = service.getSharedPreferences("player_overlay", Context.MODE_PRIVATE)
    private var root: LinearLayout? = null
    private var expanded = false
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
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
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
        params.x = params.x.coerceIn(0, (metrics.widthPixels - dp(44)).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (metrics.heightPixels - dp(80)).coerceAtLeast(0))
        val view = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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

    fun dispose() {
        hide()
    }

    private fun buildContent() {
        val view = root ?: return
        view.removeAllViews()
        val handle = TextView(service).apply {
            text = if (expanded) "‹" else "♫"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = rounded(0xFFE93660.toInt(), 18f)
            contentDescription = "NidaPlayerコントローラーを展開"
            setOnTouchListener { _, event -> handleTouch(event) }
        }
        view.addView(handle, LinearLayout.LayoutParams(dp(44), dp(if (expanded) 48 else 72)))
        if (expanded) {
            val panel = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(0xF2222228.toInt(), 18f)
            }
            val header = TextView(service).apply {
                text = "NidaPlayer     ⠿"
                textSize = 12f
                setTextColor(0xFFBDBDC6.toInt())
                gravity = Gravity.CENTER_VERTICAL
                setOnTouchListener { _, event -> dragTouch(event) }
            }
            panel.addView(header, LinearLayout.LayoutParams(dp(190), dp(30)))
            val art = ImageView(service).apply {
                tag = "overlay-art"
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(0xFF383840.toInt(), 12f)
            }
            panel.addView(art, LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(5)
                bottomMargin = dp(8)
            })
            val title = TextView(service).apply {
                tag = "overlay-title"
                textSize = 14f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
            }
            panel.addView(title, LinearLayout.LayoutParams(dp(190), dp(24)))
            val artist = TextView(service).apply {
                tag = "overlay-artist"
                textSize = 11f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(0xFFB8B8C0.toInt())
            }
            panel.addView(artist, LinearLayout.LayoutParams(dp(190), dp(22)))
            val controls = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            controls.addView(control("⏮") { player.seekToPreviousMediaItem() })
            controls.addView(control(if (player.isPlaying) "Ⅱ" else "▶") {
                if (player.isPlaying) player.pause() else player.play()
                refresh()
            }.apply { tag = "overlay-play" }, LinearLayout.LayoutParams(dp(48), dp(44)))
            controls.addView(control("⏭") { player.seekToNextMediaItem() })
            panel.addView(controls)
            val bottom = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            bottom.addView(control(if (player.shuffleModeEnabled) "⤨ ON" else "⤨") {
                player.shuffleModeEnabled = !player.shuffleModeEnabled
                refresh()
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
            bottom.addView(control("閉じる") {
                preferences.edit().putBoolean("enabled", false).apply()
                hide()
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
            panel.addView(bottom)
            view.addView(panel)
        }
        if (view.isAttachedToWindow) runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun control(label: String, action: () -> Unit): TextView =
        TextView(service).apply {
            text = label
            textSize = 15f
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
                if (!expanded && dx > dp(34) && abs(dy) < dp(70)) {
                    expanded = true
                    openedBySwipe = true
                    buildContent()
                    return true
                }
                if (openedBySwipe) return true
                if (abs(dx) > dp(8) || abs(dy) > dp(8)) {
                    moved = true
                    moveWindow(startWindowX + dx.toInt(), startWindowY + dy.toInt())
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!openedBySwipe && !moved && !expanded) {
                    expanded = true
                    buildContent()
                } else if (!openedBySwipe && !moved && expanded) {
                    expanded = false
                    buildContent()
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
            MotionEvent.ACTION_UP -> {
                savePosition()
                return true
            }
        }
        return true
    }

    private fun moveWindow(x: Int, y: Int) {
        val metrics = service.resources.displayMetrics
        val occupiedWidth = if (expanded) dp(254) else dp(44)
        params.x = x.coerceIn(0, (metrics.widthPixels - occupiedWidth).coerceAtLeast(0))
        params.y = y.coerceIn(0, (metrics.heightPixels - dp(80)).coerceAtLeast(0))
        root?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private fun savePosition() {
        preferences.edit().putInt("x", params.x).putInt("y", params.y).apply()
    }

    private fun refresh() {
        val view = root ?: return
        if (!expanded) return
        val item = player.currentMediaItem
        val metadata = item?.mediaMetadata
        view.findViewWithTag<TextView>("overlay-title")?.text =
            metadata?.title?.toString()?.ifBlank { null } ?: "再生中の曲はありません"
        view.findViewWithTag<TextView>("overlay-artist")?.text =
            metadata?.artist?.toString().orEmpty()
        val art = view.findViewWithTag<ImageView>("overlay-art")
        val bytes = metadata?.artworkData
        if (bytes != null) {
            art?.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        } else {
            art?.setImageResource(android.R.drawable.ic_media_play)
        }
        val play = view.findViewWithTag<TextView>("overlay-play")
        play?.text = if (player.isPlaying) "Ⅱ" else "▶"
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
        }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).toInt()
}
