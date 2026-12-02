precision mediump float;
uniform sampler2D uImage;
uniform float uStrength;
uniform float uFeather;
uniform float uLightGain;
uniform float uDetail;
uniform vec2 uTexel;
varying mediump vec2 vTexture;
varying mediump float vEdge;
void main() {
    vec3 color = texture2D(uImage, vTexture).rgb;
    if (uDetail > 0.0) {
        vec3 blur = (texture2D(uImage, vTexture + vec2(uTexel.x, 0.0)).rgb
                   + texture2D(uImage, vTexture - vec2(uTexel.x, 0.0)).rgb
                   + texture2D(uImage, vTexture + vec2(0.0, uTexel.y)).rgb
                   + texture2D(uImage, vTexture - vec2(0.0, uTexel.y)).rgb) * 0.25;
        color += clamp(color - blur, -0.08, 0.08) * uDetail;
    }
    float opacity = uStrength * smoothstep(0.0, max(0.002, uFeather), vEdge);
    gl_FragColor = vec4(clamp(color * uLightGain, 0.0, 1.0), opacity);
}
