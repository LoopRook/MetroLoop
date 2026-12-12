/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: the cube a front cover turns into in the Cubes look. [cubeFacesInto] fills a reusable [CubeScratch] with no
 * allocation (it is what drawing calls every frame); [cubeFaces] wraps it in lists for tests. The cube is drawn at 232
 * units and scaled down with its cover, so its numbers are in the same space as the flat cover.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import com.metrolist.shared.settings.HomeCubeSides
import com.metrolist.shared.ui.metroloop.home.mixSrgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class FaceKind { FRONT, LEFT, RIGHT, TOP, BACK, GLASS }

/** One face as four screen corners, in the cube's own space (origin at its centre, y down). */
data class CubeFace(
    val kind: FaceKind,
    val corners: List<Offset>,
)

private const val ACRYLIC_COVER_SHARE = 0.8f
private const val MAX_FACES = 7

private val Kinds = FaceKind.entries.toTypedArray()

/** Room for the faces of one cube, filled by [cubeFacesInto] and read back with [kind], [x] and [y]. */
class CubeScratch {
    private val kinds = IntArray(MAX_FACES)
    private val xs = FloatArray(MAX_FACES * 4)
    private val ys = FloatArray(MAX_FACES * 4)
    private val depths = FloatArray(MAX_FACES)
    private val order = IntArray(MAX_FACES)

    /** How many faces are in use. */
    var count = 0
        internal set

    fun kind(i: Int): FaceKind = Kinds[kinds[order[i]]]

    fun x(
        i: Int,
        corner: Int,
    ): Float = xs[order[i] * 4 + corner]

    fun y(
        i: Int,
        corner: Int,
    ): Float = ys[order[i] * 4 + corner]

    internal fun setDepth(
        slot: Int,
        depth: Float,
    ) {
        depths[slot] = depth
    }

    internal fun reset() {
        count = 0
    }

    internal fun put(
        kind: FaceKind,
        depth: Float,
    ): Int {
        val slot = count++
        kinds[slot] = kind.ordinal
        depths[slot] = depth
        return slot
    }

    internal fun setCorner(
        slot: Int,
        corner: Int,
        x: Float,
        y: Float,
    ) {
        xs[slot * 4 + corner] = x
        ys[slot * 4 + corner] = y
    }

    /** Back first, glass last, the rest by depth (farthest first). */
    internal fun sort() {
        for (i in 0 until count) order[i] = i
        for (i in 1 until count) {
            val v = order[i]
            var j = i - 1
            while (j >= 0 && rank(order[j]) > rank(v)) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = v
        }
    }

    private fun rank(slot: Int): Float =
        when (Kinds[kinds[slot]]) {
            FaceKind.BACK -> -1e9f
            FaceKind.GLASS -> 1e9f
            else -> depths[slot]
        }
}

// Local corner signs (x, y, z as -1, 0 or 1 times half the size) for the five real faces, four corners each.
// Order: FRONT, BACK, LEFT, RIGHT, TOP.
private val FaceKindOf = arrayOf(FaceKind.FRONT, FaceKind.BACK, FaceKind.LEFT, FaceKind.RIGHT, FaceKind.TOP)
private val CornerSigns =
    arrayOf(
        intArrayOf(-1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1),
        intArrayOf(1, -1, -1, -1, -1, -1, -1, 1, -1, 1, 1, -1),
        intArrayOf(-1, -1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1),
        intArrayOf(1, -1, 1, 1, -1, -1, 1, 1, -1, 1, 1, 1),
        intArrayOf(-1, -1, -1, 1, -1, -1, 1, -1, 1, -1, -1, 1),
    )
private val Normals = arrayOf(intArrayOf(0, 0, 1), intArrayOf(0, 0, -1), intArrayOf(-1, 0, 0), intArrayOf(1, 0, 0), intArrayOf(0, -1, 0))

/**
 * Fills [out] with the faces of a cube [size] wide, back to front. It turns by [rotateX] then [rotateY] (degrees, as CSS
 * writes them) about its middle; its front plane stands at depth 0 when it does not turn, so the front is exactly
 * [size] wide then. [perspective] is the eye distance in the same units. Plain and Cover art keep only the faces turned
 * toward the viewer; Acrylic keeps the back and both sides too, the cover inside at 80 percent (FRONT) and a glass
 * plane (GLASS) over everything. Allocates nothing.
 */
fun cubeFacesInto(
    out: CubeScratch,
    size: Float,
    rotateX: Float,
    rotateY: Float,
    perspective: Float,
    sides: HomeCubeSides,
) {
    out.reset()
    val h = size / 2f
    val ax = rotateX * PI.toFloat() / 180f
    val ay = rotateY * PI.toFloat() / 180f
    val cx = cos(ax)
    val sx = sin(ax)
    val cy = cos(ay)
    val sy = sin(ay)
    val acrylic = sides == HomeCubeSides.ACRYLIC
    for (f in 0 until 5) {
        val signs = CornerSigns[f]
        val normal = Normals[f]
        // The face's middle is halfway between corners 0 and 2.
        val mx = (signs[0] + signs[6]) * 0.5f * h
        val my = (signs[1] + signs[7]) * 0.5f * h
        val mz = (signs[2] + signs[8]) * 0.5f * h
        val towardViewer =
            worldX(normal[0].toFloat(), normal[2].toFloat(), cy, sy) * (0f - worldX(mx, mz, cy, sy)) +
                worldY(normal[0].toFloat(), normal[1].toFloat(), normal[2].toFloat(), cx, sx, cy, sy) *
                (0f - worldY(mx, my, mz, cx, sx, cy, sy)) +
                worldZ(normal[0].toFloat(), normal[1].toFloat(), normal[2].toFloat(), cx, sx, cy, sy, 0f) *
                (perspective - worldZ(mx, my, mz, cx, sx, cy, sy, h)) > 0f
        if (!towardViewer && !acrylic) continue
        val inner = acrylic && f == 0
        var depth = 0f
        val slot = out.put(FaceKindOf[f], 0f)
        for (c in 0 until 4) {
            val k = if (inner) ACRYLIC_COVER_SHARE else 1f
            val px = signs[c * 3] * h * k
            val py = signs[c * 3 + 1] * h * k
            val pz = if (inner) 0f else signs[c * 3 + 2] * h
            val wz = worldZ(px, py, pz, cx, sx, cy, sy, h)
            val s = perspective / (perspective - wz)
            out.setCorner(slot, c, worldX(px, pz, cy, sy) * s, worldY(px, py, pz, cx, sx, cy, sy) * s)
            depth += wz
        }
        out.depthOf(slot, depth / 4f)
    }
    if (acrylic) {
        val glass = out.put(FaceKind.GLASS, 0f)
        val signs = CornerSigns[0]
        for (c in 0 until 4) {
            val px = signs[c * 3] * h
            val py = signs[c * 3 + 1] * h
            val pz = signs[c * 3 + 2] * h
            val s = perspective / (perspective - worldZ(px, py, pz, cx, sx, cy, sy, h))
            out.setCorner(glass, c, worldX(px, pz, cy, sy) * s, worldY(px, py, pz, cx, sx, cy, sy) * s)
        }
    }
    out.sort()
}

private fun CubeScratch.depthOf(
    slot: Int,
    depth: Float,
) = setDepth(slot, depth)

private fun worldX(
    x: Float,
    z: Float,
    cy: Float,
    sy: Float,
) = x * cy + z * sy

private fun worldY(
    x: Float,
    y: Float,
    z: Float,
    cx: Float,
    sx: Float,
    cy: Float,
    sy: Float,
) = y * cx - (-x * sy + z * cy) * sx

private fun worldZ(
    x: Float,
    y: Float,
    z: Float,
    cx: Float,
    sx: Float,
    cy: Float,
    sy: Float,
    h: Float,
) = y * sx + (-x * sy + z * cy) * cx - h

/** The faces to draw as lists (for tests and one-off use); drawing uses [cubeFacesInto]. */
fun cubeFaces(
    size: Float,
    rotateX: Float,
    rotateY: Float,
    perspective: Float,
    sides: HomeCubeSides,
): List<CubeFace> {
    val scratch = CubeScratch()
    cubeFacesInto(scratch, size, rotateX, rotateY, perspective, sides)
    return List(scratch.count) { i -> CubeFace(scratch.kind(i), List(4) { c -> Offset(scratch.x(i, c), scratch.y(i, c)) }) }
}

private val White = Color.White
private val Black = Color.Black

/** What drawing a cube needs besides the faces, made once per cover and reused every frame. */
class CubeTools(
    unit: Float,
    shadow: Color,
) {
    internal val path = Path()
    internal val matrix = Matrix()
    internal val stroke = Stroke(3f * unit)
    internal val side =
        Brush.linearGradient(
            colorStops =
                arrayOf(0f to Color(0x8CFFFFFF), 0.38f to Color(0x14FFFFFF), 0.62f to Color(0x05FFFFFF), 1f to Color(0x4DFFFFFF)),
            start = Offset.Zero,
            end = Offset(UNIT, UNIT),
        )
    internal val top =
        Brush.linearGradient(listOf(Color(0xA6FFFFFF), Color(0x40FFFFFF)), start = Offset.Zero, end = Offset(0f, UNIT))
    internal val glass =
        Brush.linearGradient(
            colorStops =
                arrayOf(0f to Color(0x73FFFFFF), 0.34f to Color(0x0FFFFFFF), 0.6f to Color(0x00FFFFFF), 1f to Color(0x33FFFFFF)),
            start = Offset.Zero,
            end = Offset(UNIT, UNIT),
        )

    /** A round shadow of radius 1 at the origin, for the floor ellipse. */
    internal val floor = Brush.radialGradient(listOf(shadow, Color.Transparent), Offset.Zero, 1f)
    internal val unitSize = Size(UNIT, UNIT)
}

private const val UNIT = 100f

private fun CubeTools.quad(
    s: CubeScratch,
    i: Int,
): Path {
    path.rewind()
    path.moveTo(s.x(i, 0), s.y(i, 0))
    path.lineTo(s.x(i, 1), s.y(i, 1))
    path.lineTo(s.x(i, 2), s.y(i, 2))
    path.lineTo(s.x(i, 3), s.y(i, 3))
    path.close()
    return path
}

/** Sets the matrix to map the 100 x 100 unit square onto the parallelogram from corner 0 with edges to corners 1 and 3. */
private fun CubeTools.mapUnitTo(
    s: CubeScratch,
    i: Int,
) {
    val m = matrix.values
    m[Matrix.ScaleX] = (s.x(i, 1) - s.x(i, 0)) / UNIT
    m[Matrix.SkewY] = (s.y(i, 1) - s.y(i, 0)) / UNIT
    m[Matrix.SkewX] = (s.x(i, 3) - s.x(i, 0)) / UNIT
    m[Matrix.ScaleY] = (s.y(i, 3) - s.y(i, 0)) / UNIT
    m[Matrix.TranslateX] = s.x(i, 0)
    m[Matrix.TranslateY] = s.y(i, 0)
}

private fun DrawScope.drawPainterOn(
    tools: CubeTools,
    s: CubeScratch,
    i: Int,
    painter: Painter?,
    alpha: Float = 1f,
) {
    if (painter == null) return
    tools.mapUnitTo(s, i)
    withTransform({ transform(tools.matrix) }) {
        with(painter) { draw(tools.unitSize, alpha) }
    }
}

private fun DrawScope.fillUnit(
    tools: CubeTools,
    s: CubeScratch,
    i: Int,
    brush: Brush,
    alpha: Float,
) {
    tools.mapUnitTo(s, i)
    withTransform({ transform(tools.matrix) }) {
        drawRect(brush, size = tools.unitSize, alpha = alpha)
    }
}

/** The floor shadow: a flat ellipse 100 x 16 units on screen, drawn with the origin at the middle of the scope. */
fun DrawScope.drawCubeFloor(
    tools: CubeTools,
    amount: Float,
    centreX: Float,
    centreY: Float,
    radius: Float,
) {
    withTransform({
        translate(centreX, centreY)
        scale(radius, radius * 0.16f, Offset.Zero)
    }) {
        drawCircle(tools.floor, radius = 1f, center = Offset.Zero, alpha = amount)
    }
}

/**
 * Paints the faces in [s] with their origin at the middle of the DrawScope. [sideAlpha] fades every face but the front
 * in (0 flat cover, 1 full cube). [cover] paints the front; [colour] is the cover's own colour for the plain and acrylic
 * sides. Allocates nothing.
 */
fun DrawScope.drawCube(
    s: CubeScratch,
    tools: CubeTools,
    sides: HomeCubeSides,
    cover: Painter?,
    colour: Color,
    sideAlpha: Float,
) {
    withTransform({ translate(size.width / 2f, size.height / 2f) }) {
        for (i in 0 until s.count) {
            val kind = s.kind(i)
            val isCover = kind == FaceKind.FRONT
            val a = if (isCover) 1f else sideAlpha
            if (a <= 0f) continue
            val path = tools.quad(s, i)
            when (sides) {
                HomeCubeSides.PLAIN -> {
                    if (isCover) {
                        clipPath(path) { drawPainterOn(tools, s, i, cover) }
                    } else {
                        val fill =
                            when (kind) {
                                FaceKind.TOP -> mixSrgb(colour, White, 0.55f)
                                FaceKind.RIGHT -> mixSrgb(colour, Black, 0.7f)
                                else -> mixSrgb(colour, Black, 0.8f)
                            }
                        drawPath(path, fill, a)
                    }
                }

                HomeCubeSides.COVER_ART -> {
                    if (isCover) {
                        clipPath(path) { drawPainterOn(tools, s, i, cover) }
                    } else {
                        clipPath(path) { drawPainterOn(tools, s, i, cover, a) }
                        val shade =
                            when (kind) {
                                FaceKind.TOP -> White.copy(alpha = 0.35f)
                                FaceKind.RIGHT -> Black.copy(alpha = 0.45f)
                                else -> Black.copy(alpha = 0.55f)
                            }
                        drawPath(tools.quad(s, i), shade, a)
                    }
                }

                HomeCubeSides.ACRYLIC -> {
                    drawAcrylicFace(tools, s, i, kind, path, cover, colour, a)
                }
            }
        }
    }
}

private fun DrawScope.drawAcrylicFace(
    tools: CubeTools,
    s: CubeScratch,
    i: Int,
    kind: FaceKind,
    path: Path,
    cover: Painter?,
    colour: Color,
    alpha: Float,
) {
    when (kind) {
        FaceKind.FRONT -> {
            clipPath(path) { drawPainterOn(tools, s, i, cover) }
        }

        FaceKind.GLASS -> {
            fillUnit(tools, s, i, tools.glass, alpha)
        }

        FaceKind.TOP -> {
            drawPath(path, colour.copy(alpha = 0.26f), alpha)
            fillUnit(tools, s, i, tools.top, alpha)
            drawPath(tools.quad(s, i), Color(0x80FFFFFF), alpha, tools.stroke)
        }

        else -> {
            drawPath(path, colour.copy(alpha = 0.34f), alpha)
            fillUnit(tools, s, i, tools.side, alpha)
            drawPath(tools.quad(s, i), Color(0x80FFFFFF), alpha, tools.stroke)
        }
    }
}
