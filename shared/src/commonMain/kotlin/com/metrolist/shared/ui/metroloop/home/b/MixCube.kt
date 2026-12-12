/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: the cube a front cover turns into in the Cubes look. [cubeFaces] is pure (and tested); [drawCube] paints the
 * faces on one Canvas, never with a stack of rotated layers. The cube is drawn at 232 units and scaled down with its
 * cover, so its numbers are in the same space as the flat cover.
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

private class Corner3(
    val x: Float,
    val y: Float,
    val z: Float,
)

private class FaceDef(
    val kind: FaceKind,
    val corners: List<Corner3>,
    val normal: Corner3,
)

private fun faceDefs(h: Float): List<FaceDef> {
    fun c(
        x: Float,
        y: Float,
        z: Float,
    ) = Corner3(x, y, z)
    return listOf(
        FaceDef(FaceKind.FRONT, listOf(c(-h, -h, h), c(h, -h, h), c(h, h, h), c(-h, h, h)), c(0f, 0f, 1f)),
        FaceDef(FaceKind.BACK, listOf(c(h, -h, -h), c(-h, -h, -h), c(-h, h, -h), c(h, h, -h)), c(0f, 0f, -1f)),
        FaceDef(FaceKind.LEFT, listOf(c(-h, -h, -h), c(-h, -h, h), c(-h, h, h), c(-h, h, -h)), c(-1f, 0f, 0f)),
        FaceDef(FaceKind.RIGHT, listOf(c(h, -h, h), c(h, -h, -h), c(h, h, -h), c(h, h, h)), c(1f, 0f, 0f)),
        FaceDef(FaceKind.TOP, listOf(c(-h, -h, -h), c(h, -h, -h), c(h, -h, h), c(-h, -h, h)), c(0f, -1f, 0f)),
    )
}

/**
 * The faces to draw for a cube [size] wide, back to front. It turns by [rotateX] then [rotateY] (degrees, as CSS
 * writes them) about its middle; its front plane stands at depth 0 when it does not turn, so the front is exactly
 * [size] wide then. [perspective] is the eye distance in the same units. Plain and Cover art show only the faces
 * turned toward the viewer; Acrylic shows the back and both sides too, the cover inside at 80 percent (FRONT) and a
 * glass plane (GLASS) over everything.
 */
fun cubeFaces(
    size: Float,
    rotateX: Float,
    rotateY: Float,
    perspective: Float,
    sides: HomeCubeSides,
): List<CubeFace> {
    val h = size / 2f
    val ax = rotateX * PI.toFloat() / 180f
    val ay = rotateY * PI.toFloat() / 180f
    val cx = cos(ax)
    val sx = sin(ax)
    val cy = cos(ay)
    val sy = sin(ay)
    val acrylic = sides == HomeCubeSides.ACRYLIC

    // Local point to world: turn about Y, then about X, then put the middle h behind the front plane.
    fun worldX(p: Corner3) = p.x * cy + p.z * sy

    fun worldY(p: Corner3) = (p.y * cx) - (-p.x * sy + p.z * cy) * sx

    fun worldZ(p: Corner3) = p.y * sx + (-p.x * sy + p.z * cy) * cx - h

    fun project(p: Corner3): Offset {
        val f = perspective / (perspective - worldZ(p))
        return Offset(worldX(p) * f, worldY(p) * f)
    }

    val faces = ArrayList<Pair<Float, CubeFace>>(6)
    faceDefs(h).forEach { def ->
        val (p0, p2) = def.corners[0] to def.corners[2]
        val centre = Corner3((p0.x + p2.x) / 2f, (p0.y + p2.y) / 2f, (p0.z + p2.z) / 2f)
        val nx = worldX(def.normal)
        val ny = worldY(def.normal)
        val nz = def.normal.y * sx + (-def.normal.x * sy + def.normal.z * cy) * cx
        val towardViewer = nx * (0f - worldX(centre)) + ny * (0f - worldY(centre)) + nz * (perspective - worldZ(centre)) > 0f
        if (!towardViewer && !acrylic) return@forEach
        val corners =
            if (acrylic && def.kind == FaceKind.FRONT) {
                val k = ACRYLIC_COVER_SHARE
                listOf(Corner3(-h * k, -h * k, 0f), Corner3(h * k, -h * k, 0f), Corner3(h * k, h * k, 0f), Corner3(-h * k, h * k, 0f))
            } else {
                def.corners
            }
        val depth = corners.sumOf { worldZ(it).toDouble() }.toFloat() / 4f
        faces += depth to CubeFace(def.kind, corners.map(::project))
    }
    val sorted = faces.sortedBy { it.first }.map { it.second }
    if (!acrylic) return sorted
    val glass = faceDefs(h)[0].corners.map(::project)
    val back = sorted.filter { it.kind == FaceKind.BACK }
    return back + sorted.filter { it.kind != FaceKind.BACK } + CubeFace(FaceKind.GLASS, glass)
}

private val White = Color.White
private val Black = Color.Black

private fun quad(corners: List<Offset>): Path =
    Path().apply {
        moveTo(corners[0].x, corners[0].y)
        for (i in 1 until corners.size) lineTo(corners[i].x, corners[i].y)
        close()
    }

/** Draws [painter] so its box lands on the parallelogram that starts at corner 0 with edges to corners 1 and 3. */
private fun DrawScope.drawPainterOn(
    painter: Painter,
    corners: List<Offset>,
    alpha: Float = 1f,
) {
    val w = 100f
    val h = 100f
    val a = (corners[1] - corners[0]) / w
    val b = (corners[3] - corners[0]) / h
    val m = Matrix()
    m.values[Matrix.ScaleX] = a.x
    m.values[Matrix.SkewY] = a.y
    m.values[Matrix.SkewX] = b.x
    m.values[Matrix.ScaleY] = b.y
    m.values[Matrix.TranslateX] = corners[0].x
    m.values[Matrix.TranslateY] = corners[0].y
    withTransform({ transform(m) }) {
        with(painter) { draw(Size(w, h), alpha) }
    }
}

private fun lineBrush(
    from: Offset,
    to: Offset,
    vararg stops: Pair<Float, Color>,
) = Brush.linearGradient(colorStops = stops, start = from, end = to)

private fun mid(
    a: Offset,
    b: Offset,
) = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)

/**
 * Paints [faces] with their origin at the middle of the DrawScope. [sideAlpha] fades every face but the front in (0
 * flat cover, 1 full cube). [cover] paints the front; [colour] is the cover's own colour for the plain and acrylic sides.
 */
fun DrawScope.drawCube(
    faces: List<CubeFace>,
    sides: HomeCubeSides,
    cover: Painter?,
    colour: Color,
    sideAlpha: Float,
    unit: Float,
) {
    val origin = Offset(size.width / 2f, size.height / 2f)
    withTransform({ translate(origin.x, origin.y) }) {
        faces.forEach { face ->
            val path = quad(face.corners)
            val c = face.corners
            val isCover = face.kind == FaceKind.FRONT
            val a = if (isCover) 1f else sideAlpha
            if (a <= 0f) return@forEach
            when (sides) {
                HomeCubeSides.PLAIN -> {
                    val fill =
                        when (face.kind) {
                            FaceKind.TOP -> mixSrgb(colour, White, 0.55f)
                            FaceKind.RIGHT -> mixSrgb(colour, Black, 0.7f)
                            else -> mixSrgb(colour, Black, 0.8f)
                        }
                    if (isCover) clipPath(path) { cover?.let { drawPainterOn(it, c) } } else drawPath(path, fill, a)
                }

                HomeCubeSides.COVER_ART -> {
                    if (isCover) {
                        clipPath(path) { cover?.let { drawPainterOn(it, c) } }
                    } else {
                        clipPath(path) { cover?.let { drawPainterOn(it, c, a) } }
                        val shade =
                            when (face.kind) {
                                FaceKind.TOP -> White.copy(alpha = 0.35f)
                                FaceKind.RIGHT -> Black.copy(alpha = 0.45f)
                                else -> Black.copy(alpha = 0.55f)
                            }
                        drawPath(path, shade, a)
                    }
                }

                HomeCubeSides.ACRYLIC -> {
                    drawAcrylicFace(face, path, cover, colour, a, unit)
                }
            }
        }
    }
}

private fun DrawScope.drawAcrylicFace(
    face: CubeFace,
    path: Path,
    cover: Painter?,
    colour: Color,
    alpha: Float,
    unit: Float,
) {
    val c = face.corners
    when (face.kind) {
        FaceKind.FRONT -> {
            clipPath(path) { cover?.let { drawPainterOn(it, c) } }
        }

        FaceKind.GLASS -> {
            drawPath(
                path,
                lineBrush(
                    c[0],
                    c[2],
                    0f to Color(0x73FFFFFF),
                    0.34f to Color(0x0FFFFFFF),
                    0.6f to Color(0x00FFFFFF),
                    1f to Color(0x33FFFFFF),
                ),
                alpha,
            )
        }

        FaceKind.TOP -> {
            drawPath(path, colour.copy(alpha = 0.26f), alpha)
            drawPath(path, lineBrush(mid(c[0], c[1]), mid(c[2], c[3]), 0f to Color(0xA6FFFFFF), 1f to Color(0x40FFFFFF)), alpha)
            drawPath(path, Color(0x80FFFFFF), alpha, Stroke(3f * unit))
        }

        else -> {
            drawPath(path, colour.copy(alpha = 0.34f), alpha)
            drawPath(
                path,
                lineBrush(
                    c[0],
                    c[2],
                    0f to Color(0x8CFFFFFF),
                    0.38f to Color(0x14FFFFFF),
                    0.62f to Color(0x05FFFFFF),
                    1f to Color(0x4DFFFFFF),
                ),
                alpha,
            )
            drawPath(path, Color(0x80FFFFFF), alpha, Stroke(3f * unit))
        }
    }
}
