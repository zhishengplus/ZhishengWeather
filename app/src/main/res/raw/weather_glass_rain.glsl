uniform shader uTex;
uniform float2 uResolution;
uniform float uTime;
uniform float uIntensity;
uniform float uAlpha;

float randomCell(float2 v) {
    float3 p = fract(float3(v.xyx) * float3(.1031,.11369,.0973));
    p += dot(p, p.yzx + 23.71);
    return fract((p.x + p.y) * p.z);
}

// xy is the surface normal for refraction, z is the wet mask, w is the lower caustic.
float4 lens(float2 delta, float2 radius, float amount) {
    float2 q = delta / radius;
    float d = dot(q,q);
    float wet = (1.0 - smoothstep(.70,1.0,d)) * amount;
    float caustic = smoothstep(.35,.72,d) * smoothstep(-.12,.7,q.y) * wet;
    return float4(q * (.45 + .55 * smoothstep(.02,.91,d)) * wet,wet,caustic);
}

half4 main(float2 xy) {
    half4 dry = uTex.eval(xy);
    float scale = clamp(uResolution.x * .13,42.0,165.0);
    float2 cell = float2(scale,scale * 2.75);
    float2 id = floor(xy / cell);
    float2 local = fract(xy / cell);
    float a = randomCell(id);
    float b = randomCell(id + 19.3);
    float t = fract(uTime * (.078 + .031*b) + a);
    float released = .30 + .14 * a;
    float s = clamp((t - released) / (1.0 - released),0.0,1.0);
    float travel = .42 * smoothstep(0.0,.40,s) + .58 * smoothstep(.43,1.0,s);
    float2 origin = float2(.20 + .58*b, .06 + .24*randomCell(id + 4.8));
    float2 center = origin + float2(.043 * sin(5.2*travel + a*5.0) * travel, .60*travel);
    float r = scale * (.052 + .045*a + .016*smoothstep(.74,.99,a)) * (.48 + .52*smoothstep(.0,released,t));
    float amount = smoothstep(.0,.12,t)*(1.0 - smoothstep(.87,1.0,t)) *
                   smoothstep(.72 - uIntensity*.52,.89 - uIntensity*.52,b);
    float4 drop = lens((local-center)*cell,float2(r,r*(1.02+.31*s)),amount);
    float2 tile = xy/(scale*.52);
    float2 sid = floor(tile);
    float seed = randomCell(sid+61.1);
    float2 bead = float2(.16+.67*seed,.16+.67*randomCell(sid+45.9));
    float microRadius = (.018+.016*seed)*scale;
    float4 pin = lens((fract(tile)-bead)*scale*.52,float2(microRadius),smoothstep(.58,.92,seed)*(.38+.51*uIntensity));
    float4 water = drop + pin*(1.0-drop.z);
    float track = (1.0-smoothstep(.0,.014,abs(local.x-center.x))) *
                  smoothstep(origin.y,origin.y+.025,local.y)*(1.0-smoothstep(center.y-.04,center.y,local.y))*amount;
    float edge = .68 + .32*smoothstep(.15,.7,abs(xy.x/uResolution.x-.5)*2.0);
    half4 refracted = uTex.eval(clamp(xy - water.xy * scale * .11, float2(0.0), uResolution-1.0));
    float mask = min(1.0,water.z) * uAlpha * edge;
    half4 result = mix(dry,refracted,mask*.9);
    float specular = smoothstep(.20,.65,dot(water.xy,float2(-.61,-.79))) * min(1.0,water.z);
    result.rgb *= 1.0 - mask*(.085+.16*max(0.0,water.x));
    result.rgb += result.a * (.32*water.w + .45*specular + .045*track) * uAlpha * edge;
    return half4(clamp(result.rgb,half3(0.0),half3(result.a)),result.a);
}
