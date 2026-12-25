// Adapted from https://github.com/itshedimisawi/vitro, 3384d043, Apache-2.0 (META-INF/vitro/LICENSE).
// SkSL port of GlassShaders.Material and Optics for one rounded rectangle.
// Compose handles clipping, tint and gestures. Skia supplies the blurred input.
package com.auralis.music.ui.glass

object Vitro {
    val enabled = System.getProperty("auralis.vitro", "true").toBoolean()
    const val shader = """
float radiusAt(float2 p, float4 radii) {
    float2 side = p.x < 0.0 ? radii.xw : radii.yz;
    return p.y < 0.0 ? side.x : side.y;
}

float signedDistance(float2 p, float2 halfSize, float4 radii) {
    float r = radiusAt(p, radii);
    float2 q = abs(p) - halfSize + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float2 outward(float2 p, float2 halfSize, float4 radii) {
    float r = radiusAt(p, radii);
    float2 q = abs(p) - halfSize + r;
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    if (q.x > 0.0 && q.y > 0.0) {
        return normalize(q) * s;
    }
    return q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y);
}


uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float density;
uniform float dark;
half4 main(float2 coord) {
    float2 p = coord + offset - size * 0.5;
    float2 dir = outward(p, size * 0.5, cornerRadii);
    float inset = max(-signedDistance(p, size * 0.5, cornerRadii), 0.0);
    float bevel = min(12.0 * density, min(size.x, size.y) * 0.5);
    float slope = 1.0 - clamp(inset / max(bevel, 1.0), 0.0, 1.0);
    float depth = min(26.0 * density, min(size.x, size.y) * 0.75);
    half4 pixel = content.eval(coord - dir * depth * slope * slope * slope);
    float3 color = pixel.rgb + (1.0 - pixel.a) * mix(0.8, 0.09, dark);
    float saturation = 1.1;
    float brightness = 0.5;
    float highlight = 1.0;
    float2 light = float2(0.707107, -0.707107);
    float3 weights = float3(0.2126, 0.7152, 0.0722);
    color = max(mix(float3(dot(color, weights)), color, saturation), 0.0);

    float facing = dot(dir, light);
    float rim = 1.0 - smoothstep(0.75 * density, 1.25 * density, inset);
    float edge = rim * (0.11 + (1.0 - 0.11) * abs(facing)) * highlight;

    // Both materials are worked out and mixed, so glass can change from one to the other.
    float veil = brightness;
    float luma = min(dot(color, weights), 1.0);
    float3 pale = color * (1.0 + veil);
    float3 deep = pale;
    if (veil >= 0.0) {
        pale = mix(color, float3(luma), 0.58 * veil) + veil * (1.32 - 1.34 * luma);
        // Dark glass deepens colours, lifts black a little and holds bright content down.
        float lift = 0.19 * pow(1.0 - luma, 16.0);
        float shade = 1.0 * pow(max(luma - 0.33, 0.0), 1.5);
        float3 vivid = max(mix(float3(luma), color, 1.0 + 0.18 * veil), 0.0);
        deep = max(vivid * (1.0 + 0.08 * veil) + veil * (lift - shade), 0.0);
    }

    // The rim is lit over the veil, working from the colour as it would be shown. What shows
    // through it turns more vivid and brighter: a push toward white for light glass, a glint
    // that is strongest on dark content for dark glass, which only ever adds light.
    float3 paleSeen = min(pale, 1.0);
    float paleLit = clamp(dot(paleSeen, weights), 0.02, 1.0);
    float3 paleVivid = max(mix(float3(paleLit), paleSeen, 1.0 + 0.2 * edge), 0.0);
    pale += paleVivid * (1.0 + 0.91 * edge * (1.0 - paleLit) / paleLit) - paleSeen;
    float3 deepSeen = min(deep, 1.0);
    float deepLit = clamp(dot(deepSeen, weights), 0.02, 1.0);
    float3 deepVivid = max(mix(float3(deepLit), deepSeen, 1.0 + 0.58 * edge), 0.0);
    deep += max(deepVivid * (1.0 + edge * (0.35 + 0.12 / deepLit)) - deepSeen, 0.0);
    color = mix(pale, deep, dark);
    return half4(clamp(color, 0.0, 1.0), 1.0);
}
"""
}
