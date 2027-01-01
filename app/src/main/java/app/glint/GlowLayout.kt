package app.glint

/** One glow's layout inputs, kept free of Android/Store access so layout can be unit-tested. */
data class GlowSegSpec(
    val id: String,
    val edge: Int,
    val reversed: Boolean,
    val position: Float,
    val length: Float
)


/**
 * Width of a glow's tap area, perpendicular to the edge, in dp.
 * The visible bloom reaches well beyond the lit bar; the touch target follows the brighter part
 * of that bloom, with a comfortable minimum and a cap so it does not swallow too much of the screen.
 * "Easier to tap glows" widens it further.
 */
fun glowTouchWidthDp(thickDp: Float, bloomDp: Float, wide: Boolean): Float {
    val reach = maxOf(bloomDp * 2.4f + thickDp, thickDp * 2f)
    return if (wide) maxOf(thickDp, 44f, minOf(reach * 0.9f, 56f))
    else maxOf(thickDp, 28f, minOf(reach * 0.65f, 40f))
}

/**
 * Edge and position for a new glow: down the right side, then down the left, always the spot with
 * the fewest glows near it, so adding several apps at once doesn't pile them up.
 */
fun freeSpot(taken: List<Pair<Int, Float>>): Pair<Int, Float> {
    val spots = listOf(1, 0).flatMap { e -> listOf(0.16f, 0.42f, 0.68f, 0.92f).map { e to it } }
    return spots.minByOrNull { (e, p) -> taken.count { it.first == e && kotlin.math.abs(it.second - p) < 0.13f } } ?: spots[0]
}

/** Where the peek panel is placed on screen, in pixels. */
data class PanelPlacement(val x: Int, val y: Int)

private class ShareRun(val ids: List<String>, var from: Float, val len: Float, val step: Float) {
    val end: Float get() = from + (ids.size - 1) * step + len
}

/**
 * Natural ranges of each glow, with overlapping glows on the same edge sharing the spot equally.
 * Pure geometry: [specs] are the glows to lay out, [w]/[h] the current screen size, and [gap] /
 * [minLen] the spacing and minimum length in pixels.
 */
fun layoutSegments(
    specs: List<GlowSegSpec>,
    w: Float,
    h: Float,
    gap: Float,
    minLen: Float
): Map<String, Seg> {
    val out = HashMap<String, Seg>()
    for (edge in 0..3) {
        val primary = if (edge < 2) h else w
        val items = specs.filter { it.edge == edge }.map { g ->
            val len = (g.length * primary).coerceIn(minLen.coerceAtMost(primary), primary)
            val pos = if (g.reversed) 1f - g.position else g.position
            val s = pos.coerceIn(0f, 1f) * (primary - len)
            Triple(g.id, s, s + len)
        }.sortedBy { it.second }
        val shares = ArrayList<ShareRun>()
        var i = 0
        while (i < items.size) {
            var j = i
            val st = items[i].second
            var end = items[i].third
            while (j + 1 < items.size && items[j + 1].second < end) {
                j++
                end = maxOf(end, items[j].third)
            }
            val n = j - i + 1
            if (n == 1) {
                val len = end - st
                val from = st.coerceIn(0f, (primary - len).coerceAtLeast(0f))
                shares.add(ShareRun(listOf(items[i].first), from, len, len))
            } else {
                // share the spot; when it's too short for everyone, shrink the gaps first, then grow the
                // spot (kept on screen), so no glow ever gets a zero or negative length
                val span = end - st
                val g2 = gap.coerceAtMost(((span - n * minLen) / (n - 1)).coerceAtLeast(0f))
                val slice = ((span - g2 * (n - 1)) / n).coerceAtLeast(minLen)
                val total = slice * n + g2 * (n - 1)
                val from = st.coerceIn(0f, (primary - total).coerceAtLeast(0f))
                shares.add(ShareRun((0 until n).map { items[i + it].first }, from, slice, slice + g2))
            }
            i = j + 1
        }
        // grown clusters may now cover a neighbour: push later ones right, then pull all back on screen
        var prevEnd = 0f
        for (s in shares) {
            s.from = maxOf(s.from, prevEnd)
            prevEnd = s.end
        }
        val overflow = prevEnd - primary
        if (overflow > 0f) {
            val shift = minOf(overflow, shares.first().from)
            for (s in shares) s.from -= shift
        }
        for (s in shares) for (k in s.ids.indices) {
            out[s.ids[k]] = Seg(edge, s.from + k * s.step, s.len)
        }
    }
    return out
}

/**
 * Where the panel sits beside its glow: touching the glow's edge, centred on [anchor] along that
 * edge, clamped inside the screen and clear of the status/navigation margins.
 */
fun panelPlacement(
    edge: Int,
    anchor: Float,
    panelW: Int,
    panelH: Int,
    w: Float,
    h: Float,
    margin: Int,
    top: Int,
    bottom: Int
): PanelPlacement {
    fun clamp(v: Float, lo: Int, hi: Int) = v.toInt().coerceIn(lo, maxOf(lo, hi))
    return when (edge) {
        0, 1 -> PanelPlacement(
            x = if (edge == 0) margin else (w - panelW - margin).toInt(),
            y = clamp(anchor - panelH / 2f, top, (h - panelH - bottom).toInt())
        )
        else -> PanelPlacement(
            x = clamp(anchor - panelW / 2f, margin, (w - panelW - margin).toInt()),
            y = if (edge == 2) top else (h - panelH - bottom).toInt().coerceAtLeast(top)
        )
    }
}
