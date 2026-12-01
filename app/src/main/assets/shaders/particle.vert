// Ash and embers as round point sprites. Positions arrive in screen uv (0..1, origin top-left).
attribute vec2 aPos;
attribute vec3 aAttr;       // x = size in px, y = opacity, z = heat (0 = ash, >0 = ember)
varying vec2 vAttr;
void main() {
    gl_Position = vec4(aPos.x * 2.0 - 1.0, 1.0 - aPos.y * 2.0, 0.0, 1.0);
    gl_PointSize = aAttr.x;
    vAttr = aAttr.yz;
}
