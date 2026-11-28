#version 300 es

precision highp float;
precision highp int;
precision highp sampler2D;

uniform vec3 iResolution;
uniform sampler2D iChannel0;
uniform float uMaxBlurSize;
uniform float uActive;
uniform vec3 uTint;

out vec4 fragColor;

vec2 uPixelSize;
const float uFar = 1.0;
const float GOLDEN_ANGLE = 2.39996323;
const float RAD_SCALE = 1.0;

float getBlurSize(float depth, float focusPoint, float focusScale) {
    float safeDepth = max(depth, 0.001);
    float coc = clamp((1.0 / focusPoint - 1.0 / safeDepth) * focusScale, -1.0, 1.0);
    return abs(coc) * uMaxBlurSize;
}

vec3 depthOfField(vec2 texCoord, float focusPoint, float focusScale) {
    vec4 centerTex = texture(iChannel0, texCoord);
    float centerDepth = centerTex.a * uFar;
    float centerSize = getBlurSize(centerDepth, focusPoint, focusScale);
    vec3 color = centerTex.rgb;

    #ifdef DISABLE_DOF
        return color;
    #endif

    float maxBlur = max(uMaxBlurSize, 0.0);
    if (maxBlur <= 0.01) {
        return color;
    }

    float tot = 1.0;
    float radius = RAD_SCALE;
    float ang = 0.0;
    for (int i = 0; i < 120; i++) {
        if (radius >= maxBlur) break;

        vec2 tc = texCoord + vec2(cos(ang), sin(ang)) * uPixelSize * radius;
        vec4 sampleTex = texture(iChannel0, tc);
        vec3 sampleColor = sampleTex.rgb;
        float sampleDepth = sampleTex.a * uFar;
        float sampleSize = getBlurSize(sampleDepth, focusPoint, focusScale);
        if (sampleDepth > centerDepth) {
            sampleSize = clamp(sampleSize, 0.0, centerSize * 2.0);
        }
        float m = smoothstep(radius - 0.5, radius + 0.5, sampleSize);
        color += mix(color / tot, sampleColor, m);
        tot += 1.0;
        radius += RAD_SCALE / radius;
        ang += GOLDEN_ANGLE;
    }
    return color / tot;
}

vec3 tonemap2(vec3 texColor) {
    texColor /= 2.0;
    texColor *= 16.0;
    vec3 x = max(vec3(0.0), texColor - 0.004);
    return (x * (6.2 * x + 0.5)) / (x * (6.2 * x + 1.7) + 0.06);
}

vec3 safePow3(vec3 c, vec3 p) {
    return vec3(
        c.r > 1e-6 ? pow(c.r, p.r) : 0.0,
        c.g > 1e-6 ? pow(c.g, p.g) : 0.0,
        c.b > 1e-6 ? pow(c.b, p.b) : 0.0
    );
}

void mainImage(out vec4 outColor, in vec2 fragCoord) {
    vec2 res = max(iResolution.xy, vec2(1.0));
    vec2 uv = fragCoord / res;
    uPixelSize = vec2(0.002) / (res / res.y);

    vec3 col = depthOfField(uv, 0.65, 1.0);
    col = max(col, vec3(0.0));
    col = safePow3(col, vec3(1.25)) * 2.5;
    col = tonemap2(col);

    // Offline Orb active-blocking color remap (post-tonemap):
    // Preserves true (0,0,0) AMOLED black and blends luminance-mapped warm glow when active.
    float activeFactor = clamp(uActive, 0.0, 1.0);
    if (activeFactor > 0.001) {
        float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
        vec3 warmCol = l * uTint * 1.2;
        col = mix(col, mix(col, warmCol, 0.88), activeFactor);
    }

    // Clamp true background floor to pure zero so AMOLED pixels remain completely off
    if (max(col.r, max(col.g, col.b)) < 1e-4) {
        col = vec3(0.0);
    }

    outColor = vec4(col, 1.0);
}

void main() {
    mainImage(fragColor, gl_FragCoord.xy);
}
