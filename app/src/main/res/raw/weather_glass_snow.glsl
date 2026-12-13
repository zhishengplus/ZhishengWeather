uniform shader uTex;
uniform shader uSnowTex;
uniform float2 uResolution;
uniform float2 uSnowTexWH;
uniform float uAlpha;
uniform float uProgress;
half4 main(float2 xy) {
    half4 surface = uTex.eval(xy);
    float2 uv = xy / uResolution;
    half4 frost = uSnowTex.eval(float2(uv.x,uv.y*.76) * uSnowTexWH);
    float grain = frost.r / max(.001,float(frost.a));
    float reach = .025 + .08 * grain * grain;
    float settling = 1.0 - smoothstep(.0,reach,uv.y);
    float opacity = settling * frost.a * smoothstep(.22,.90,grain) * uAlpha * uProgress;
    float3 crystals = mix(float3(.63,.74,.84),float3(.96,.98,.995),grain) * surface.a;
    return half4(mix(surface.rgb,crystals,opacity*.82),surface.a);
}
