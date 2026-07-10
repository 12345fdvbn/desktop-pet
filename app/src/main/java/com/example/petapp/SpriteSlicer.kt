package com.example.petapp

import android.graphics.Bitmap

/**
 * 把一张精灵图（sprite sheet）按 行 x 列 均分成若干帧。
 *
 * 借鉴 hatch-pet 的核心思想：一张规则网格图 -> 等分切帧 -> 循环播放。
 * 这里在设备端实时切分，用户只需给一张图并指定行列数。
 */
object SpriteSlicer {

    /**
     * 按行列均分切帧。
     *
     * @param sheet 原始整图
     * @param rows 行数（默认 2）
     * @param cols 列数
     * @param maxFrames 可选：只取前 N 帧（去掉网格中多余的空格子）。<=0 表示全部保留。
     * @return 按 从左到右、从上到下 顺序排列的帧列表
     */
    fun slice(
        sheet: Bitmap,
        rows: Int,
        cols: Int,
        maxFrames: Int = 0
    ): List<Bitmap> {
        require(rows > 0) { "rows must be > 0" }
        require(cols > 0) { "cols must be > 0" }

        val cellWidth = sheet.width / cols
        val cellHeight = sheet.height / rows
        require(cellWidth > 0 && cellHeight > 0) {
            "Image too small to split into ${rows}x${cols}"
        }

        val frames = ArrayList<Bitmap>(rows * cols)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x = c * cellWidth
                val y = r * cellHeight
                val frame = Bitmap.createBitmap(sheet, x, y, cellWidth, cellHeight)
                frames.add(frame)
                if (maxFrames in 1..frames.size && frames.size >= maxFrames) {
                    return frames
                }
            }
        }
        return frames
    }
}
