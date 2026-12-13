package com.zhisheng.weather.ui

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import com.zhisheng.weather.model.PrecipitationPhase
import com.zhisheng.weather.ui.components.NaturalLightPalette
import com.zhisheng.weather.ui.components.drawNaturalWaterBead
import kotlin.math.*

internal class RainGlassColors(val light: Boolean, phase: PrecipitationPhase) {
    private val ice = phase == PrecipitationPhase.SNOW || phase == PrecipitationPhase.HAIL
    val glint = if (light) Color.White else Color(0xFFE0FFFA)
    val surface = if (ice) Color(0xFFDAECFA) else if (light) Color(0xFFB4F2DC) else Color(0xFF96EBDA)
    val body = if (ice) Color(0xFF90B9D3) else if (light) Color(0xFF44BBAF) else Color(0xFF268D92)
    val deep = if (ice) Color(0xFF496F8F) else if (light) Color(0xFF207A86) else Color(0xFF114C64)
    val shadow = if (light) Color(0xFF356A75) else Color(0xFF0B2439)
    val rim = if (light) Color(0xFF729B9E) else Color(0xFF81AEB6)
    val bead = NaturalLightPalette(surface, body, deep, glint, surface, body, shadow)
}

/** Section through an open glass vessel. The front, top and refracted light all use the same surface. */
internal class RainGlassPainter(size: Size, private val dp: Float, private val c: RainGlassColors, large: Boolean,
    private val caustics: Bitmap) {
    private val w = size.width
    private val h = size.height
    private val side = min(w * .035f, (if (large) 10f else 7f) * dp)
    private val span = (w - 2f * side).coerceAtLeast(1f)
    private val lip = h * .115f
    private val floor = h - 7f * dp
    private val depth = (floor - lip).coerceAtLeast(1f)
    private val radius = min(16f * dp, depth * .19f)
    private val perspective = min(h * .085f, 17f * dp)
    private val front = FloatArray(65)
    private val back = FloatArray(front.size)
    private val bodyPath = Path()
    private val topPath = Path()
    private val frontEdge = Path()
    private val backEdge = Path()
    private val scratch = Path()
    private val vessel = Path().apply {
        moveTo(side, lip - perspective)
        lineTo(side, floor - radius)
        quadraticTo(side, floor, side + radius, floor)
        lineTo(w - side - radius, floor)
        quadraticTo(w - side, floor, w - side, floor - radius)
        lineTo(w - side, lip - perspective)
        close()
    }
    private val wall = Path().apply {
        moveTo(side, lip); lineTo(side, floor - radius)
        quadraticTo(side, floor, side + radius, floor)
        lineTo(w - side - radius, floor)
        quadraticTo(w - side, floor, w - side, floor - radius)
        lineTo(w - side, lip)
    }
    private val lipPath = Path().apply {
        moveTo(side, lip)
        cubicTo(side + span * .16f, lip + perspective * .65f, side + span * .84f, lip + perspective * .65f, w - side, lip)
    }
    private val glass = Brush.horizontalGradient(listOf(c.rim.copy(alpha = .19f), c.glint.copy(alpha = .07f),
        c.surface.copy(alpha = .025f), c.glint.copy(alpha = .09f), c.rim.copy(alpha = .21f)), side, w - side)
    private val liquid = Brush.verticalGradient(0f to c.surface, .16f to lerp(c.surface, c.body, .59f),
        .49f to c.body, .86f to c.deep, 1f to lerp(c.deep, c.surface, .37f), endY = 1f)
    private val film = Brush.horizontalGradient(listOf(c.deep, c.surface, c.glint, c.surface, c.body, c.deep), side, w - side)
    private val reflection = Brush.horizontalGradient(0f to c.glint.copy(alpha = .28f), .10f to Color.Transparent,
        .21f to c.glint.copy(alpha = .15f), .32f to Color.Transparent, .69f to c.shadow.copy(alpha = .14f),
        .87f to c.glint.copy(alpha = .16f), 1f to Color.Transparent, startX = side, endX = w - side)
    private val count = if (large) 22 else 11
    private val meshColumns = 16
    private val meshRows = 6
    private val vertices = FloatArray((meshColumns + 1) * (meshRows + 1) * 2)
    private val vertexLight = IntArray(vertices.size / 2) { i ->
        val v = (i / (meshColumns + 1)).toFloat() / meshRows
        val gain = (.14f + .83f * v * v + .12f * sin(v * PI.toFloat())).coerceAtMost(1f)
        ((gain * 255).toInt() shl 24) or 0xFFFFFF
    }
    private val opticalPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = if (c.light) 170 else 137
    }
    private val glassBody = Path().apply {
        addPath(wall)
        cubicTo(w - side - span * .16f, lip - perspective * .70f,
            side + span * .16f, lip - perspective * .70f, side, lip)
        close()
    }

    fun DrawScope.drawWater(waves: RainWaterWaves, fill: Float, strength: Float, known: Boolean,
        wet: Boolean, phase: PrecipitationPhase) {
        if (h <= 12f * dp || w <= 12f * dp) return
        val angle = waves.seconds * (2f * PI.toFloat() / 120f)
        val center = floor - depth * fill
        drawPath(glassBody, glass)
        drawOval(c.rim.copy(alpha = .44f), Offset(side, lip - perspective * .52f),
            Size(span, perspective * 1.04f), style = Stroke(.85f * dp))
        if (known) {
            val amp = if (wet) depth * (.014f + .035f * strength) else 0f
            for (i in front.indices) {
                val u = i.toFloat() / front.lastIndex
                val meniscus = max(0f, 1f - min(u, 1f - u) * 20f)
                val swell = sin(8.4f * u - 17f * angle) + .44f * sin(14f * u + 29f * angle)
                val y = center + waves.heights[i] * depth + swell * amp - meniscus * meniscus * min(5f * dp, depth * .055f)
                front[i] = y.coerceIn(lip - perspective * .52f, floor - dp)
                val thickness = min(perspective * (.36f + .64f * sin(PI.toFloat() * u)), (floor - front[i]) * .30f)
                back[i] = front[i] - thickness + amp * .22f * sin(11f * u + 19f * angle)
            }
            trace(frontEdge, front)
            trace(backEdge, back)
            topPath.reset()
            topPath.addPath(backEdge)
            for (i in front.indices.reversed()) topPath.lineTo(x(i), front[i])
            topPath.close()
            bodyPath.reset()
            bodyPath.addPath(frontEdge)
            bodyPath.lineTo(w - side, floor + dp); bodyPath.lineTo(side, floor + dp); bodyPath.close()
            clipPath(vessel) {
                clipPath(bodyPath) {
                    val start = min(front.minOrNull() ?: center, floor - dp)
                    translate(top = start) {
                        scale(1f, floor - start + dp, Offset.Zero) { drawRect(liquid, size = Size(w, 1f)) }
                    }
                    drawRect(reflection)
                    drawCaustics(angle)
                    if (wet && phase != PrecipitationPhase.SNOW && phase != PrecipitationPhase.HAIL) drawBubbles(angle, strength)
                }
                drawPath(topPath, film, alpha = if (wet) .80f else .64f)
                if (waves.rippleAge < 1.4f) drawTouchRings(waves)
                drawPath(backEdge, c.rim.copy(alpha = .72f), style = Stroke(dp))
                drawPath(frontEdge, c.deep.copy(alpha = .76f), style = Stroke(2.6f * dp))
                drawPath(frontEdge, c.glint.copy(alpha = .90f), style = Stroke(1.15f * dp))
                if (wet && phase != PrecipitationPhase.NONE) drawFalling(angle, strength, phase)
            }
        }
        drawPath(wall, c.rim.copy(alpha = .54f), style = Stroke(2.8f * dp))
        translate(left = .45f * dp, top = -1.3f * dp) { drawPath(wall, c.glint.copy(alpha = .84f), style = Stroke(.85f * dp)) }
        drawPath(lipPath, c.rim.copy(alpha = .36f), style = Stroke(2.1f * dp))
        drawPath(lipPath, c.glint.copy(alpha = .82f), style = Stroke(.85f * dp))
        val canSpill = phase == PrecipitationPhase.RAIN || phase == PrecipitationPhase.MIXED ||
            phase == PrecipitationPhase.NONE || phase == PrecipitationPhase.FREEZING_DRIZZLE
        if (wet && canSpill && fill > .79f) drawSpill(angle, fill)
    }

    private fun x(i: Int) = side + span * i / front.lastIndex

    private fun trace(path: Path, row: FloatArray) {
        path.reset(); path.moveTo(side, row[0])
        for (i in 1..row.lastIndex) path.lineTo(x(i), row[i])
    }

    /** Reproject a ray-density texture through the slope of the moving surface towards the glass foot. */
    private fun DrawScope.drawCaustics(angle: Float) {
        var index = 0
        for (row in 0..meshRows) {
            val v = row.toFloat() / meshRows
            for (col in 0..meshColumns) {
                val u = col.toFloat() / meshColumns
                val node = col * front.lastIndex / meshColumns
                val slope = front[(node + 1).coerceAtMost(front.lastIndex)] - front[(node - 1).coerceAtLeast(0)]
                val edge = sin(PI.toFloat() * u)
                val drift = sin(10f * u + 3f * v - 11f * angle) + .55f * cos(6f * v + 13f * angle)
                vertices[index++] = x(node) + edge * (drift * span * .032f + slope * (1f + 2.5f * v))
                val bend = v * (1f - v) * .24f * sin(8f * u + 6f * v + 9f * angle)
                vertices[index++] = front[node] + (floor - front[node]) * (v + bend)
            }
        }
        drawContext.canvas.nativeCanvas.drawBitmapMesh(caustics, meshColumns, meshRows, vertices, 0, vertexLight, 0, opticalPaint)
    }

    private fun DrawScope.drawBubbles(angle: Float, strength: Float) {
        repeat(3 + (count * strength * .52f).toInt()) { i ->
            val rise = (angle * (9 + i % 7) / (2f * PI.toFloat()) + .31f + .618f * i) % 1f
            val u = .04f + .92f * ((.17f + .382f * i) % 1f)
            val surface = front[(u * front.lastIndex).roundToInt()]
            val px = side + span * u + dp * 2f * sin(6f * rise + i)
            val center = Offset(px, surface + (floor - surface) * (1f - rise))
            val r = (.65f + (i % 5) * .22f) * dp
            val fade = sin(PI.toFloat() * rise)
            drawCircle(c.surface.copy(alpha = fade * .52f), r, center, style = Stroke(.55f * dp))
            drawCircle(c.glint.copy(alpha = fade * .75f), r * .37f, center - Offset(.29f * r, .38f * r))
        }
    }

    private fun DrawScope.drawTouchRings(waves: RainWaterWaves) {
        val u = waves.touchX
        val node = (u * front.lastIndex).roundToInt()
        val y = (front[node] + back[node]) * .5f
        clipPath(topPath) {
            for (i in 0..1) {
                val lag = .22f * i
                val age = (waves.rippleAge - lag) / 1.15f
                if (age !in 0f..1f) continue
                val r = (4f * dp + age * span * .25f)
                drawOval(c.glint.copy(alpha = (1f - age) * .85f), Offset(side + span * u - r, y - .15f * r),
                    Size(2f * r, .30f * r), style = Stroke(1.1f * dp))
            }
        }
    }

    private fun DrawScope.drawFalling(angle: Float, strength: Float, phase: PrecipitationPhase) {
        val particles = 3 + (count * strength).toInt()
        for (i in 0 until particles) {
            val u = (.083f + i * .618034f) % 1f
            val node = (u * front.lastIndex).roundToInt()
            val target = back[node] + (front[node] - back[node]) * (.23f + (i * .371f) % .64f)
            val snow = phase == PrecipitationPhase.SNOW || phase == PrecipitationPhase.MIXED && i % 2 == 0
            val hail = phase == PrecipitationPhase.HAIL
            val cycle = if (snow) 34 + i % 9 else 74 + i % 23
            val t = (angle * cycle / (2f * PI.toFloat()) + i * .381966f) % 1f
            val px = side + u * span
            if (t < .63f) {
                val flight = t / .63f
                val y = if (snow) target * flight else target * flight * flight
                val dx = if (snow) 4f * dp * sin(i + flight * 5f) else (1f - flight) * 3f * dp
                val pos = Offset(px + dx, y)
                when {
                    snow -> {
                        val r = (1.6f + (i % 3) * .4f) * dp
                        drawLine(c.glint.copy(alpha = .93f), pos - Offset(r, 0f), pos + Offset(r, 0f), dp)
                        drawLine(c.glint.copy(alpha = .93f), pos - Offset(r * .5f, r), pos + Offset(r * .5f, r), dp)
                        drawLine(c.glint.copy(alpha = .93f), pos - Offset(-r * .5f, r), pos + Offset(-r * .5f, r), dp)
                    }
                    hail -> drawNaturalWaterBead(pos, 2.2f * dp, c.bead, .96f)
                    else -> {
                        val tail = Offset(dp * .48f, -(2.2f + 3f * flight) * dp)
                        drawLine(c.rim.copy(alpha = .70f), pos + tail, pos, 1.5f * dp, StrokeCap.Round)
                        drawLine(c.glint.copy(alpha = .91f), pos + tail * .6f, pos, .8f * dp, StrokeCap.Round)
                    }
                }
            } else if (!snow) {
                val age = (t - .63f) / .37f
                val r = (2f + age * (6f + 8f * strength)) * dp
                val alpha = (1f - age).coerceIn(0f, 1f)
                if (hail) drawNaturalWaterBead(Offset(px + age * 4f * dp,
                    target - 16f * dp * age * (1f - age)), 1.8f * dp, c.bead, alpha)
                else drawOval(c.glint.copy(alpha = alpha * .79f), Offset(px - r, target - r * .20f),
                    Size(r * 2f, r * .40f), style = Stroke(dp))
            }
        }
    }

    /** A bead stretches over the front lip, pinches off, then falls down the outside of the glass. */
    private fun DrawScope.drawSpill(angle: Float, fill: Float) {
        // The outer rivulet crosses the silhouette. Its neck stays attached until the drop separates.
        val edgeWet = (1f - (front.last() - lip).coerceAtLeast(0f) / (.15f * depth)).coerceIn(0f, 1f)
        if (edgeWet > .01f) {
            val t = (angle * 26f / (2f * PI.toFloat()) + .21f) % 1f
            val inner = w - side
            val r = min(3.8f * dp, side * .43f) * (.68f + .32f * edgeWet)
            val px = inner + r * .78f
            val length = (6f * dp + .21f * depth * min(t / .77f, 1f)) * edgeWet
            val y = lip + length
            val neck = r * if (t < .77f) (1f - .74f * t / .77f) else .23f
            scratch.reset(); scratch.moveTo(inner - 2.6f * r, front.last())
            scratch.cubicTo(inner + r, lip - 1.5f * r, px + neck, lip + r, px + neck, y - r)
            scratch.quadraticTo(px + 1.6f * r, y + 1.3f * r, px, y + 1.4f * r)
            scratch.quadraticTo(px - 1.1f * r, y + r, px - neck, y - r)
            scratch.cubicTo(inner, y - 3f * r, inner, lip + r, inner - 2.6f * r, front.last()); scratch.close()
            drawPath(scratch, c.body.copy(alpha = .76f * edgeWet))
            drawPath(scratch, c.glint.copy(alpha = .90f * edgeWet), style = Stroke(.72f * dp))
            val fall = ((t - .77f) / .23f).coerceAtLeast(0f)
            drawNaturalWaterBead(Offset(px, y + depth * .65f * fall * fall), r, c.bead, edgeWet * (1f - fall))
        }
        repeat(2) { i ->
            val u = if (i == 0) .08f else .71f
            val px = side + u * span
            val rimY = lip + 1.95f * perspective * u * (1f - u)
            val head = front[(u * front.lastIndex).roundToInt()]
            val contact = (1f - (head - rimY).coerceAtLeast(0f) / (depth * .105f)).coerceIn(0f, 1f)
            if (contact <= 0f) return@repeat
            val t = (angle * (32 + i * 3) / (2f * PI.toFloat()) + i * .36f) % 1f
            val r = (2.2f + 2f * fill) * dp
            val y = rimY + (3f + 12f * min(t / .70f, 1f)) * dp
            if (t < .70f) {
                scratch.reset(); scratch.moveTo(px - 2.5f * r, rimY)
                scratch.cubicTo(px - r * .35f, rimY + dp, px - r * .70f, y - r, px - r, y)
                scratch.cubicTo(px - r, y + 1.6f * r, px + r, y + 1.6f * r, px + r, y)
                scratch.cubicTo(px + r * .65f, y - r, px + r * .25f, rimY + dp, px + 2.1f * r, rimY)
                scratch.close()
                drawPath(scratch, c.deep.copy(alpha = .65f * contact))
                drawPath(scratch, c.surface.copy(alpha = .84f * contact), style = Stroke(dp))
                drawNaturalWaterBead(Offset(px, y), r * .96f, c.bead, contact)
            } else {
                val drop = (t - .70f) / .30f
                drawNaturalWaterBead(Offset(px, y + depth * .74f * drop * drop), r * (1f - .26f * drop),
                    c.bead, contact * (1f - drop))
            }
        }
    }
}
