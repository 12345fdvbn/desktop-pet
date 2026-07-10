package com.example.petapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 循环播放帧列表的自定义 View。
 * 帧居中等比缩放绘制，透明背景保留。
 */
class PetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var frames: List<Bitmap> = emptyList()
    private var currentIndex = 0
    private var frameDurationMs = 100L
    private var lastFrameTime = 0L
    private var playing = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val srcRect = Rect()
    private val dstRect = RectF()

    private val ticker = object : Runnable {
        override fun run() {
            if (!playing || frames.isEmpty()) return
            val now = System.currentTimeMillis()
            if (now - lastFrameTime >= frameDurationMs) {
                currentIndex = (currentIndex + 1) % frames.size
                lastFrameTime = now
                invalidate()
            }
            postOnAnimation(this)
        }
    }

    /** 设置要播放的帧序列。 */
    fun setFrames(newFrames: List<Bitmap>) {
        frames = newFrames
        currentIndex = 0
        invalidate()
    }

    /** 设置帧率（每秒帧数）。 */
    fun setFps(fps: Int) {
        val safeFps = fps.coerceIn(1, 60)
        frameDurationMs = (1000L / safeFps)
    }

    fun start() {
        if (playing) return
        playing = true
        lastFrameTime = System.currentTimeMillis()
        postOnAnimation(ticker)
    }

    fun stop() {
        playing = false
        removeCallbacks(ticker)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (frames.isEmpty()) return
        val bmp = frames[currentIndex]

        srcRect.set(0, 0, bmp.width, bmp.height)

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val scale = minOf(viewW / bmp.width, viewH / bmp.height)
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val left = (viewW - drawW) / 2f
        val top = (viewH - drawH) / 2f
        dstRect.set(left, top, left + drawW, top + drawH)

        canvas.drawBitmap(bmp, srcRect, dstRect, paint)
    }
}
