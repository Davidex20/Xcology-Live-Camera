attribute vec2 aPosition;
attribute vec2 aTexture;
attribute float aEdge;
uniform vec2 uScale;
uniform float uMirror;
varying mediump vec2 vTexture;
varying mediump float vEdge;
void main() {
    vec2 clip = vec2((aPosition.x * 2.0 - 1.0) * uMirror, 1.0 - aPosition.y * 2.0);
    gl_Position = vec4(clip * uScale, 0.0, 1.0);
    vTexture = aTexture;
    vEdge = aEdge;
}
