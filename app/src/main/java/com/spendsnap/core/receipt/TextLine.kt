package com.spendsnap.core.receipt

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** A piece of recognised text and its place on the photo in pixels. */
@Serializable
data class TextLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/** Text as it lies on the photo: its corners as x and y, and how far it is turned clockwise in degrees. */
@Serializable
data class PhotoLine(
    val text: String,
    val corners: List<List<Int>>,
    val angle: Float,
)

/**
 * Lays the text of a handheld photo flat, so that a price is level with its label again.
 *
 * First the whole receipt is turned upright. Then each part is levelled on its own, because perspective
 * and curled paper tilt the top and the bottom of a receipt differently.
 */
fun List<PhotoLine>.straighten(): List<TextLine> {
    if (isEmpty()) return emptyList()
    // Long lines have the most reliable angle. A laptop next to the receipt has short ones.
    val angles = sortedByDescending { it.text.length }.take(ANGLE_LINES).map { it.angle }.sorted()
    val turned = angles[angles.size / 2]
    val lines = map { it.turnedBack(turned) }
    val tilts = map { tan(Math.toRadians(degreesBetween(it.angle, turned))) }
    val middle = lines.map { it.left + it.right }.sorted()[size / 2] / 2
    val nearby = (lines.maxOf { it.bottom } - lines.minOf { it.top }) * NEARBY
    return lines.map { line ->
        var weights = 0.0
        var sum = 0.0
        lines.forEachIndexed { index, other ->
            if (abs(tilts[index]) < MAX_TILT && abs(line.top + line.bottom - other.top - other.bottom) / 2 <= nearby) {
                val width = (other.right - other.left).toDouble()
                weights += width
                sum += width * tilts[index]
            }
        }
        val tilt = if (weights > 0) sum / weights else 0.0
        val shift = (tilt * ((line.left + line.right) / 2 - middle)).roundToInt()
        line.copy(top = line.top - shift, bottom = line.bottom - shift)
    }
}

private fun PhotoLine.turnedBack(degrees: Float): TextLine {
    val angle = Math.toRadians(degrees.toDouble())
    val xs = corners.map { (x, y) -> (x * cos(angle) + y * sin(angle)).roundToInt() }
    val ys = corners.map { (x, y) -> (y * cos(angle) - x * sin(angle)).roundToInt() }
    return TextLine(text, xs.min(), ys.min(), xs.max(), ys.max())
}

/** From -180 to 180. */
private fun degreesBetween(
    a: Float,
    b: Float,
): Double = (a - b + 540.0).mod(360.0) - 180

private const val ANGLE_LINES = 9
private const val NEARBY = 0.1
private const val MAX_TILT = 0.3
