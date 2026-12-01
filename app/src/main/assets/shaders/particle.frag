precision mediump float;
varying vec2 vAttr;
void main() {
    float r = length(gl_PointCoord * 2.0 - 1.0);
    float a = (1.0 - smoothstep(0.15, 1.0, r)) * vAttr.x;
    float heat = vAttr.y;
    if (heat > 0.0) {
        // Embers glow (additive): deep red when cooling, orange-gold when hot, a hotter core.
        vec3 c = mix(vec3(0.55, 0.07, 0.02), vec3(1.0, 0.62, 0.22), heat);
        c += vec3(0.25, 0.18, 0.08) * heat * (1.0 - smoothstep(0.0, 0.45, r));
        gl_FragColor = vec4(c * a, 0.0);
    } else {
        // Ash is matter: a pale grey flake over the image (premultiplied alpha).
        vec3 c = vec3(0.70, 0.72, 0.76);
        gl_FragColor = vec4(c * a, a);
    }
}
