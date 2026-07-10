package com.example.petapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/**
 * 把一张精灵图（sprite sheet）切分成若干帧。
 *
 * 提供两种模式：
 * 1. gridSlice：已知行列数时，按网格均分，再在每格内提取"最大连通域"
 *    （去掉溢出到本格的邻居碎片），最后统一尺寸居中，动画最稳。
 * 2. slice：兼容旧接口的简单均分。
 *
 * 均支持 chroma-key 自动抠色（取四角背景色，容差内像素变透明）。
 */
object SpriteSlicer {

    /**
     * 简单均分切帧（兼容旧接口）。
     */
    fun slice(
        sheet: Bitmap,
        rows: Int,
        cols: Int,
        removeBackground: Boolean = false,
        tolerance: Int = 40,
        maxFrames: Int = 0
    ): List<Bitmap> {
        require(rows > 0) { "rows must be > 0" }
        require(cols > 0) { "cols must be > 0" }

        val source = if (removeBackground) removeChromaBackground(sheet, tolerance) else sheet
        val cellWidth = source.width / cols
        val cellHeight = source.height / rows
        require(cellWidth > 0 && cellHeight > 0) {
            "Image too small to split into ${rows}x${cols}"
        }

        val frames = ArrayList<Bitmap>(rows * cols)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val frame = Bitmap.createBitmap(source, c * cellWidth, r * cellHeight, cellWidth, cellHeight)
                frames.add(frame)
                if (maxFrames in 1..frames.size && frames.size >= maxFrames) {
                    return frames
                }
            }
        }
        return frames
    }

    /**
     * 网格 + 连通域切分（推荐）。
     *
     * @param sheet 原图
     * @param rows 行数
     * @param cols 列数
     * @param tolerance 抠色容差
     * @return 统一尺寸、内容居中、已去邻居碎片的帧列表
     */
    fun gridSlice(
        sheet: Bitmap,
        rows: Int,
        cols: Int,
        tolerance: Int = 40
    ): List<Bitmap> {
        require(rows > 0 && cols > 0) { "rows/cols must be > 0" }
        val w = sheet.width
        val h = sheet.height
        val src = sheet.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // 估计背景色（四角）
        val corners = intArrayOf(
            pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[h * w - 1]
        )
        val bgR = corners.map { Color.red(it) }.average()
        val bgG = corners.map { Color.green(it) }.average()
        val bgB = corners.map { Color.blue(it) }.average()
        val tolSq = tolerance.toDouble() * tolerance * 3

        // 前景掩码
        val mask = BooleanArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val dr = Color.red(p) - bgR
            val dg = Color.green(p) - bgG
            val db = Color.blue(p) - bgB
            val isBg = (dr * dr + dg * dg + db * db) <= tolSq
            mask[i] = !isBg && Color.alpha(p) > 16
        }

        val cw = w / cols
        val ch = h / rows

        data class Comp(val pixels: HashSet<Int>?, val box: IntArray)

        val comps = ArrayList<Comp>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val gx0 = c * cw; val gy0 = r * ch
                val gx1 = gx0 + cw; val gy1 = gy0 + ch
                val comp = largestComponent(mask, w, gx0, gx1, gy0, gy1)
                comps.add(
                    if (comp != null) Comp(comp.first, comp.second)
                    else Comp(null, intArrayOf(gx0, gx1, gy0, gy1))
                )
            }
        }

        // 统一帧尺寸
        var maxW = 0; var maxH = 0
        comps.forEach {
            val bw = it.box[1] - it.box[0]; val bh = it.box[3] - it.box[2]
            if (bw > maxW) maxW = bw; if (bh > maxH) maxH = bh
        }
        if (maxW <= 0 || maxH <= 0) return emptyList()

        return comps.map { comp ->
            val x0 = comp.box[0]; val x1 = comp.box[1]
            val y0 = comp.box[2]; val y1 = comp.box[3]
            val bw = x1 - x0; val bh = y1 - y0

            val cell = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val cellPixels = IntArray(bw * bh)
            for (y in 0 until bh) {
                for (x in 0 until bw) {
                    val sk = (y0 + y) * w + (x0 + x)
                    val keep = comp.pixels?.contains(sk) ?: mask[sk]
                    cellPixels[y * bw + x] = if (keep) pixels[sk] else Color.TRANSPARENT
                }
            }
            cell.setPixels(cellPixels, 0, bw, 0, 0, bw, bh)

            // 居中到统一画布
            val out = Bitmap.createBitmap(maxW, maxH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(cell, ((maxW - bw) / 2).toFloat(), ((maxH - bh) / 2).toFloat(), null)
            out
        }
    }

    /**
     * 在格子范围内用 BFS 找最大连通域，返回(像素集合, 包围盒[x0,x1,y0,y1])。
     */
    private fun largestComponent(
        mask: BooleanArray, w: Int,
        gx0: Int, gx1: Int, gy0: Int, gy1: Int
    ): Pair<HashSet<Int>, IntArray>? {
        val visited = HashSet<Int>()
        var bestSize = 0
        var bestPixels: HashSet<Int>? = null
        var bestBox: IntArray? = null

        for (sy in gy0 until gy1) {
            for (sx in gx0 until gx1) {
                val startKey = sy * w + sx
                if (!mask[startKey] || visited.contains(startKey)) continue

                val stack = ArrayDeque<Int>()
                stack.addLast(startKey); visited.add(startKey)
                val comp = HashSet<Int>()
                var minX = sx; var maxX = sx; var minY = sy; var maxY = sy

                while (stack.isNotEmpty()) {
                    val k = stack.removeLast()
                    comp.add(k)
                    val x = k % w; val y = k / w
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y

                    val neighbors = intArrayOf(x - 1, y, x + 1, y, x, y - 1, x, y + 1)
                    var i = 0
                    while (i < neighbors.size) {
                        val nx = neighbors[i]; val ny = neighbors[i + 1]
                        i += 2
                        if (nx < gx0 || nx >= gx1 || ny < gy0 || ny >= gy1) continue
                        val nk = ny * w + nx
                        if (mask[nk] && !visited.contains(nk)) {
                            visited.add(nk); stack.addLast(nk)
                        }
                    }
                }

                if (comp.size > bestSize) {
                    bestSize = comp.size
                    bestPixels = comp
                    bestBox = intArrayOf(minX, maxX + 1, minY, maxY + 1)
                }
            }
        }
        return if (bestPixels != null && bestBox != null) Pair(bestPixels!!, bestBox!!) else null
    }

    /**
     * 估计背景色（取四角）并把容差内的像素变透明。
     */
    fun removeChromaBackground(src: Bitmap, tolerance: Int): Bitmap {
        val w = src.width
        val h = src.height
        val bmp = src.copy(Bitmap.Config.ARGB_8888, true)

        val corners = intArrayOf(
            bmp.getPixel(0, 0),
            bmp.getPixel(w - 1, 0),
            bmp.getPixel(0, h - 1),
            bmp.getPixel(w - 1, h - 1)
        )
        val bgR = corners.map { Color.red(it) }.average()
        val bgG = corners.map { Color.green(it) }.average()
        val bgB = corners.map { Color.blue(it) }.average()

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        val tolSq = tolerance.toDouble() * tolerance * 3
        for (i in pixels.indices) {
            val p = pixels[i]
            val dr = Color.red(p) - bgR
            val dg = Color.green(p) - bgG
            val db = Color.blue(p) - bgB
            if (dr * dr + dg * dg + db * db <= tolSq) {
                pixels[i] = Color.TRANSPARENT
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }
}
