precision mediump float;
uniform sampler2D uImage;
uniform sampler2D uMatte;
uniform float uLayer;
uniform float uStrength;
uniform float uFeather;
uniform float uLightGain;
uniform float uDetail;
uniform vec2 uTexel;
varying mediump vec2 vTexture;
varying mediump float vEdge;
// Eight crowns per arch. Central incisors are wider and flatter than lateral teeth.
vec4 dentalRow(float x, float depth, float gap, float lower) {
    float arc = abs(x - 0.5);
    float c1 = mix(0.132, 0.106, lower);
    float c2 = c1 + mix(0.105, 0.102, lower);
    float c3 = c2 + 0.097;
    float c4 = c3 + 0.085;
    float left = 0.0, right = c1, canine = 0.0;
    if (arc >= c4) { left=c4; right=0.51; }
    else if (arc >= c3) { left=c3; right=c4; canine=0.55; }
    else if (arc >= c2) { left=c2; right=c3; canine=1.0; }
    else if (arc >= c1) { left=c1; right=c2; }
    float local = 2.0 * (arc - left) / (right - left) - 1.0;
    float side = min(1.0, abs(local));
    float exposure = min(mix(0.143, 0.086, lower), gap * mix(0.77, 0.23, lower));
    float crown = exposure * (1.0 - 0.45*arc - 0.12*pow(side, 4.0) - 0.18*canine*side);
    float z = depth / max(0.001, exposure);
    float seam = smoothstep(0.0, 0.07, 1.0 - side);
    float coverage = 1.0 - smoothstep(crown-0.0025, crown+0.0025, depth);
    // Soft contact shadows and a lightly translucent incisal edge.
    float shade = 0.96 - 0.22*arc/0.5 - 0.075*side*side
                    - 0.12*(1.0-smoothstep(0.0,0.38,z)) - 0.12*(1.0-seam) - 0.045*lower;
    float highlight = 0.041*exp(-8.0*(local+0.20)*(local+0.20) - 11.0*(z-0.49)*(z-0.49));
    vec3 enamel = mix(vec3(0.99,0.936,0.84), vec3(0.95,0.945,0.91), smoothstep(0.12,0.94,z));
    return vec4(enamel*shade+highlight, coverage);
}
void main() {
    if (uLayer > 1.5) {
        float gap=max(0.0,vEdge), y=clamp(vTexture.y,0.0,gap);
        vec4 top=dentalRow(vTexture.x,y,gap,0.0);
        vec4 bottom=dentalRow(vTexture.x,gap-y,gap,1.0);
        vec4 teeth=top.a>bottom.a?top:bottom;
        float corner=smoothstep(0.015,0.075,min(vTexture.x,1.0-vTexture.x));
        float lip=smoothstep(0.0,0.006,min(y,gap-y));
        gl_FragColor=vec4(teeth.rgb*uLightGain,teeth.a*uStrength*corner*lip);
        return;
    }
    if (uLayer > 0.5) {
        if (min(vTexture.x,vTexture.y)<0.0 || max(vTexture.x,vTexture.y)>1.0) discard;
        float alpha=texture2D(uMatte,vTexture).r;
        gl_FragColor=vec4(clamp(texture2D(uImage,vTexture).rgb*uLightGain,0.0,1.0),alpha*uStrength);
        return;
    }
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
