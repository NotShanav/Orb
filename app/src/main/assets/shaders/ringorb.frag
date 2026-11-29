#version 300 es
// "Ring Orb": a central sphere circled by 15 small spheres (ported from a Shadertoy raymarcher).
// Offline Orb changes: AMOLED-black background (no floor, no ambient glow on misses), tilt,
// auto-fit camera (uFit), bounding-sphere shortcut for speed, uActive/uTint remap.
precision highp float;
precision highp int;

uniform vec3 iResolution;
uniform float iTime;
uniform float uActive;
uniform vec3 uTint;
uniform float uTiltX;
uniform float uTiltY;
uniform int uMarchSteps;
uniform float uFit;

out vec4 fragColor;

const vec3 CENTER = vec3(0.0, 0.0, -4.0);
const float BOUND_R = 1.3;      // all spheres (incl. wobble) stay inside this radius around CENTER
const int RING_COUNT = 15;

mat3 gTilt;

mat3 rotXm(float a) {
    float c = cos(a), s = sin(a);
    return mat3(1.0, 0.0, 0.0, 0.0, c, s, 0.0, -s, c);
}

mat3 rotYm(float a) {
    float c = cos(a), s = sin(a);
    return mat3(c, 0.0, -s, 0.0, 1.0, 0.0, s, 0.0, c);
}

// column 0 = color, column 1 = normal, column 2 = (reflectivity, fresnel weight, distance)
mat3 objSphere(vec3 p, float r) {
    float l = length(p);
    vec3 n = p / max(l, 1e-5);
    return mat3(
        0.2, 0.4, 0.2,
        n.x, n.y, n.z,
        0.31, 0.02, l - r
    );
}

void add(inout mat3 ret, mat3 obj) {
    if (obj[2][2] < ret[2][2]) {
        ret = obj;
    }
}

mat3 map(vec3 pw) {
    vec3 q = gTilt * (pw - CENTER);
    float dB = length(q) - BOUND_R;
    mat3 ret = mat3(100.0);
    if (dB > 0.15) {
        // Far from the orb: conservative distance only (no per-sphere work)
        ret[2][2] = dB;
        return ret;
    }
    vec3 p = q + CENTER;
    float t = iTime;
    for (int i = 0; i < RING_COUNT; i++) {
        float ang = (float(i) / float(RING_COUNT)) * 3.1415 * 2.0 + t * 0.1;
        mat3 o = objSphere(
            p + vec3(cos(ang), sin(ang) * -0.5 + sin(t + ang * 10.0) * 0.01, 4.0 + sin(ang)),
            0.1
        );
        add(ret, o);
    }
    add(ret, objSphere(p + vec3(0.0, sin(t * 0.5) * 0.05, 4.0), 0.4));
    return ret;
}

vec3 lighting(vec3 dir) {
    float t = iTime;
    vec3 tintCycle = vec3(
        0.8 + sin(t * 0.21) * 0.5,
        0.8 + sin(t * 0.32 + 103.0) * 0.5,
        0.8 + sin(t * 0.4 + 53.0) * 0.5
    );
    return max(max(0.0, 1.0 + dot(dir, vec3(0.0, 5.0, 0.0))) * tintCycle, vec3(0.4));
}

vec3 rayMarch(vec3 start, vec3 dir, int maxSteps, float minDist, float maxDist) {
    float dist = 0.0;
    float influence = 1.0;
    vec3 moved = vec3(0.0);
    mat3 hit = mat3(0.0);
    int bounces = 0;
    vec3 c = vec3(0.0);
    float give = 0.0;

    for (int s = 0; s < 160; s++) {
        if (s >= maxSteps) break;

        hit = map(start + moved);
        dist = hit[2][2];
        give += dist * 0.001;

        if (dist < minDist + give) {
            give = 0.0;
            vec3 n = vec3(hit[1][0], hit[1][1], hit[1][2]) * gTilt; // back to world space
            float fresnel = pow(max(1.0 - dot(-dir, n), 0.0), 1.45);

            bounces++;
            float alignment = -dot(dir, n);
            dir = normalize(alignment * n + (1.0 - alignment) * dir);
            moved += dir;

            c += influence * vec3(hit[0][0], hit[0][1], hit[0][2]) * lighting(dir);
            influence *= max(hit[2][0], fresnel * hit[2][1]);
            if (influence < 0.01) break;
        }
        if (dist > maxDist) break;
        moved += dir * dist;
    }

    // Only surfaces get ambient light; rays that never touched the orb stay pure black.
    if (bounces > 0) {
        c += influence * lighting(dir);
    }
    return c;
}

void main() {
    gTilt = rotYm(uTiltX * 0.35) * rotXm(uTiltY * 0.28);

    // Auto-fit: shorter screen side spans the view, zoomed out by uFit so the whole ring fits.
    vec2 uv = (2.0 * gl_FragCoord.xy - iResolution.xy) / max(min(iResolution.x, iResolution.y), 1.0) * 0.5 * uFit;

    vec3 cpos = vec3(0.0, 0.0, -4.0);
    float xAng = atan(cpos.z, uv.x - cpos.x);
    float yAng = atan(cpos.z, uv.y - cpos.y);
    vec3 off = normalize(vec3(cos(xAng), cos(yAng), cpos.z));

    vec3 col = rayMarch(vec3(uv.x, uv.y, 0.0), off, clamp(uMarchSteps, 16, 160), 0.001, 4.0);
    col = clamp(col, 0.0, 1.0);

    float a = clamp(uActive, 0.0, 1.0);
    if (a > 0.001) {
        float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
        vec3 warm = l * uTint * 1.2;
        col = mix(col, mix(col, warm, 0.88), a);
        col = clamp(col, 0.0, 1.0);
    }

    if (max(col.r, max(col.g, col.b)) < 1e-4) col = vec3(0.0);
    fragColor = vec4(col, 1.0);
}
