package com.example.petapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/**
 * 悬浮窗桌宠服务。
 * 把切好的帧动画绘制在一个可拖动的悬浮 PetView 上，飘在其它 App 之上。
 */
class PetOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var petView: PetView? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundWithNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val imagePath = intent?.getStringExtra(EXTRA_IMAGE_PATH)
        val rows = intent?.getIntExtra(EXTRA_ROWS, 2) ?: 2
        val cols = intent?.getIntExtra(EXTRA_COLS, 6) ?: 6
        val fps = intent?.getIntExtra(EXTRA_FPS, 10) ?: 10
        val sizeDp = intent?.getIntExtra(EXTRA_SIZE_DP, 160) ?: 160
        val removeBg = intent?.getBooleanExtra(EXTRA_REMOVE_BG, true) ?: true
        val tolerance = intent?.getIntExtra(EXTRA_TOLERANCE, 40) ?: 40

        if (imagePath == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        showOverlay(imagePath, rows, cols, fps, sizeDp, removeBg, tolerance)
        return START_STICKY
    }

    private fun showOverlay(
        imagePath: String, rows: Int, cols: Int, fps: Int, sizeDp: Int,
        removeBg: Boolean, tolerance: Int
    ) {
        removeOverlay()

        val sheet: Bitmap = BitmapFactory.decodeFile(imagePath) ?: run {
            stopSelf()
            return
        }

        val frames = try {
            if (removeBg) SpriteSlicer.gridSlice(sheet, rows, cols, tolerance)
            else SpriteSlicer.slice(sheet, rows, cols, false, tolerance)
        } catch (e: Exception) {
            stopSelf()
            return
        }
        if (frames.isEmpty()) {
            stopSelf()
            return
        }

        val view = PetView(this).apply {
            setFrames(frames)
            setFps(fps)
            start()
        }
        petView = view

        val sizePx = (sizeDp * resources.displayMetrics.density).toInt()

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 300
        }

        attachDragHandler(view)
        windowManager.addView(view, layoutParams)
    }

    private fun attachDragHandler(view: View) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    layoutParams.x = initialX + dx
                    layoutParams.y = initialY + dy
                    windowManager.updateViewLayout(view, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun startForegroundWithNotification() {
        val channelId = "pet_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "桌宠悬浮窗",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }

        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("桌宠运行中")
            .setContentText("点击 App 可停止或更换")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()

        startForeground(1, notification)
    }

    private fun removeOverlay() {
        petView?.let {
            it.stop()
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        petView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_IMAGE_PATH = "image_path"
        const val EXTRA_ROWS = "rows"
        const val EXTRA_COLS = "cols"
        const val EXTRA_FPS = "fps"
        const val EXTRA_SIZE_DP = "size_dp"
        const val EXTRA_REMOVE_BG = "remove_bg"
        const val EXTRA_TOLERANCE = "tolerance"
        const val ACTION_STOP = "com.example.petapp.STOP"
    }
}