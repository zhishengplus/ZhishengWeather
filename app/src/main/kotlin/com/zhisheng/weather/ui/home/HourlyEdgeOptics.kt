package com.zhisheng.weather.ui.home

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asComposeRenderEffect

/** A small optical bevel on the two live exits of the hourly glass viewport. */
@RequiresApi(33)
internal class HourlyEdgeOptics {
    private val shader = RuntimeShader(EDGE_OPTICS)
    private val effects = HourlyEdgeEffectCache { key ->
        shader.setFloatUniform("resolution", key.width, key.height)
        shader.setFloatUniform("edgeWidth", key.edgeWidth)
        shader.setFloatUniform("exits", if (key.hasLeft) 1f else 0f, if (key.hasRight) 1f else 0f)
        RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }

    fun effect(
        width: Float,
        height: Float,
        edgeWidth: Float,
        hasLeft: Boolean,
        hasRight: Boolean,
    ): androidx.compose.ui.graphics.RenderEffect? {
        // An unmeasured layer is not a one-pixel texture. Do not cache an effect
        // with synthetic bounds while Compose is laying out or restoring a card.
        if (!width.isFinite() || !height.isFinite() || !edgeWidth.isFinite() ||
            width <= 0f || height <= 0f || edgeWidth <= 0f) return null
        return effects.get(HourlyEdgeEffectKey(
            width, height, edgeWidth.coerceAtLeast(1f), hasLeft, hasRight,
        ))
    }
}

/** Bounded to the current viewport; size and density changes never reuse stale uniforms. */
internal data class HourlyEdgeEffectKey(
    val width: Float,
    val height: Float,
    val edgeWidth: Float,
    val hasLeft: Boolean,
    val hasRight: Boolean,
)

internal class HourlyEdgeEffectCache<T : Any>(private val create: (HourlyEdgeEffectKey) -> T) {
    private var currentKey: HourlyEdgeEffectKey? = null
    private var currentEffect: T? = null

    fun get(key: HourlyEdgeEffectKey): T {
        currentEffect?.let { if (currentKey == key) return it }
        return create(key).also {
            currentKey = key
            currentEffect = it
        }
    }
}

private const val EDGE_OPTICS = """
uniform shader content;
uniform float2 resolution;
uniform float2 exits;
uniform float edgeWidth;

half4 main(float2 p) {
    // The lip may only displace pixels inside its measured edge bands. If a
    // retained layer and its bounds briefly disagree, pass the remaining content
    // through instead of repeating one boundary column across the whole chart.
    if (p.x < 0.0 || p.x > resolution.x || p.y < 0.0 || p.y > resolution.y ||
        (p.x >= edgeWidth && p.x <= resolution.x - edgeWidth)) {
        return content.eval(p);
    }
    float fromLeft = clamp(p.x / edgeWidth, 0.0, 1.0);
    float fromRight = clamp((resolution.x - p.x) / edgeWidth, 0.0, 1.0);
    float leftCurve = (1.0 - smoothstep(0.0, 1.0, fromLeft)) * exits.x;
    float rightCurve = (1.0 - smoothstep(0.0, 1.0, fromRight)) * exits.y;
    float verticalCurve = 0.78 + 0.22 * cos((p.y / resolution.y - 0.5) * 3.14159265);

    // Re-sample the real forecast layer through the rounded glass lip. The centre is untouched.
    float shift = (leftCurve * leftCurve - rightCurve * rightCurve) * edgeWidth * 0.12 * verticalCurve;
    float sampleX = p.x + shift;
    half4 base = content.eval(float2(sampleX, p.y));

    return base;
}
"""
