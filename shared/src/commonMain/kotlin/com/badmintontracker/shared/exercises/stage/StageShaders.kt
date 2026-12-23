package com.badmintontracker.shared.exercises.stage

/**
 * The look of the drills, written once. GLSL ES and Metal share enough grammar that every line
 * that decides a colour lives in [shading], and each platform adds only its own plumbing:
 * how a vertex is fetched, how a texture is sampled.
 *
 * Both read the same three blocks of `vec4`s that [StageFrame] fills:
 * `s` the scene, `b` three rows per joint, `d` one draw.
 */
object StageShaders {
    /** One GLSL ES 3.00 program. [fragment] is null for the shadow pass, which only writes depth. */
    class Program(val vertex: String, val fragment: String)

    val gles: Map<StageProgram, Program> by lazy {
        mapOf(
            StageProgram.ROOM to Program(glesHead + glesRoomVertex, glesHead + shading + glesRoomFragment),
            StageProgram.SURFACE to Program(glesHead + glesSkin + glesSurfaceVertex, glesHead + shading + glesSurfaceFragment),
            StageProgram.MARK to Program(glesHead + glesMarkVertex, glesHead + shading + glesMarkFragment),
            StageProgram.SURFACE_SHADOW to Program(glesHead + glesSkin + glesSurfaceShadowVertex, glesHead + glesNothing),
            StageProgram.MARK_SHADOW to Program(glesHead + glesMarkShadowVertex, glesHead + glesNothing),
        )
    }

    /** One Metal library with `<name>Vertex` and `<name>Fragment` for each program. */
    val metal: String by lazy { metalHead + shading + metalStages }

    /** Function names in [metal], and the order the Swift painter builds its pipelines in. */
    fun metalName(program: StageProgram): String = when (program) {
        StageProgram.ROOM -> "room"
        StageProgram.SURFACE -> "surface"
        StageProgram.MARK -> "mark"
        StageProgram.SURFACE_SHADOW -> "surfaceShadow"
        StageProgram.MARK_SHADOW -> "markShadow"
    }

    private val shading = """
#define PI 3.14159265

vec3 ink(vec3 c) { return pow(c, vec3(2.2)); }                    // a colour as designers write it, made linear

// Khronos' neutral tone map: keeps the kit's colours true and only rolls off highlights.
vec3 develop(vec3 c) {
    c *= 1.02;
    float x = min(c.r, min(c.g, c.b));
    float offset = x < .08 ? x - 6.25 * x * x : .04;
    c -= offset;
    float peak = max(c.r, max(c.g, c.b));
    if (peak >= .76) {
        float d = .24;
        float p = 1. - d * d / (peak + d - .76);
        c *= p / peak;
        float g = 1. - 1. / (.15 * (peak - p) + 1.);
        c = mix(c, vec3(p), g);
    }
    return pow(clamp(c, 0., 1.), vec3(1. / 2.2));
}

// What the hall gives off: a bright ceiling, darker walls, violet from the floor.
vec3 hall(vec3 r, float blur) {
    vec3 c = mix(vec3(.16, .13, .24), vec3(.52, .52, .56), smoothstep(-.5, .8, r.z));
    float lamps = smoothstep(.82 - blur * .5, .98, r.z) + .7 * smoothstep(.80 - blur * .5, .97, dot(r, vec3(-.62, .55, .56)));
    return c + vec3(1.9, 1.85, 1.75) * lamps * (1. - blur * .72);
}

float lobe(float rough, vec3 n, vec3 v, vec3 l) {
    vec3 h = normalize(v + l);
    float a = rough * rough;
    float nh = max(dot(n, h), 0.);
    float nl = max(dot(n, l), 0.);
    float nv = max(dot(n, v), 1e-3);
    float q = nh * nh * (a * a - 1.) + 1.;
    float vis = .5 / max(mix(2. * nl * nv, nl + nv, a), 1e-3);
    return a * a / (PI * q * q) * vis;
}

vec3 lamp(vec3 base, vec3 f0, float rough, vec3 n, vec3 v, vec4 way, vec3 tint) {
    float nl = max(dot(n, way.xyz), 0.);
    float vh = max(dot(v, normalize(v + way.xyz)), 0.);
    vec3 f = f0 + (1. - f0) * pow(1. - vh, 5.);
    return (base * (1. - f) / PI + f * lobe(rough, n, v, way.xyz)) * tint * way.w * nl;
}

vec3 lit(vec3 albedo, float rough, float metal, float room, vec3 n, vec3 v, float key SCENE) {
    vec3 f0 = mix(vec3(.04), albedo, metal);
    vec3 base = albedo * (1. - metal);
    vec3 c = lamp(base, f0, rough, n, v, s[9], ink(vec3(1., .957, .886))) * key;
    c += lamp(base, f0, rough, n, v, s[10], ink(vec3(.725, .635, 1.)));
    c += lamp(base, f0, rough, n, v, s[11], ink(vec3(.949, .937, 1.)));
    vec3 sky = mix(ink(vec3(.165, .122, .333)), ink(vec3(.812, .776, 1.)), n.z * .5 + .5) * .62;
    c += base * (sky / PI + hall(n, 1.) * .52 * room);
    float nv = max(dot(n, v), 0.);
    vec2 ab = vec2(-1.04, 1.04) * (min((1. - rough) * (1. - rough), exp2(-9.28 * nv)) * (1. - rough) + (.0425 - .0275 * rough)) + vec2(1.04 - .572 * rough, .022 * rough - .04);
    c += hall(reflect(-v, n), rough) * (f0 * ab.x + max(ab.y, 0.)) * .42 * room;
    return c;
}

// Distance fades into the backdrop. Both are colours of the finished picture, so neither goes through the tone map.
vec3 haze(vec3 c, float away) { return mix(c, vec3(.231, .194, .351), clamp((away - 11.) / 19., 0., 1.)); }

// Soft edges come from nine comparisons, each of which the hardware already blends over four texels.
float keyLight(vec3 p, vec3 n SCENE MAP) {
    vec4 q = mat4(s[4], s[5], s[6], s[7]) * vec4(p + n * .022, 1.);
    vec3 u = vec3(q.x * .5 + .5, SHADOW_V(q.y), q.z * .5 + .5 - .0012);
    if (u.x < .01 || u.x > .99 || u.y < .01 || u.y > .99 || u.z > 1.) return 1.;
    float sum = 0.;
    for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++)
        sum += SHADOW(vec3(u.xy + vec2(float(i), float(j)) * (1.45 / 2048.), u.z));
    return sum / 9.;
}

float speckle(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float grain(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3. - 2. * f);
    return mix(mix(speckle(i), speckle(i + vec2(1., 0.)), f.x), mix(speckle(i + vec2(0., 1.)), speckle(i + vec2(1., 1.)), f.x), f.y);
}

// How much of a pixel a painted line covers: exact box filtering, so lines stay crisp and never crawl.
float stripe(float x, float a, float b, float w) { return clamp((min(x + w * .5, b) - max(x - w * .5, a)) / max(w, 1e-5), 0., 1.); }

vec3 floorColour(vec2 p, vec2 w, float court) {
    vec3 outer = ink(vec3(.071, .055, .149));
    if (court < .5) return ink(vec3(.263, .204, .498));
    float L = .04;
    float inside = stripe(p.x, 0., 6.1, w.x) * stripe(p.y, -6.7, 6.7, w.y);
    float apron = stripe(p.x, -1.1, 7.2, w.x) * stripe(p.y, -8., 8., w.y);
    vec3 c = mix(mix(outer, ink(vec3(.153, .122, .314)), apron), ink(vec3(.263, .204, .498)), inside);
    float y = abs(p.y);
    float lines = max(max(stripe(p.x, 0., L, w.x), stripe(p.x, 6.1 - L, 6.1, w.x)), max(stripe(p.x, .46, .46 + L, w.x), stripe(p.x, 5.64 - L, 5.64, w.x)));
    lines = max(lines, max(max(stripe(y, 1.98, 1.98 + L, w.y), stripe(y, 5.94 - L, 5.94, w.y)), stripe(y, 6.7 - L, 6.7, w.y)));
    lines = max(lines, stripe(p.x, 3.05 - L * .5, 3.05 + L * .5, w.x) * step(1.98, y));
    return mix(c, ink(vec3(.945, .933, 1.)), lines * inside);
}

// The ground darkens where a body part comes close to it, whatever the lamps do.
float contact(vec2 p SCENE) {
    float open = 1.;
    for (int i = 0; i < 14; i++) {
        vec4 k = s[18 + i];
        vec2 e = (p - k.xy) / max(k.z, 1e-3);
        open *= 1. - k.w * exp(-dot(e, e) * 2.2);
    }
    return open;
}

vec4 room(vec3 way SCENE MAP) {
    vec3 eye = s[8].xyz;
    vec3 v = normalize(way);
    float h = max(v.z, 0.) * 3.4;
    if (v.z > -1e-4) return vec4(mix(vec3(.105, .090, .161), vec3(.231, .194, .351), exp(-h * h)), 1.);
    float t = -eye.z / v.z;
    vec3 p = eye + v * t;
    vec2 w = fwidth(p.xy);
    vec3 n = vec3(0., 0., 1.);
    float real = s[12].x;                                       // -1 when the room is a left-hander's reflection
    vec2 home = vec2((p.x - s[12].y) * real, p.y);
    vec3 albedo = floorColour(home, w, s[12].z);
    float rough = mix(.55, .66, grain(p.xy * 90.) * clamp(1.4 - length(w) * 90., 0., 1.) + .5 * clamp(length(w) * 90. - .4, 0., 1.));
    float open = contact(p.xy S);
    vec3 c = lit(albedo, rough, 0., open, n, -v, keyLight(p, n S M) SA) * mix(open, 1., .25);
    float off = length(p.xy - s[16].xy);                         // the lamps are aimed at the player
    if (s[12].z > .5) return vec4(haze(develop(c * mix(1., s[16].z, smoothstep(2.4, 9., off))), t), 1.);
    return vec4(mix(develop(c), vec3(.231, .194, .351), smoothstep(1.3, 7., off)), 1.);     // without a court the floor sweeps up into the backdrop
}

vec3 bump(vec3 n, vec3 p, vec2 uv, vec3 map, float scale) {
    vec3 px = dFdx(p), py = dFdy(p);
    vec2 ux = dFdx(uv), uy = dFdy(uv);
    vec3 a = cross(py, n), b = cross(n, px);
    vec3 t = a * ux.x + b * uy.x, u = a * ux.y + b * uy.y;
    float size = max(dot(t, t), dot(u, u));
    if (size < 1e-20) return n;
    float side = dot(cross(px, py), n) < 0. ? -1. : 1.;
    float k = side / sqrt(size);
    vec3 m = map * 2. - 1.;
    return normalize(t * k * m.x * scale - u * k * m.y * scale + n * m.z);
}

// d[3] colour and opacity; d[4] roughness, metal, surroundings, cutout; d[5] normal scale, tiling, has normals, skinned
vec4 surface(vec3 p, vec3 normal, vec2 uv, bool front, vec4 paint, vec3 map SCENE DRAW MAP) {
    vec3 v = s[8].xyz - p;
    float away = length(v);
    v /= away;
    vec3 n = normalize(normal);
    if (front != (s[12].x > 0.)) n = -n;
    if (d[5].z > .5) n = bump(n, p, uv, map, d[5].x);
    float kind = d[4].w, alpha = 1.;
    vec3 albedo = d[3].rgb;
    if (kind > 3.5) {                                            // the net: threads that turn into an even veil far away
        vec2 w = fwidth(uv), f = abs(fract(uv - .5) - .5);
        vec2 l = clamp((.06 - f) / max(w, vec2(1e-4)) + .5, 0., 1.);
        l = mix(l, vec2(.13), smoothstep(.35, 1.1, w));
        alpha = (l.x + l.y - l.x * l.y) * .62;
    } else {
        alpha = paint.a;
        albedo *= ink(paint.rgb / max(paint.a, 1e-3));
        if (kind < .5) alpha = 1.;
        else if (kind < 1.5) { if (alpha < .75) CUT; alpha = 1.; }
        else if (kind > 2.5) alpha *= .85;
    }
    if (alpha < .004) CUT;
    float close = mix(.62, 1., smoothstep(0., .5, p.z + .10 + .25 * max(n.z, 0.)));     // the floor hides the hall from low things
    vec3 c = lit(albedo, d[4].x, d[4].y, d[4].z * close, n, v, keyLight(p, n S M) SA);
    alpha *= d[3].a;
    return vec4(haze(develop(c), away) * alpha, alpha);
}

// Marks are the drawn-on things: the way ahead, footprints, trails, bands and ropes. d[4].w says which.
vec4 mark(vec3 p, vec2 uv, vec4 tint SCENE DRAW) {
    float kind = d[4].w, a = tint.a;
    vec3 c = tint.rgb;
    if (kind < .5) {                                             // arrows flowing along a route; d[3] = head, length, time
        float along = (uv.x * d[3].y + abs(uv.y) * .07) / .26 - d[3].z, x = fract(along);
        float w = fwidth(along) + .02;          // not of x, which jumps where one arrow ends
        a *= smoothstep(0., w, x) * (1. - smoothstep(.52, .52 + w, x)) * smoothstep(d[3].x - .02, d[3].x + .05, uv.x) * smoothstep(.05, .2, uv.x) * (1. - smoothstep(.9, 1., uv.x));
    } else if (kind < 1.5) {                                     // a shoe sole: forefoot, arch, heel
        float y = uv.y, wide = mix(.60, .92, smoothstep(-.35, .30, y)) - .16 * exp(-pow((y + .22) / .26, 2.));
        float middle = .10 * smoothstep(-.4, .5, y) - .16 * smoothstep(.45, 1., y);
        float end = y > .30 ? (y - .30) / .68 : (y < -.62 ? (y + .62) / .36 : 0.);
        float e = length(vec2((uv.x - middle) / wide, end)), w = fwidth(e);
        a *= 1. - smoothstep(1. - w, 1. + w, e);
    } else if (kind < 2.5) {                                     // a ring with a faint disc in it
        float r = length(uv), w = fwidth(r);
        a *= max(smoothstep(.87 - w, .87 + w, r) * (1. - smoothstep(.95 - w, .95 + w, r)), .13 * (1. - smoothstep(.95, .96, r)));
    } else if (kind < 3.5) {                                     // light: a trail that fades at its edges
        a *= 1. - uv.y * uv.y * .35;
    } else {                                                     // a round cord, shaded across its width
        float side = clamp(uv.y, -1., 1.), up = sqrt(1. - side * side);
        c = develop(c * (.30 + 1.05 * up + .5 * pow(up, 24.)));
    }
    return vec4(c * a, a);
}
"""

    private val glesHead = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DShadow;
layout(std140) uniform Scene { vec4 s[32]; };
layout(std140) uniform Draw { vec4 d[16]; };
uniform sampler2DShadow uShadow;
#define SCENE
#define DRAW
#define MAP
#define S
#define M
#define SA
#define CUT discard
#define SHADOW(p) texture(uShadow, p)
#define SHADOW_V(y) ((y) * .5 + .5)
"""

    private val glesSkin = """
layout(std140) uniform Bones { vec4 b[186]; };
layout(location = 0) in vec3 aPlace;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in uvec4 aJoint;
layout(location = 4) in vec4 aWeight;
void posed(out vec3 p, out vec3 n) {
    vec4 x = d[0], y = d[1], z = d[2];
    if (d[5].w > .5) {
        x = vec4(0.); y = vec4(0.); z = vec4(0.);
        for (int i = 0; i < 4; i++) {
            int k = int(aJoint[i]) * 3;
            x += b[k] * aWeight[i]; y += b[k + 1] * aWeight[i]; z += b[k + 2] * aWeight[i];
        }
    }
    vec4 q = vec4(aPlace, 1.);
    p = vec3(dot(x, q), dot(y, q), dot(z, q));
    n = vec3(dot(x.xyz, aNormal), dot(y.xyz, aNormal), dot(z.xyz, aNormal));
    p.x = p.x * s[12].x + s[12].y;
    n.x *= s[12].x;
}
"""

    private val glesRoomVertex = """
out vec3 vWay;
void main() {
    vec2 q = vec2(gl_VertexID == 1 ? 3. : -1., gl_VertexID == 2 ? 3. : -1.);
    vWay = s[15].xyz + s[13].xyz * q.x + s[14].xyz * q.y;
    gl_Position = vec4(q, .9999999, 1.);
}
"""

    // The floor writes its true depth, so a shoe that sinks a few millimetres is hidden by it.
    private val glesRoomFragment = """
in vec3 vWay;
out vec4 colour;
void main() {
    colour = room(vWay);
    vec3 v = normalize(vWay);
    float depth = 1.;
    if (v.z < -1e-4) {
        vec4 q = mat4(s[0], s[1], s[2], s[3]) * vec4(s[8].xyz + v * (-s[8].z / v.z), 1.);
        depth = clamp(q.z / q.w * .5 + .5, 0., 1.);
    }
    gl_FragDepth = depth;
}
"""

    private val glesSurfaceVertex = """
out vec3 vPlace;
out vec3 vNormal;
out vec2 vUv;
void main() {
    posed(vPlace, vNormal);
    vUv = aUv;
    gl_Position = mat4(s[0], s[1], s[2], s[3]) * vec4(vPlace, 1.);
}
"""

    private val glesSurfaceFragment = """
in vec3 vPlace;
in vec3 vNormal;
in vec2 vUv;
out vec4 colour;
uniform sampler2D uPaint;
uniform sampler2D uBump;
void main() {
    vec3 map = texture(uBump, vUv * d[5].y).xyz;
    colour = surface(vPlace, vNormal, vUv, gl_FrontFacing, texture(uPaint, vUv), map);
}
"""

    private val glesMarkVertex = """
layout(location = 0) in vec3 aPlace;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aTint;
out vec3 vPlace;
out vec2 vUv;
out vec4 vTint;
void main() {
    vPlace = vec3(aPlace.x * s[12].x + s[12].y, aPlace.yz);
    vUv = aUv;
    vTint = aTint;
    gl_Position = mat4(s[0], s[1], s[2], s[3]) * vec4(vPlace, 1.);
}
"""

    private val glesMarkFragment = """
in vec3 vPlace;
in vec2 vUv;
in vec4 vTint;
out vec4 colour;
void main() { colour = mark(vPlace, vUv, vTint); }
"""

    private val glesSurfaceShadowVertex = """
void main() {
    vec3 p, n;
    posed(p, n);
    gl_Position = mat4(s[4], s[5], s[6], s[7]) * vec4(p, 1.);
}
"""

    private val glesMarkShadowVertex = """
layout(location = 0) in vec3 aPlace;
void main() { gl_Position = mat4(s[4], s[5], s[6], s[7]) * vec4(aPlace.x * s[12].x + s[12].y, aPlace.yz, 1.); }
"""

    private val glesNothing = """
void main() {}
"""

    private val metalHead = """
#include <metal_stdlib>
using namespace metal;
typedef float2 vec2;
typedef float3 vec3;
typedef float4 vec4;
typedef float4x4 mat4;
constexpr sampler compare(coord::normalized, address::clamp_to_edge, filter::linear, compare_func::less_equal);
constexpr sampler paper(coord::normalized, address::repeat, filter::linear, mip_filter::linear, max_anisotropy(4));
#define SCENE , device const float4 *s
#define DRAW , device const float4 *d
#define MAP , depth2d<float> shadowMap
#define S , s
#define M , shadowMap
#define SA , s
#define CUT discard_fragment()
#define dFdx dfdx
#define dFdy dfdy
#define SHADOW(p) shadowMap.sample_compare(compare, (p).xy, (p).z)
#define SHADOW_V(y) (.5 - (y) * .5)
"""

    // Metal's depth runs from 0 to 1 where GL's runs from -1 to 1; `deep` is the only place that knows.
    private val metalStages = """
struct SkinVertex { packed_float3 place; packed_char4 normal; packed_float2 uv; packed_uchar4 joint; packed_uchar4 weight; };
struct MarkVertex { packed_float3 place; packed_float2 uv; packed_float4 tint; };
struct RoomOut { float4 position [[position]]; float3 way; };
struct SurfaceOut { float4 position [[position]]; float3 place; float3 normal; float2 uv; };
struct MarkOut { float4 position [[position]]; float3 place; float2 uv; float4 tint; };
struct RoomPixel { float4 colour [[color(0)]]; float depth [[depth(any)]]; };
struct Posed { float3 p; float3 n; };

static float4 deep(float4 q) { q.z = (q.z + q.w) * .5; return q; }

static Posed posed(SkinVertex a, device const float4 *s, device const float4 *b, device const float4 *d) {
    float4 x = d[0], y = d[1], z = d[2];
    if (d[5].w > .5) {
        x = 0; y = 0; z = 0;
        for (int i = 0; i < 4; i++) {
            int k = int(a.joint[i]) * 3;
            float w = float(a.weight[i]) / 255.;
            x += b[k] * w; y += b[k + 1] * w; z += b[k + 2] * w;
        }
    }
    float4 q = float4(float3(a.place), 1.);
    float3 m = float3(a.normal[0], a.normal[1], a.normal[2]) / 127.;
    Posed o;
    o.p = float3(dot(x, q), dot(y, q), dot(z, q));
    o.n = float3(dot(x.xyz, m), dot(y.xyz, m), dot(z.xyz, m));
    o.p.x = o.p.x * s[12].x + s[12].y;
    o.n.x *= s[12].x;
    return o;
}

vertex RoomOut roomVertex(uint id [[vertex_id]], device const float4 *s [[buffer(1)]]) {
    float2 q = float2(id == 1 ? 3. : -1., id == 2 ? 3. : -1.);
    RoomOut o;
    o.way = s[15].xyz + s[13].xyz * q.x + s[14].xyz * q.y;
    o.position = float4(q, 1., 1.);
    return o;
}

fragment RoomPixel roomFragment(RoomOut in [[stage_in]], device const float4 *s [[buffer(1)]], depth2d<float> shadowMap [[texture(2)]]) {
    RoomPixel o;
    o.colour = room(in.way, s, shadowMap);
    float3 v = normalize(in.way);
    o.depth = 1.;
    if (v.z < -1e-4) {
        float4 q = deep(float4x4(s[0], s[1], s[2], s[3]) * float4(s[8].xyz + v * (-s[8].z / v.z), 1.));
        o.depth = clamp(q.z / q.w, 0., 1.);
    }
    return o;
}

vertex SurfaceOut surfaceVertex(uint id [[vertex_id]], device const SkinVertex *a [[buffer(0)]], device const float4 *s [[buffer(1)]], device const float4 *b [[buffer(2)]], device const float4 *d [[buffer(3)]]) {
    Posed q = posed(a[id], s, b, d);
    SurfaceOut o;
    o.place = q.p; o.normal = q.n; o.uv = a[id].uv;
    o.position = deep(float4x4(s[0], s[1], s[2], s[3]) * float4(q.p, 1.));
    return o;
}

fragment float4 surfaceFragment(SurfaceOut in [[stage_in]], bool front [[front_facing]], device const float4 *s [[buffer(1)]], device const float4 *d [[buffer(3)]],
                                texture2d<float> paint [[texture(0)]], texture2d<float> bumps [[texture(1)]], depth2d<float> shadowMap [[texture(2)]]) {
    float3 map = bumps.sample(paper, in.uv * d[5].y).xyz;
    return surface(in.place, in.normal, in.uv, front, paint.sample(paper, in.uv), map, s, d, shadowMap);
}

vertex MarkOut markVertex(uint id [[vertex_id]], device const MarkVertex *a [[buffer(0)]], device const float4 *s [[buffer(1)]]) {
    MarkOut o;
    float3 p = a[id].place;
    p.x = p.x * s[12].x + s[12].y;
    o.place = p; o.uv = a[id].uv; o.tint = a[id].tint;
    o.position = deep(float4x4(s[0], s[1], s[2], s[3]) * float4(p, 1.));
    return o;
}

fragment float4 markFragment(MarkOut in [[stage_in]], device const float4 *s [[buffer(1)]], device const float4 *d [[buffer(3)]]) {
    return mark(in.place, in.uv, in.tint, s, d);
}

vertex float4 surfaceShadowVertex(uint id [[vertex_id]], device const SkinVertex *a [[buffer(0)]], device const float4 *s [[buffer(1)]], device const float4 *b [[buffer(2)]], device const float4 *d [[buffer(3)]]) {
    return deep(float4x4(s[4], s[5], s[6], s[7]) * float4(posed(a[id], s, b, d).p, 1.));
}

vertex float4 markShadowVertex(uint id [[vertex_id]], device const MarkVertex *a [[buffer(0)]], device const float4 *s [[buffer(1)]]) {
    float3 p = a[id].place;
    return deep(float4x4(s[4], s[5], s[6], s[7]) * float4(p.x * s[12].x + s[12].y, p.yz, 1.));
}
"""
}

/** What a painter needs one compiled pipeline each for. */
enum class StageProgram { ROOM, SURFACE, MARK, SURFACE_SHADOW, MARK_SHADOW }
