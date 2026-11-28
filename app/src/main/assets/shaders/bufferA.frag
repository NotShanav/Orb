#version 300 es

#ifndef HW_PERFORMANCE
#define HW_PERFORMANCE 0
#endif

#ifndef DARK_MODE
#define DARK_MODE 1
#endif

precision highp float;
precision highp int;
precision highp sampler2D;

uniform vec3 iResolution;
uniform float iTime;
uniform int iFrame;
uniform sampler2D iChannel0;
uniform vec3 iChannelResolution[1];
uniform float uTiltX;
uniform float uTiltY;
uniform int uMarchSteps;
uniform float uFit;

out vec4 fragColor;

// LITE profile is the default (battery-first). HW_PERFORMANCE=1 is only set by the
// renderer on high-end devices and raises quality moderately (never to the desktop 5/10).
#if HW_PERFORMANCE == 1
    const float MAX_DISPERSE = 3.0;
    const int MAX_DISPERSE_INT = 3;
    const int MAX_BOUNCE_INT = 4;
#else
    const float MAX_DISPERSE = 2.0;
    const int MAX_DISPERSE_INT = 2;
    const int MAX_BOUNCE_INT = 3;
#endif

#define PI 3.14159265359
#define TAU 6.28318530718
#define PHI 1.618033988749895

#define saturate(x) clamp(x, 0.0, 1.0)

float safePow(float x, float y) {
    return x > 1e-6 ? pow(x, y) : 0.0;
}

void pR(inout vec2 p, float a) {
    p = cos(a) * p + sin(a) * vec2(p.y, -p.x);
}

float smax(float a, float b, float r) {
    vec2 u = max(vec2(r + a, r + b), vec2(0.0));
    return min(-r, max(a, b)) + length(u);
}

float vmax(vec2 v) {
    return max(v.x, v.y);
}

float vmax(vec3 v) {
    return max(max(v.x, v.y), v.z);
}

float fBox(vec2 p, vec2 b) {
    vec2 d = abs(p) - b;
    return length(max(d, vec2(0.0))) + vmax(min(d, vec2(0.0)));
}

float fBox(vec3 p, vec3 b) {
    vec3 d = abs(p) - b;
    return length(max(d, vec3(0.0))) + vmax(min(d, vec3(0.0)));
}

// Rotate on axis
vec3 erot(vec3 p, vec3 ax, float ro) {
    return mix(dot(ax, p) * ax, p, cos(ro)) + sin(ro) * cross(ax, p);
}

float range(float vminVal, float vmaxVal, float value) {
    return clamp((value - vminVal) / (vmaxVal - vminVal), 0.0, 1.0);
}

mat3 rotX(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c);
}

mat3 rotY(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c);
}

mat3 rotZ(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat3(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0);
}

// Spectrum palette
vec3 pal(in float t, in vec3 a, in vec3 b, in vec3 c, in vec3 d) {
    return a + b * cos(6.28318 * (c * t + d));
}

vec3 spectrum(float n) {
    return pal(n, vec3(0.5), vec3(0.5), vec3(1.0), vec3(0.0, 0.33, 0.67));
}

float expImpulse(float x, float k) {
    float h = k * x;
    return h * exp(1.0 - h);
}

//========================================================
// Modelling
//========================================================

float boolSign(float v) {
    return max(0.0, sign(v)) * 2.0 - 1.0;
}

vec3 boolSign(vec3 v) {
    return max(vec3(0.0), sign(v)) * 2.0 - 1.0;
}

vec3 icosahedronVertex(vec3 p) {
    vec3 ap = abs(p);
    vec3 v = vec3(PHI, 1.0, 0.0);
    if (ap.x + ap.z * PHI > dot(ap, v)) v = vec3(1.0, 0.0, PHI);
    if (ap.z + ap.y * PHI > dot(ap, v)) v = vec3(0.0, PHI, 1.0);
    return v * 0.52573111 * boolSign(p);
}

vec3 dodecahedronVertex(vec3 p) {
    vec3 ap = abs(p);
    vec3 v = vec3(PHI);
    vec3 v2 = vec3(0.0, 1.0, PHI + 1.0);
    vec3 v3 = v2.yzx;
    vec3 v4 = v2.zxy;
    if (dot(ap, v2) > dot(ap, v)) v = v2;
    if (dot(ap, v3) > dot(ap, v)) v = v3;
    if (dot(ap, v4) > dot(ap, v)) v = v4;
    return v * 0.35682209 * boolSign(p);
}

const float OUTER = 0.35;
const float INNER = 0.24;

float object(vec3 p) {
    float d = length(p) - OUTER;
    d = max(d, -d - (OUTER - INNER));
    return d;
}

float time;

vec2 map(vec3 p) {
    float scale = 2.5;
    p /= scale;

    float outerBound = length(p) - OUTER;

    #ifdef WOBBLE
        float bound = outerBound - 0.05;
        bound *= scale;
        if (bound > 0.002) {
            return vec2(bound, 0.0);
        }
    #endif

    #ifdef WOBBLE
        float spin = time * (PI * 2.0) * (1.0 / 5.0);
        mat3 trs = rotX(atan(1.0 / PHI)) * rotY(-spin);
        p = trs * p;
    #else
        float spin = time * (PI / 2.0) - 0.15;
        pR(p.xz, spin);
    #endif

    vec3 va = icosahedronVertex(p);
    vec3 vb = dodecahedronVertex(p);

    float side = boolSign(dot(p, cross(va, vb)));
    float r = PI * 2.0 / 5.0 * side;
    vec3 vc = erot(vb, va, r);
    vec3 vd = erot(vb, va, -r);

    float d = 1e9;
    vec3 pp = p;

    for (int i = 0; i < 4; i++) {
        #ifdef WOBBLE
            vec3 dir = normalize(vec3(1.0, 1.0, 0.0));
            dir = dir * transpose(trs);
            float sp = 2.0;
            float t = mod((time - dot(va, dir) / (0.5 * sp)), 1.0);
            float anim = sin(t * PI * 1.0 * sp) * 0.5 + 0.5;
            anim = mix(0.0, 0.05, anim);
            p -= va * anim;
        #else
            float t = mod(time * 2.0 / 3.0 + 0.25 - dot(va.xy, vec2(1.0, -1.0)) / 30.0, 1.0);
            float t2 = clamp(t * 5.0 - 1.7, 0.0, 1.0);
            float explode = 1.0 - safePow(1.0 - t2, 10.0);
            explode *= 1.0 - safePow(t2, 5.0);
            explode += (smoothstep(0.32, 0.34, t) - smoothstep(0.34, 0.5, t)) * 0.05;
            explode *= 1.4;
            t2 = max(t - 0.53, 0.0) * 1.2;
            float wobble = sin(expImpulse(t2, 20.0) * 2.2 + safePow(3.0 * t2, 1.5) * 2.0 * PI * 2.0 - PI) * smoothstep(0.4, 0.0, t2) * 0.2;
            float anim = wobble + explode;
            p -= va * anim / 2.8;
        #endif

        float edgeA = dot(p, normalize(vb - va));
        float edgeB = dot(p, normalize(vc - va));
        float edgeC = dot(p, normalize(vd - va));
        float edge = max(max(edgeA, edgeB), edgeC);
        #ifndef WOBBLE
            edge -= 0.005;
        #endif

        d = min(d, smax(object(p), edge, 0.002));
        p = pp;

        vec3 va2 = va;
        va = vb;
        vb = vc;
        vc = vd;
        vd = va2;
    }

    #ifndef WOBBLE
        float bound = outerBound - 0.002;
        if (bound * scale > 0.002) {
            d = min(d, bound);
        }
    #endif

    return vec2(d * scale, 1.0);
}

//========================================================
// Lighting
//========================================================

const vec3 BGCOL = vec3(0.9, 0.83, 1.0);

float intersectPlane(vec3 rOrigin, vec3 rayDir, vec3 origin, vec3 normalVec, vec3 up, out vec2 uv) {
    float denom = dot(rayDir, normalVec);
    float d = abs(denom) > 1e-6 ? dot(normalVec, (origin - rOrigin)) / denom : -1.0;
    vec3 point = rOrigin + d * rayDir;
    vec3 tangent = cross(normalVec, up);
    vec3 bitangent = cross(normalVec, tangent);
    point -= origin;
    uv = vec2(dot(tangent, point), dot(bitangent, point));
    return max(sign(d), 0.0);
}

mat3 envOrientation;

vec3 light(vec3 origin, vec3 rayDir) {
    origin = -origin;
    rayDir = -rayDir;

    origin *= envOrientation;
    rayDir *= envOrientation;

    vec2 uv;
    vec3 pos = vec3(-6.0);
    float hit = intersectPlane(origin, rayDir, pos, normalize(pos), normalize(vec3(-1.0, 1.0, 0.0)), uv);
    float l = smoothstep(0.75, 0.0, fBox(uv, vec2(0.5, 2.0)) - 1.0);
    l *= smoothstep(6.0, 0.0, length(uv));
    return vec3(l) * hit;
}

vec3 env(vec3 origin, vec3 rayDir) {
    origin = -origin;
    rayDir = -rayDir;

    origin *= envOrientation;
    rayDir *= envOrientation;

    float l = smoothstep(0.0, 1.7, dot(rayDir, vec3(0.5, -0.3, 1.0))) * 0.4;
    return vec3(l) * BGCOL;
}

//========================================================
// Marching
//========================================================

vec3 normal(in vec3 pos) {
    vec3 n = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        vec3 e = 0.5773 * (2.0 * vec3(float(((i + 3) >> 1) & 1), float((i >> 1) & 1), float(i & 1)) - 1.0);
        n += e * map(pos + 0.001 * e).x;
    }
    return normalize(n);
}

struct Hit {
    vec2 res;
    vec3 p;
    float len;
    float steps;
};

Hit march(vec3 origin, vec3 rayDir, float invert, float maxDist, float understep) {
    vec3 p = origin;
    float len = 0.0;
    float dist = 0.0;
    vec2 res = vec2(0.0);
    vec2 candidate = vec2(0.0);
    float steps = 0.0;
    int maxIter = clamp(uMarchSteps, 16, 300);

    for (int i = 0; i < 300; i++) {
        if (i >= maxIter) break;
        len += dist * understep;
        p = origin + len * rayDir;
        candidate = map(p);
        dist = candidate.x * invert;
        steps += 1.0;
        res = candidate;
        if (dist < 0.001) {
            break;
        }
        if (len >= maxDist) {
            len = maxDist;
            res.y = 0.0;
            break;
        }
    }

    return Hit(res, p, len, steps);
}

mat3 sphericalMatrix(vec2 tp) {
    float theta = tp.x;
    float phi = tp.y;
    float cx = cos(theta);
    float cy = cos(phi);
    float sx = sin(theta);
    float sy = sin(phi);
    return mat3(
        cy, -sy * -sx, -sy * cx,
        0.0, cx, sx,
        sy, cy * -sx, cy * cx
    );
}

mat3 calcLookAtMatrix(vec3 ro, vec3 ta, vec3 up) {
    vec3 ww = normalize(ta - ro);
    vec3 uu = normalize(cross(ww, up));
    vec3 vv = normalize(cross(uu, ww));
    return mat3(uu, vv, ww);
}

void mainImage(out vec4 outColor, in vec2 fragCoord) {
    float duration = 10.0 / 3.0;
    #ifdef WOBBLE
        duration = 2.0;
    #endif
    time = mod(iTime / duration, 1.0);

    #if DARK_MODE == 0
        envOrientation = sphericalMatrix(((vec2(81.5, 119.0) / vec2(187.0)) * 2.0 - 1.0) * 2.0);
    #else
        envOrientation = sphericalMatrix((vec2(0.7299465240641712, 0.3048128342245989) * 2.0 - 1.0) * 2.0);
    #endif

    // Auto-fit: normalize by the SHORTER screen side (portrait, landscape, tablets), then zoom out by
    // uFit so the whole orb, including the exploding fragments, stays inside the screen.
    vec2 uv = (2.0 * fragCoord - iResolution.xy) / max(min(iResolution.x, iResolution.y), 1.0) * uFit;

    Hit hit, firstHit;
    vec2 res;
    vec3 p, rayDir, origin, sam, ref, raf, nor;
    float invert, ior, offset, extinctionDist, maxDist, firstLen, bounceCount, wavelength;

    vec3 col = vec3(0.0);
    vec3 bgCol = BGCOL * 0.22;

    invert = 1.0;
    maxDist = 15.0;

    // Rotate camera origin slightly around the orb using smoothed device tilt (yaw/pitch)
    vec3 camOrigin = rotY(uTiltX * 0.36) * rotX(uTiltY * 0.28) * vec3(0.0, 0.0, 9.5);
    mat3 camMat = calcLookAtMatrix(camOrigin, vec3(0.0), vec3(0.0, 1.0, 0.0));
    vec3 camDir = camMat * normalize(vec3(uv * 0.168, 1.0));

    // Cheap early-out: rays that pass farther from the orb than its largest exploded extent
    // can never hit anything, so skip all marching (exact black, far depth).
    if (length(cross(camDir, camOrigin)) > 2.6) {
        outColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    firstHit = march(camOrigin, camDir, invert, maxDist, 0.8);
    firstLen = firstHit.len;

    vec2 noiseRes = max(iChannelResolution[0].xy, vec2(256.0));

    for (int dIdx = 0; dIdx < MAX_DISPERSE_INT; dIdx++) {
        float disperse = float(dIdx);
        invert = 1.0;
        sam = vec3(0.0);

        origin = camOrigin;
        rayDir = camDir;

        extinctionDist = 0.0;
        wavelength = disperse / MAX_DISPERSE;
        float rand = texture(iChannel0, (fragCoord + floor(iTime * 60.0) * 10.0) / noiseRes).r;
        wavelength += (rand * 2.0 - 1.0) * (0.5 / MAX_DISPERSE);

        bounceCount = 0.0;

        for (int bIdx = 0; bIdx < MAX_BOUNCE_INT; bIdx++) {
            float bounce = float(bIdx);
            if (bIdx == 0) {
                hit = firstHit;
            } else {
                hit = march(origin, rayDir, invert, maxDist * 0.5, 1.0);
            }

            res = hit.res;
            p = hit.p;

            if (invert < 0.0) {
                extinctionDist += hit.len;
            }

            // Hit background
            if (res.y == 0.0) {
                break;
            }

            nor = normal(p) * invert;
            ref = reflect(rayDir, nor);

            // Shade
            sam += light(p, ref) * 0.5;
            sam += safePow(max(1.0 - abs(dot(rayDir, nor)), 0.0), 5.0) * 0.1;
            sam *= vec3(0.85, 0.85, 0.98);

            // Refract
            ior = mix(1.2, 1.8, wavelength);
            ior = invert < 0.0 ? ior : 1.0 / ior;
            raf = refract(rayDir, nor, ior);
            bool tif = dot(raf, raf) < 1e-12;
            rayDir = tif ? ref : raf;
            float ndotr = max(abs(dot(rayDir, nor)), 1e-4);
            offset = 0.01 / ndotr;
            origin = p + offset * rayDir;
            invert *= -1.0;

            bounceCount = bounce;
        }

        #if DARK_MODE == 0
            sam += bounceCount == 0.0 ? bgCol : env(p, rayDir);
        #endif

        if (bounceCount == 0.0) {
            col += sam * MAX_DISPERSE * 0.5;
            break;
        } else {
            vec3 extinction = vec3(0.0);
            extinction = 1.0 / (1.0 + (extinction * extinctionDist));
            col += sam * extinction * spectrum(-wavelength + 0.25);
        }
    }

    col /= MAX_DISPERSE;

    outColor = vec4(max(col, vec3(0.0)), range(4.0, 12.0, firstLen));
}

void main() {
    mainImage(fragColor, gl_FragCoord.xy);
}
