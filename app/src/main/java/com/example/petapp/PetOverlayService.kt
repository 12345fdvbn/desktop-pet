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
import android.widget.Toast
import kotlin.math.abs

/**
 * 悬浮窗桌宠服务。
 * 支持多状态：每个状态是一组帧动画，点击桌宠循环切换到下一个状态。
 */
class PetOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var petView: PetView? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    // 每个状态预切好的帧与帧率
    private val stateFrames = mutableListOf<List<Bitmap>>()
    private val stateFps = mutableListOf<Int>()
    private val stateNames = mutableListOf<String>()
    private var currentState = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundWithNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statesJson = intent?.getStringExtra(EXTRA_STATES_JSON)
        val sizeDp = intent?.getIntExtra(EXTRA_SIZE_DP, 160) ?: 160

        if (statesJson.isNullOrEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!buildStates(statesJson)) {
            stopSelf()
            return START_NOT_STICKY
        }

        showOverlay(sizeDp)
        return START_STICKY
    }

    /** 解析状态 JSON，逐个切帧缓存。返回是否至少有一个可用状态。 */
    private fun buildStates(statesJson: String): Boolean {
        stateFrames.clear()
        stateFps.clear()
        stateNames.clear()
        currentState = 0

        try {
            val arr = org.json.JSONArray(statesJson)
            for (i in 0 until arr.length()) {
                val st = PetState.fromJson(arr.getJSONObject(i))
                val sheet = BitmapFactory.decodeFile(st.imagePath) ?: continue
                val frames = try {
                    if (st.removeBg)
                        SpriteSlicer.gridSlice(sheet, st.rows, st.cols, st.tolerance)
                    else
                        SpriteSlicer.slice(sheet, st.rows, st.cols, false, st.tolerance)
                } catch (e: Exception) {
                    continue
                }
                if (frames.isNotEmpty()) {
                    stateFrames.add(frames)
                    stateFps.add(st.fps)
                    stateNames.add(st.name)
                }
            }
        } catch (e: Exception) {
            return false
        }
        return stateFrames.isNotEmpty()
    }

    private fun showOverlay(sizeDp: Int) {
        removeOverlay()

        val view = PetView(this).apply {
            setFrames(stateFrames[currentState])
            setFps(stateFps[currentState])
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

    /** 切换到下一个状态。 */
    private fun switchToNextState() {
        if (stateFrames.size <= 1) {
            // 只有一个状态时，点击给个提示
            Toast.makeText(this, "只有一个状态：${stateNames.getOrElse(0){""}}", Toast.LENGTH_SHORT).show()
            return
        }
        currentState = (currentState + 1) % stateFrames.size
        petView?.let {
            it.setFrames(stateFrames[currentState])
            it.setFps(stateFps[currentState])
        }
        Toast.makeText(this, stateNames[currentState], Toast.LENGTH_SHORT).show()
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
                    if (!moved) {
                        v.performClick()
                        switchToNextState()
                    }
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
            .setContentText("点击桌宠可切换状态")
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
        const val EXTRA_STATES_JSON = "states_json"
        const val EXTRA_SIZE_DP = "size_dp"
    }
}
