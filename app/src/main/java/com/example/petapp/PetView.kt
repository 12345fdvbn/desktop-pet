package com.example.petapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * 支持两种显示模式：
 * - ANIMATION（播放态）：循环播放帧序列。
 * - GRID（切割态）：把所有帧平铺成网格缩略图，便于检查切割结果。
 * 帧居中等比缩放绘制，透明背景保留。
 */
class PetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mode { ANIMATION, GRID }

    private var frames: List<Bitmap> = emptyList()
    private var currentIndex = 0
    private var frameDurationMs = 100L
    private var lastFrameTime = 0L
    private var playing = false
    private var mode = Mode.ANIMATION
    private var greenScreen = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x33000000
        strokeWidth = 1f
    }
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

    /** 设置要显示的帧序列。 */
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

    /** 切换到播放态并开始动画。播放态用绿色背景，方便检查白色是否被抠透明。 */
    fun showAnimation() {
        mode = Mode.ANIMATION
        greenScreen = true
        start()
    }

    /** 切换到切割态（网格平铺），停止动画。 */
    fun showGrid() {
        mode = Mode.GRID
        greenScreen = false
        stop()
        invalidate()
    }

    fun currentMode(): Mode = mode

    fun start() {
        if (mode != Mode.ANIMATION) return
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
        if (greenScreen) canvas.drawColor(0xFF00FF00.toInt())
        if (frames.isEmpty()) return
        if (mode == Mode.ANIMATION) drawAnimation(canvas) else drawGrid(canvas)
    }

    private fun drawAnimation(canvas: Canvas) {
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

    private fun drawGrid(canvas: Canvas) {
        val n = frames.size
        // 近似正方形网格
        val cols = ceil(sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(n.toDouble() / cols).toInt().coerceAtLeast(1)

        val cellW = width.toFloat() / cols
        val cellH = height.toFloat() / rows

        frames.forEachIndexed { i, bmp ->
            val r = i / cols
            val c = i % cols
            val cellLeft = c * cellW
            val cellTop = r * cellH

            val scale = minOf(cellW / bmp.width, cellH / bmp.height) * 0.9f
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val left = cellLeft + (cellW - drawW) / 2f
            val top = cellTop + (cellH - drawH) / 2f

            srcRect.set(0, 0, bmp.width, bmp.height)
            dstRect.set(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(bmp, srcRect, dstRect, paint)

            // 格子边框
            canvas.drawRect(cellLeft, cellTop, cellLeft + cellW, cellTop + cellH, gridPaint)
        }
    }
}