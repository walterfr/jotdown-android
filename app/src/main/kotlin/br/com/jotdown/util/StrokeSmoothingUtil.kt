package br.com.jotdown.util

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class PenTipProfile {
    BALLPOINT,
    FOUNTAIN
}

data class QuadSegment(
    val start: GeomPoint,
    val control: GeomPoint,
    val end: GeomPoint,
    val startPressure: Float,
    val endPressure: Float
)

/**
 * Pure-Kotlin quadratic midpoint Bézier smoothing, corner preservation,
 * quadratic-to-cubic degree elevation (for PDF operators), and point deduplication.
 */
object StrokeSmoothingUtil {

    fun buildQuadraticSegments(
        points: List<Triple<Float, Float, Float>>,
        sharpCornerCosThreshold: Float = 0.25f
    ): List<QuadSegment> {
        if (points.size < 2) return emptyList()
        if (points.size == 2) {
            val p0 = GeomPoint(points[0].first, points[0].second)
            val p1 = GeomPoint(points[1].first, points[1].second)
            val mid = GeomPoint((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
            return listOf(QuadSegment(p0, mid, p1, points[0].third, points[1].third))
        }

        val segments = ArrayList<QuadSegment>(points.size)
        var currStart = GeomPoint(points[0].first, points[0].second)
        var currStartP = points[0].third

        for (i in 1 until points.size - 1) {
            val pPrev = GeomPoint(points[i - 1].first, points[i - 1].second)
            val pi = GeomPoint(points[i].first, points[i].second)
            val pri = points[i].third
            val pNext = GeomPoint(points[i + 1].first, points[i + 1].second)
            val prNext = points[i + 1].third

            val v1x = (pi.x - pPrev.x).toDouble()
            val v1y = (pi.y - pPrev.y).toDouble()
            val v2x = (pNext.x - pi.x).toDouble()
            val v2y = (pNext.y - pi.y).toDouble()
            val len1 = hypot(v1x, v1y)
            val len2 = hypot(v2x, v2y)

            val isSharpCorner = if (len1 > 1e-6 && len2 > 1e-6) {
                val cosAngle = ((v1x * v2x + v1y * v2y) / (len1 * len2)).toFloat()
                cosAngle <= sharpCornerCosThreshold
            } else {
                false
            }

            if (isSharpCorner) {
                val midCtrl = GeomPoint((currStart.x + pi.x) * 0.5f, (currStart.y + pi.y) * 0.5f)
                segments.add(QuadSegment(currStart, midCtrl, pi, currStartP, pri))
                currStart = pi
                currStartP = pri
            } else {
                val mid = GeomPoint((pi.x + pNext.x) * 0.5f, (pi.y + pNext.y) * 0.5f)
                val midP = (pri + prNext) * 0.5f
                segments.add(QuadSegment(currStart, pi, mid, currStartP, midP))
                currStart = mid
                currStartP = midP
            }
        }

        val last = points.last()
        val pLast = GeomPoint(last.first, last.second)
        val prLast = last.third
        val finalCtrl = GeomPoint((currStart.x + pLast.x) * 0.5f, (currStart.y + pLast.y) * 0.5f)
        segments.add(QuadSegment(currStart, finalCtrl, pLast, currStartP, prLast))
        return segments
    }

    fun quadToCubicControlPoints(
        start: GeomPoint,
        control: GeomPoint,
        end: GeomPoint
    ): Pair<GeomPoint, GeomPoint> {
        val c1 = GeomPoint(
            start.x + (2f / 3f) * (control.x - start.x),
            start.y + (2f / 3f) * (control.y - start.y)
        )
        val c2 = GeomPoint(
            end.x + (2f / 3f) * (control.x - end.x),
            end.y + (2f / 3f) * (control.y - end.y)
        )
        return c1 to c2
    }

    /**
     * Computes stroke width multiplier for a pen segment according to [profile].
     * - [PenTipProfile.BALLPOINT]: crisp, uniform feel with light pressure sensitivity.
     * - [PenTipProfile.FOUNTAIN]: expressive pressure + ~40° flat-nib directional taper.
     */
    fun computeStrokeWidthFactor(
        seg: QuadSegment,
        profile: PenTipProfile = PenTipProfile.BALLPOINT
    ): Float {
        val avgP = ((seg.startPressure + seg.endPressure) * 0.5f).coerceIn(0f, 1.5f)
        return when (profile) {
            PenTipProfile.BALLPOINT -> (0.75f + 0.55f * avgP).coerceIn(0.65f, 1.4f)
            PenTipProfile.FOUNTAIN -> {
                val dx = (seg.end.x - seg.start.x).toDouble()
                val dy = (seg.end.y - seg.start.y).toDouble()
                val len = hypot(dx, dy)
                val nibFactor = if (len > 1e-4) {
                    // ~40° nib angle: strokes perpendicular to nib axis are wider, along it thinner.
                    val ux = dx / len
                    val uy = dy / len
                    val nibCos = cos(Math.toRadians(40.0))
                    val nibSin = sin(Math.toRadians(40.0))
                    val cross = abs(ux * nibSin - uy * nibCos).toFloat()
                    0.65f + 0.7f * cross
                } else {
                    1.0f
                }
                ((0.35f + 1.55f * avgP) * nibFactor).coerceIn(0.28f, 2.6f)
            }
        }
    }

    fun deduplicatePoints(
        points: List<Triple<Float, Float, Float>>,
        minDistance: Float = 0.75f
    ): List<Triple<Float, Float, Float>> {
        if (points.size <= 2) return points
        val out = ArrayList<Triple<Float, Float, Float>>(points.size)
        out.add(points[0])
        var lastKept = points[0]
        for (i in 1 until points.size - 1) {
            val pt = points[i]
            val dist = hypot((pt.first - lastKept.first).toDouble(), (pt.second - lastKept.second).toDouble()).toFloat()
            if (dist >= minDistance) {
                out.add(pt)
                lastKept = pt
            }
        }
        out.add(points.last())
        return out
    }
}
