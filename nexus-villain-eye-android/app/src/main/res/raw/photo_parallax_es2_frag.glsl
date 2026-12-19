#version 100
precision mediump float;

varying vec2 vUv;

uniform sampler2D uImageTex;
uniform sampler2D uDepthTex;
uniform sampler2D uMaskTex;
uniform sampler2D uBgTex;

uniform vec2 uResolution;
uniform vec2 uImageSize;
uniform vec2 uGaze;
uniform float uTime;
uniform float uParallaxStrength;
uniform float uBlink;
uniform float uQuality;
uniform float uKeepOriginal;
uniform float uCinematicLight;
uniform float uDepthMotion;
uniform float uEyeAnim;
uniform float uPreviewMode;
uniform float uOffsetX;

vec2 computeCoverUv(vec2 screenUv, float overscan) {
    vec2 res = max(uResolution, vec2(1.0));
    vec2 img = max(uImageSize, vec2(1.0));
    float screenAspect = res.x / res.y;
    float imageAspect = img.x / img.y;
    vec2 uv = vec2(screenUv.x, 1.0 - screenUv.y);
    uv = (uv - 0.5) * overscan + 0.5;
    if (screenAspect > imageAspect) {
        uv.y = (uv.y - 0.5) * (imageAspect / screenAspect) + 0.5;
    } else {
        uv.x = (uv.x - 0.5) * (screenAspect / imageAspect) + 0.5;
    }
    uv.x += (uOffsetX - 0.5) * 0.025;
    return uv;
}

void main() {
    if (uKeepOriginal > 0.5 || uPreviewMode > 2.5) {
        gl_FragColor = vec4(texture2D(uImageTex, clamp(computeCoverUv(vUv, 1.0), 0.002, 0.998)).rgb, 1.0);
        return;
    }

    if (uPreviewMode > 0.5 && uPreviewMode < 1.5) {
        float d = texture2D(uDepthTex, clamp(computeCoverUv(vUv, 1.0), 0.002, 0.998)).r;
        vec3 heat = mix(vec3(0.08, 0.02, 0.20), vec3(0.98, 0.22, 0.16), d);
        gl_FragColor = vec4(mix(heat, vec3(0.99, 0.94, 0.58), smoothstep(0.65, 1.0, d)), 1.0);
        return;
    }

    if (uPreviewMode >= 1.5 && uPreviewMode <= 2.5) {
        vec2 uv = clamp(computeCoverUv(vUv, 1.0), 0.002, 0.998);
        vec3 orig = texture2D(uImageTex, uv).rgb;
        float m = texture2D(uMaskTex, uv).r;
        gl_FragColor = vec4(mix(orig * 0.25 + vec3(0.02, 0.05, 0.12), orig, m), 1.0);
        return;
    }

    float strength = clamp(uParallaxStrength, 0.0, 1.5) * 0.052;
    vec2 idle = (uDepthMotion > 0.5) ? vec2(sin(uTime * 0.42), cos(uTime * 0.31)) * 0.16 : vec2(0.0);
    float overscan = max(0.86, 0.96 - strength * 1.6);
    vec2 baseUv = computeCoverUv(vUv, overscan);
    vec2 offset = (uGaze + idle) * vec2(1.0, -1.0) * strength;

    vec2 bgUv = clamp(baseUv + offset * 0.38, 0.002, 0.998);
    vec3 bgCol = texture2D(uBgTex, bgUv).rgb;

    // 5-step depth-based relief shift for ES 2.0 devices
    vec2 curUv = baseUv;
    float curLayer = 0.0;
    float stepD = 0.2;
    vec2 dUv = offset * stepD;
    for (int i = 0; i < 5; i++) {
        float depthHere = 1.0 - texture2D(uDepthTex, clamp(curUv, 0.002, 0.998)).r;
        if (curLayer >= depthHere) break;
        curUv -= dUv;
        curLayer += stepD;
    }
    vec2 midUv = clamp(curUv, 0.002, 0.998);
    vec3 midCol = texture2D(uImageTex, midUv).rgb;
    float midMask = texture2D(uMaskTex, midUv).r;

    vec2 fgUv = clamp(baseUv - offset * 0.68, 0.002, 0.998);
    vec3 fgCol = texture2D(uImageTex, fgUv).rgb;
    float fgMask = texture2D(uMaskTex, fgUv).r;

    vec3 color = mix(bgCol, midCol, smoothstep(0.1, 0.7, midMask) * 0.8);
    color = mix(color, fgCol, smoothstep(0.2, 0.85, fgMask));

    if (uCinematicLight > 0.5) {
        float d = texture2D(uDepthTex, fgUv).r;
        color *= mix(0.85, 1.08, d);
    }

    if (uEyeAnim > 0.5) {
        float lidOpen = mix(1.25, 0.24, clamp(uBlink, 0.0, 1.0));
        color *= mix(0.3, 1.0, smoothstep(lidOpen, lidOpen * 0.65, abs(vUv.y - 0.5) * 2.0));
    }

    gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
