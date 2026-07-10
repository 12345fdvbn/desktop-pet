package com.example.petapp

import android.graphics.Bitmap

/**
 * 精灵图切割：忠实移植自网页版 preview.html 的算法。
 *
 * 统一入口 [autoSlice]：
 * - rows>0 且 cols>0：网格均分 + 每格取最大连通域（gridSliceTight）
 * - 否则：自动检测（行/列 band 分割 + 紧致包围盒），失败回退均分
 *
 * 全部像素运算基于 IntArray（ARGB_8888），与 JS 的 ImageData 对齐。
 */
object SpriteSlicer {

    /** 切割结果：帧列表 + 实际使用的行列（供 UI 显示自动计算结果）。 */
    data class Result(
        val frames: List<Bitmap>,
        val rows: Int,
        val cols: Int,
        val message: String
    )

    // ---- 基础工具：与网页 estimateBg / buildMask 对齐 ----

    private fun estimateBg(px: IntArray, w: Int, h: Int): IntArray {
        val pts = arrayOf(
            0 to 0, (w - 1) to 0, 0 to (h - 1), (w - 1) to (h - 1)
        )
        var r = 0; var g = 0; var b = 0
        for ((x, y) in pts) {
            val p = px[y * w + x]
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        return intArrayOf(r / 4, g / 4, b / 4)
    }

    /**
     * 返回前景掩码：1=前景，0=背景。
     *
     * 关键：只把「与图像边缘连通」的背景色像素判为背景（从四边 flood fill）。
     * 被前景包围的内部区域（如猫咪身体内与背景同色的白块）即使颜色接近背景，
     * 也会被保留为前景，避免“抠穿”内部。
     */
    private fun buildMask(px: IntArray, w: Int, h: Int, bg: IntArray, tol: Int): ByteArray {
        val tolSq = tol * tol * 3
        val n = w * h
        // bgLike：颜色接近背景 或 本身近乎透明，作为“可能是背景”的候选
        val bgLike = BooleanArray(n)
        for (p in 0 until n) {
            val c = px[p]
            val a = (c ushr 24) and 0xFF
            val dr = ((c shr 16) and 0xFF) - bg[0]
            val dg = ((c shr 8) and 0xFF) - bg[1]
            val db = (c and 0xFF) - bg[2]
            val nearBg = (dr * dr + dg * dg + db * db) <= tolSq
            bgLike[p] = nearBg || a <= 16
        }

        // 从四条边界的 bgLike 像素做 BFS，标记“外部背景”
        val outsideBg = BooleanArray(n)
        val stack = ArrayDeque<Int>()
        fun seed(x: Int, y: Int) {
            val k = y * w + x
            if (bgLike[k] && !outsideBg[k]) {
                outsideBg[k] = true
                stack.addLast(k)
            }
        }
        for (x in 0 until w) { seed(x, 0); seed(x, h - 1) }
        for (y in 0 until h) { seed(0, y); seed(w - 1, y) }
        while (stack.isNotEmpty()) {
            val k = stack.removeLast()
            val x = k % w; val y = k / w
            if (x > 0) seed(x - 1, y)
            if (x < w - 1) seed(x + 1, y)
            if (y > 0) seed(x, y - 1)
            if (y < h - 1) seed(x, y + 1)
        }

        // 前景 = 不是“外部可达背景”的像素
        val mask = ByteArray(n)
        for (p in 0 until n) {
            mask[p] = if (outsideBg[p]) 0 else 1
        }
        return mask
    }

    private fun segmentRows(mask: ByteArray, w: Int, h: Int, minSize: Int): List<IntArray> {
        val rowHas = BooleanArray(h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (mask[y * w + x].toInt() == 1) { rowHas[y] = true; break }
            }
        }
        val bands = ArrayList<IntArray>()
        var start = -1
        for (y in 0..h) {
            if (y < h && rowHas[y]) {
                if (start < 0) start = y
            } else {
                if (start >= 0) {
                    if (y - start >= minSize) bands.add(intArrayOf(start, y))
                    start = -1
                }
            }
        }
        return bands
    }

    private fun segmentColumns(mask: ByteArray, w: Int, y0: Int, y1: Int, minSize: Int): List<IntArray> {
        val colHas = BooleanArray(w)
        for (x in 0 until w) {
            for (y in y0 until y1) {
                if (mask[y * w + x].toInt() == 1) { colHas[x] = true; break }
            }
        }
        val bands = ArrayList<IntArray>()
        var start = -1
        for (x in 0..w) {
            if (x < w && colHas[x]) {
                if (start < 0) start = x
            } else {
                if (start >= 0) {
                    if (x - start >= minSize) bands.add(intArrayOf(start, x))
                    start = -1
                }
            }
        }
        return bands
    }

    private fun tightBox(mask: ByteArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): IntArray? {
        var minX = x1; var maxX = x0; var minY = y1; var maxY = y0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (mask[y * w + x].toInt() == 1) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (minX > maxX) return null
        return intArrayOf(minX, maxX + 1, minY, maxY + 1)
    }

    private class Comp(val pixels: HashSet<Int>?, val box: IntArray)

    /** 格子内 BFS 找最大连通域。 */
    private fun largestComponentInCell(
        mask: ByteArray, W: Int, gx0: Int, gx1: Int, gy0: Int, gy1: Int
    ): Comp? {
        val visited = HashSet<Int>()
        var bestSize = 0
        var bestPixels: HashSet<Int>? = null
        var bestBox: IntArray? = null

        for (sy in gy0 until gy1) {
            for (sx in gx0 until gx1) {
                val startKey = sy * W + sx
                if (mask[startKey].toInt() != 1 || visited.contains(startKey)) continue
                val stack = ArrayDeque<Int>()
                stack.addLast(startKey); visited.add(startKey)
                val comp = ArrayList<Int>()
                var minX = sx; var maxX = sx; var minY = sy; var maxY = sy
                while (stack.isNotEmpty()) {
                    val k = stack.removeLast()
                    comp.add(k)
                    val x = k % W; val y = k / W
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    val nb = intArrayOf(x - 1, y, x + 1, y, x, y - 1, x, y + 1)
                    var i = 0
                    while (i < nb.size) {
                        val nx = nb[i]; val ny = nb[i + 1]; i += 2
                        if (nx < gx0 || nx >= gx1 || ny < gy0 || ny >= gy1) continue
                        val nk = ny * W + nx
                        if (mask[nk].toInt() == 1 && !visited.contains(nk)) {
                            visited.add(nk); stack.addLast(nk)
                        }
                    }
                }
                if (comp.size > bestSize) {
                    bestSize = comp.size
                    bestPixels = HashSet(comp)
                    bestBox = intArrayOf(minX, maxX + 1, minY, maxY + 1)
                }
            }
        }
        return if (bestPixels != null && bestBox != null) Comp(bestPixels, bestBox!!) else null
    }

    // ---- 网格均分 + 连通域（对应 gridSliceTight）----

    private fun gridSliceTight(
        px: IntArray, w: Int, h: Int, mask: ByteArray, rows: Int, cols: Int
    ): Result {
        val cw = w / cols
        val ch = h / rows

        val comps = ArrayList<Comp>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val gx0 = c * cw; val gy0 = r * ch
                val gx1 = gx0 + cw; val gy1 = gy0 + ch
                val comp = largestComponentInCell(mask, w, gx0, gx1, gy0, gy1)
                comps.add(comp ?: Comp(null, intArrayOf(gx0, gx1, gy0, gy1)))
            }
        }

        var maxW = 0; var maxH = 0
        comps.forEach {
            val bw = it.box[1] - it.box[0]; val bh = it.box[3] - it.box[2]
            if (bw > maxW) maxW = bw; if (bh > maxH) maxH = bh
        }
        if (maxW <= 0 || maxH <= 0) return Result(emptyList(), rows, cols, "切割失败")

        val frames = comps.map { comp ->
            composeFrame(px, w, mask, comp, maxW, maxH)
        }
        return Result(frames, rows, cols, "网格+连通域 ${rows}×${cols}，共 ${frames.size} 帧")
    }

    /** 把一个连通域裁出并居中到统一画布（对应 gridSliceTight 内部 map）。 */
    private fun composeFrame(
        px: IntArray, w: Int, mask: ByteArray, comp: Comp, maxW: Int, maxH: Int
    ): Bitmap {
        val x0 = comp.box[0]; val x1 = comp.box[1]
        val y0 = comp.box[2]; val y1 = comp.box[3]
        val bw = x1 - x0; val bh = y1 - y0

        val out = IntArray(maxW * maxH) // 全透明
        val offX = (maxW - bw) / 2
        val offY = (maxH - bh) / 2
        for (y in 0 until bh) {
            for (x in 0 until bw) {
                val sk = (y0 + y) * w + (x0 + x)
                val keep = comp.pixels?.contains(sk) ?: (mask[sk].toInt() == 1)
                if (keep) {
                    out[(offY + y) * maxW + (offX + x)] = px[sk]
                }
            }
        }
        return Bitmap.createBitmap(out, maxW, maxH, Bitmap.Config.ARGB_8888)
    }

    // ---- 统一入口（对应 autoSlice）----

    /**
     * @param rows 0=自动
     * @param cols 0=自动
     * @param tol 抠色容差
     * @param minSize 最小实体尺寸（自动检测用）
     */
    fun autoSlice(
        sheet: Bitmap,
        rows: Int,
        cols: Int,
        tol: Int,
        minSize: Int = 12
    ): Result {
        val w = sheet.width
        val h = sheet.height
        val src = sheet.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val bg = estimateBg(px, w, h)
        val mask = buildMask(px, w, h, bg, tol)

        // 模式一：行列都已知 -> 网格均分 + 连通域
        if (rows > 0 && cols > 0) {
            return gridSliceTight(px, w, h, mask, rows, cols)
        }

        // 模式二：自动检测（行 band -> 列 band -> 紧致框）
        var rowBands = segmentRows(mask, w, h, minSize)
        if (rows > 0 && rowBands.size != rows) {
            rowBands = ArrayList<IntArray>().apply {
                val rh = h / rows
                for (r in 0 until rows) add(intArrayOf(r * rh, (r + 1) * rh))
            }
        }
        val boxes = ArrayList<IntArray>()
        for (band in rowBands) {
            val y0 = band[0]; val y1 = band[1]
            for (cb in segmentColumns(mask, w, y0, y1, minSize)) {
                val tb = tightBox(mask, w, cb[0], cb[1], y0, y1)
                if (tb != null) boxes.add(tb)
            }
        }

        // 保底：自动检测失败 -> 均分（默认 2×6，不抠背景保证有画面）
        if (boxes.size < 2) {
            val gridRows = if (rows > 0) rows else 2
            val gridCols = if (cols > 0) cols else 6
            val frames = evenSlice(src, gridRows, gridCols)
            return Result(
                frames, gridRows, gridCols,
                "自动检测失败，已按 ${gridRows}×${gridCols} 均分，共 ${frames.size} 帧"
            )
        }

        var maxW = 0; var maxH = 0
        boxes.forEach {
            val bw = it[1] - it[0]; val bh = it[3] - it[2]
            if (bw > maxW) maxW = bw; if (bh > maxH) maxH = bh
        }

        // 自动检测出的帧：抠背景后紧致居中
        val frames = boxes.map { box ->
            val x0 = box[0]; val x1 = box[1]; val y0 = box[2]; val y1 = box[3]
            val bw = x1 - x0; val bh = y1 - y0
            val out = IntArray(maxW * maxH)
            val offX = (maxW - bw) / 2
            val offY = (maxH - bh) / 2
            for (y in 0 until bh) {
                for (x in 0 until bw) {
                    val sk = (y0 + y) * w + (x0 + x)
                    if (mask[sk].toInt() == 1) {
                        out[(offY + y) * maxW + (offX + x)] = px[sk]
                    }
                }
            }
            Bitmap.createBitmap(out, maxW, maxH, Bitmap.Config.ARGB_8888)
        }

        // 推断列数：用第一行的帧数
        val inferredCols = segmentColumns(
            mask, w, rowBands[0][0], rowBands[0][1], minSize
        ).size.coerceAtLeast(1)
        return Result(
            frames, rowBands.size, inferredCols,
            "检测到 ${rowBands.size} 行，共 ${frames.size} 帧"
        )
    }

    /** 简单均分（保底/兼容）。 */
    fun evenSlice(sheet: Bitmap, rows: Int, cols: Int): List<Bitmap> {
        require(rows > 0 && cols > 0)
        val cw = sheet.width / cols
        val ch = sheet.height / rows
        if (cw <= 0 || ch <= 0) return emptyList()
        val frames = ArrayList<Bitmap>(rows * cols)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                frames.add(Bitmap.createBitmap(sheet, c * cw, r * ch, cw, ch))
            }
        }
        return frames
    }
}