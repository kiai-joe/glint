package app.glint

/**
 * Where a glow sits on screen after rotation.
 *
 * @param edge 0 left, 1 right, 2 top, 3 bottom (the glow's own edge)
 * @param rotation 0, 1, 2, 3 for 0°, 90°, 180°, 270° clockwise from natural portrait
 * @param followRotation whether glows stay on the same physical edge when rotated
 * @return the screen edge the glow appears on, and whether the position is measured from the
 *         far end (reversed) of that edge
 */
/** Where a glow sits on screen: which edge, where it starts along that edge, how long it is. */
data class Seg(val edge: Int, val start: Float, val len: Float)

fun screenEdgeForRotation(edge: Int, rotation: Int, followRotation: Boolean): Pair<Int, Boolean> {
    if (!followRotation) return edge to false
    return when (rotation) {
        1 -> when (edge) {
            0 -> 3 to false   // left → bottom
            2 -> 0 to true    // right → top (reversed)
            1 -> 2 to false   // right → bottom
            else -> 1 to true // bottom → right (reversed)
        }
        2 -> when (edge) {
            0 -> 1 to true    // left → right (reversed)
            1 -> 0 to true    // right → left (reversed)
            2 -> 3 to true    // top → bottom (reversed)
            else -> 2 to true // bottom → top (reversed)
        }
        3 -> when (edge) {
            0 -> 2 to true    // left → top (reversed)
            2 -> 1 to false   // right → right
            1 -> 3 to true    // bottom → left (reversed)
            else -> 0 to false // bottom → left
        }
        else -> edge to false
    }
}
