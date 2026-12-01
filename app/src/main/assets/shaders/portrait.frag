// Ashen: the portrait plus its living layers, in one pass.
//   - depth-based parallax (the maps' G channel displaces the lookup, near layers move more)
//   - a faint, slowly pulsing ember glow in the cracks (maps R)
//   - stone lids over the eyes, which now and then slowly lift to reveal the silver eyes
//   - a glint that sweeps across the eyes while they are open
//   - blue-grey smoke wisps rising where maps B allows (hair, shoulders; never the face)
// All animation phases arrive pre-wrapped from the CPU so precision never degrades over time.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vUv;

uniform sampler2D uImage;   // the portrait
uniform sampler2D uMaps;    // R crack, G depth, B smoke density
uniform sampler2D uNoise;   // tileable noise, RGB = three independent octaves

uniform vec2 uScale;        // screen uv -> image uv: image = uOffset + vUv * uScale
uniform vec2 uOffset;
uniform vec2 uPar;          // parallax, image uv per unit of depth difference
uniform float uAspect;      // image height / width

uniform vec4 uFlowA;        // smoke wisp layers: xy = layer 1 scroll, zw = layer 2 scroll
uniform vec4 uFlowB;        // xy = smoke presence (fade in/out), zw = curl warp
uniform float uPhase;       // 0..2pi, one turn per 600 s of animation time
uniform float uSmoke;       // smoke opacity (motion level x double-tap thickening)
uniform float uGlow;        // crack glow strength, 0 = off

uniform vec4 uEyes;         // eye centres in image uv: xy left, zw right
uniform vec2 uEyeR;         // eye half-extent in image uv
uniform float uGlint;       // sweep position along the eye, -1 = no glint

uniform sampler2D uLids;    // the eyes closed: two crops (left, right) of stone lids
uniform vec4 uLidR;         // closed-lid half-extent in image uv: xy left, zw right
uniform vec2 uLidBox;       // size of each crop in image uv, centred on the eye
uniform float uOpen;        // 0 = closed, 1 = fully open (eased on the CPU)

const vec3 EMBER = vec3(1.0, 0.40, 0.10);
const vec3 SMOKE = vec3(0.60, 0.68, 0.78);

float glintAt(vec2 uv, vec2 c, float pos, float lum) {
    vec2 q = (uv - c) / uEyeR;
    float inside = 1.0 - smoothstep(0.55, 1.0, dot(q, q));
    float s = (q.x * 0.85 - q.y * 0.5) * 0.5 + 0.5;          // across the eye, slightly diagonal
    float band = exp(-pow((s - pos) / 0.075, 2.0));
    return inside * band * smoothstep(0.30, 0.70, lum);
}

// The lid's edge runs from a low arc (closed: it hides the whole opening) to above the eye (open).
// Above the edge: the stone lid. Just below it: a dark lash line, and a soft shadow on the eye.
vec3 lid(vec3 col, vec2 uv, vec2 c, vec2 r, float slot) {
    vec2 local = (uv - c) / uLidBox + 0.5;
    if (local.x < 0.0 || local.x > 1.0 || local.y < 0.0 || local.y > 1.0) return col;
    vec3 closed = texture2D(uLids, vec2((slot + local.x) * 0.5, local.y)).rgb;
    vec2 q = (uv - c) / r;
    float x2 = q.x * q.x;
    float edge = mix(0.80 - 0.30 * x2, -1.40, uOpen);
    float cover = smoothstep(edge + 0.045, edge - 0.045, q.y);
    col = mix(col, closed, cover);
    float onLid = smoothstep(1.12, 0.88, x2 + edge * edge);       // the edge is within the lid
    float below = q.y - edge;
    float opening = smoothstep(1.0, 0.65, x2 + q.y * q.y);
    float shadow = exp(-below * below / 0.08) * step(0.0, below) * opening * onLid;
    col *= 1.0 - 0.5 * shadow;
    float lash = exp(-pow(below / (0.075 + 0.035 * (1.0 - x2)), 2.0)) * onLid;
    col *= 1.0 - 0.82 * lash;
    return col;
}

void main() {
    vec2 iuv = uOffset + vUv * uScale;
    float depth = texture2D(uMaps, iuv).g;
    vec2 uv = iuv + uPar * (depth - 0.5);

    vec3 maps = texture2D(uMaps, uv).rgb;
    vec3 col = texture2D(uImage, uv).rgb;
    vec2 p = vec2(uv.x, uv.y * uAspect);                       // isotropic: 1 unit = image width

    col = lid(col, uv, uEyes.xy, uLidR.xy, 0.0);
    col = lid(col, uv, uEyes.zw, uLidR.zw, 1.0);

    // Cooling lava in the cracks: strongest in the deepest (darkest) crevices, so it reads as heat
    // from inside the stone rather than paint on it. A slow pulse (~10.5 s) wanders across the face.
    if (uGlow > 0.0) {
        float n = texture2D(uNoise, p * 0.9 + uFlowB.xy * 0.5).b;
        float pulse = 0.5 + 0.5 * sin(uPhase * 57.0 + n * 10.0);
        float lum = dot(col, vec3(0.333));
        float deep = smoothstep(0.42, 0.06, lum);
        float heat = maps.r * (0.25 + 0.75 * pulse) * uGlow;
        vec3 glow = EMBER * heat * (0.25 + 1.6 * deep * deep);
        col += glow * (1.0 - col * 0.6);
    }

    // Eye glint: a narrow band of light crossing the bright parts of each iris.
    if (uGlint > -0.5 && uOpen > 0.5) {
        float lum = dot(col, vec3(0.333));
        float g = glintAt(uv, uEyes.xy, uGlint, lum) + glintAt(uv, uEyes.zw, uGlint - 0.22, lum);
        col += vec3(0.88, 0.93, 1.0) * g * 0.55 * smoothstep(0.6, 1.0, uOpen);
    }

    // Smoke: ridged noise makes thin wisps; a domain warp makes them curl; the field scrolls up.
    // It sits in front of the portrait, so it gets a little extra parallax.
    if (maps.b > 0.01 && uSmoke > 0.0) {
        vec2 sp = p + vec2(uPar.x, uPar.y * uAspect) * 0.35;
        vec2 w = texture2D(uNoise, sp * vec2(0.9, 0.35) + uFlowB.zw).rg - 0.5;
        vec2 q = sp + w * vec2(0.35, 0.6);
        float n1 = texture2D(uNoise, q * vec2(1.7, 0.42) + uFlowA.xy).r;
        float n2 = texture2D(uNoise, q * vec2(2.6, 0.62) + uFlowA.zw).g;
        float r1 = 1.0 - abs(n1 * 2.0 - 1.0);
        float r2 = 1.0 - abs(n2 * 2.0 - 1.0);
        float wisps = pow(r1, 10.0) * 0.8 + pow(r2, 14.0) * 0.5;
        float presence = smoothstep(0.42, 0.75, texture2D(uNoise, sp * vec2(0.6, 0.3) + uFlowB.xy).r);
        float haze = smoothstep(0.35, 0.9, texture2D(uNoise, q * vec2(0.8, 0.35) + uFlowA.xy * 0.7).b);
        float dens = maps.b * (wisps * presence * 0.55 + haze * 0.10);
        float a = clamp(dens * uSmoke, 0.0, 0.55);
        col = mix(col, SMOKE, a);
    }

    gl_FragColor = vec4(col, 1.0);
}
