#version 330
// Phone launchers translate shaders through SPIR-V, always claim this extension, then fail on phones that lack it
#if defined(GL_ARB_conservative_depth) && !defined(GL_SPIRV) && !defined(VULKAN)
#extension GL_ARB_conservative_depth : enable
#define CA_DEPTH
#endif

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

// CatArmor (MIT): see entity.vsh
#if defined(ALPHA_CUTOUT) && defined(NO_OVERLAY) && defined(PER_FACE_LIGHTING)
#define CATARMOR
#moj_import <minecraft:light.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:globals.glsl>
#endif

uniform sampler2D Sampler0;

out vec4 fragColor;
#if defined(CATARMOR) && defined(CA_DEPTH)
layout(depth_greater) out float gl_FragDepth; // lets the GPU skip armor behind walls and bodies before running this shader
#endif

#ifdef CATARMOR
in vec4 caA;
in vec4 caB;
in vec4 caC;
in vec3 caRay;
flat in ivec4 caLimb;
flat in ivec3 caBox;
flat in vec3 caNormal;
flat in vec4 caColor;
flat in vec4 caLight;
flat in vec3 caEye;

int caMask, caShift; // the width of a CatArmor texture is a power of two

ivec3 caBytes(int i) {
    return ivec3(texelFetch(Sampler0, ivec2(i & caMask, i >> caShift), 0).rgb * 255.0 + 0.5);
}

int caRead(int i) {
    ivec3 c = caBytes(i);
    return c.r << 16 | c.g << 8 | c.b;
}

vec3 caRead3(int i) {
    vec3 a = texelFetch(Sampler0, ivec2(i & caMask, i >> caShift), 0).rgb * 255.0, b = texelFetch(Sampler0, ivec2(i + 1 & caMask, i + 1 >> caShift), 0).rgb * 255.0;
    return floor(vec3(a.r * 256.0 + a.g, a.b * 256.0 + b.r, b.g * 256.0 + b.b) + 0.5);
}

vec3 caTurn(vec4 q, vec3 v) {
    return v + 2.0 * cross(q.xyz, cross(q.xyz, v) + q.w * v);
}

// Texel under a point of a box face. p runs from -1 to 1 across the box. Alpha 0 when there is nothing.
vec4 caFace(int cube, int side, vec3 p) {
    int at = cube + 8 + side * 4;
    int info = caRead(at + 3);
    if (info == 0) return vec4(0.0);
    p = clamp(p * 0.5 + 0.5, 0.0, 0.99999);
    vec2 st = vec2(side == 0 ? p.z : side == 1 ? 1.0 - p.z : side == 4 ? 1.0 - p.x : p.x, side == 2 ? 1.0 - p.z : side == 3 ? p.z : 1.0 - p.y);
    if ((info & 1) == 1) st = st.yx;
    int spot = caRead(at), a = caRead(at + 1), b = caRead(at + 2);
    vec2 from = vec2(a >> 12, a & 4095) / 16.0, to = vec2(b >> 12, b & 4095) / 16.0;
    ivec2 size = max(ivec2(ceil(max(from, to))), ivec2(1));
    ivec2 texel = clamp(ivec2(floor(mix(from, to, st))), ivec2(0), size - 1);
    int frames = info >> 9;
    int frame = int(floor(GameTime * 24000.0 + 0.01)) / max(info >> 1 & 255, 1) % frames;
    int columns = min(frames, (textureSize(Sampler0, 0).x - (spot >> 12)) / size.x);
    return texelFetch(Sampler0, ivec2(spot >> 12, spot & 4095) + texel + ivec2(frame % columns, frame / columns) * size, 0);
}

vec4 caFragment() {
    int limb = caLimb.x >> 1, piece = caLimb.y;
    bool isTop = (caLimb.x & 1) == 0, mirrored = limb == 2, arm = piece == 0 && limb > 0;
    float inflate = piece == 1 ? 0.5 : 1.0;
    if (limb > 0 && piece > 0) inflate -= 0.1;

    // Limb axes from the corners of the face. Units: one Blockbench pixel. Origin: pivot of the bone.
    vec2 size = vec2(limb == 0 ? 8.0 : 4.0, 4.0) + 2.0 * inflate;
    vec3 p0 = caA.xyz / caA.w, p2 = caC.xyz / caC.w, diagonal = p2 - p0, edge;
    if (abs(caB.w) > 0.002) {
        vec3 third = caB.xyz / caB.w;
        edge = caB.w > 0.0 ? third - p0 : p2 - third;
    } else { // on the seam between the two triangles the third corner is lost: rebuild it from the normal
        edge = size.x * (size.x * diagonal + size.y * cross(diagonal, normalize(caNormal))) / dot(size, size);
    }
    vec3 axisX = edge * (mirrored ? -1.0 : 1.0) / size.x;
    vec3 axisZ = (diagonal - edge) * (isTop != mirrored ? -1.0 : 1.0) / size.y;
    float scale = dot(axisX, axisX);
    vec3 axisY = normalize(cross(axisZ, axisX)) * sqrt(scale);
    if (dot(axisY, caNormal) * (isTop ? 1.0 : -1.0) < 0.0) axisY = -axisY; // the inventory draws players mirrored in depth
    vec3 middle = vec3(arm ? (mirrored ? -1.0 : 1.0) : 0.0, (arm ? 2.0 : 0.0) + (isTop ? inflate : -12.0 - inflate), 0.0);
    vec3 origin = (p0 + p2) * 0.5 - axisX * middle.x - axisY * middle.y;

    bool flatView = ProjMat[2][3] == 0.0;
    vec3 eye = flatView ? caRay : caEye;
    vec3 ray = normalize(flatView ? caEye : caRay);
    vec3 o = vec3(dot(eye - origin, axisX), dot(eye - origin, axisY), dot(eye - origin, axisZ)) / scale;
    vec3 d = vec3(dot(ray, axisX), dot(ray, axisY), dot(ray, axisZ)) / scale;
    d = mix(d, vec3(1e-7), lessThan(abs(d), vec3(1e-7)));

    vec3 low = vec3(caBox >> 12) / 16.0 - 128.0, high = vec3(caBox & 4095) / 16.0 - 128.0;
    vec3 inverted = 1.0 / d, a = (low - o) * inverted, b = (high - o) * inverted, enter = min(a, b), leave = max(a, b);
    if (max(enter.x, max(enter.y, enter.z)) > min(leave.x, min(leave.y, leave.z))) discard;
    mat4 toClip = ProjMat * ModelViewMat;
    vec4 eyeClip = toClip * vec4(eye, 1.0), rayClip = toClip * vec4(ray, 0.0);
    float start = -(eyeClip.z + eyeClip.w) / (rayClip.z + rayClip.w); // near plane

    caMask = textureSize(Sampler0, 0).x - 1;
    caShift = int(log2(float(caMask + 1)) + 0.5);
    vec3 roughBase = (low - o) * inverted, roughUnit = (high - low) * inverted;
    float best = 1e30;
    vec4 color = vec4(0.0);
    vec3 normal = vec3(0.0);
    for (int i = 0; i < caLimb.w; i++) {
        int cube = caLimb.z + i * 32;
        // Rough upright box first: two texels, and most boxes end here
        a = roughBase + texelFetch(Sampler0, ivec2(cube & caMask, cube >> caShift), 0).rgb * roughUnit;
        b = roughBase + texelFetch(Sampler0, ivec2(cube + 1 & caMask, cube + 1 >> caShift), 0).rgb * roughUnit;
        enter = min(a, b);
        leave = max(a, b);
        float near = max(enter.x, max(enter.y, enter.z)), far = min(leave.x, min(leave.y, leave.z));
        if (near > far || near >= best || far <= start) continue;

        vec3 q = caRead3(cube + 6) / 32767.0 - 1.0;
        vec4 turn = vec4(-q, sqrt(max(0.0, 1.0 - dot(q, q))));
        vec3 size = caRead3(cube + 4) / 512.0;
        vec3 bo = caTurn(turn, o - (caRead3(cube + 2) / 256.0 - 128.0)), bd = caTurn(turn, d);
        bd = mix(bd, vec3(1e-7), lessThan(abs(bd), vec3(1e-7)));
        a = (-size - bo) / bd;
        b = (size - bo) / bd;
        enter = min(a, b);
        leave = max(a, b);
        near = max(enter.x, max(enter.y, enter.z));
        far = min(leave.x, min(leave.y, leave.z));
        if (near > far || near >= best || far <= start) continue;

        vec3 span = max(size, vec3(1e-4));
        int axis = near == enter.x ? 0 : near == enter.y ? 1 : 2;
        float t = near;
        float outside = bd[axis] < 0.0 ? 1.0 : -1.0;
        vec4 texel = near > start ? caFace(cube, axis * 2 + (outside > 0.0 ? 1 : 0), (bo + bd * near) / span) : vec4(0.0);
        if (texel.a < ALPHA_CUTOUT) { // hole or missing face: look at the inside of the far wall
            if (far >= best) continue;
            axis = far == leave.x ? 0 : far == leave.y ? 1 : 2;
            t = far;
            outside = bd[axis] < 0.0 ? -1.0 : 1.0;
            texel = caFace(cube, axis * 2 + (outside > 0.0 ? 1 : 0), (bo + bd * far) / span);
            if (texel.a < ALPHA_CUTOUT) continue;
            outside = -outside;
        }
        best = t;
        color = texel;
        vec3 n = vec3(0.0);
        n[axis] = outside;
        normal = caTurn(vec4(-turn.xyz, turn.w), n);
    }
    if (color.a < ALPHA_CUTOUT) discard;

    vec3 hit = eye + ray * best;
    vec4 clip = eyeClip + rayClip * best;
    gl_FragDepth = max(clip.z / clip.w * 0.5 + 0.5, gl_FragCoord.z);

    bool glows = color.a < 0.998; // 254 marks a glowing texel
    color.a = 1.0;
    if (glows) color *= caColor * ColorModulator;
    else color *= minecraft_mix_light(Light0_Direction, Light1_Direction, normalize(axisX * normal.x + axisY * normal.y + axisZ * normal.z), caColor) * ColorModulator * caLight;
    return apply_fog(color, fog_spherical_distance(hit), fog_cylindrical_distance(hit), FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}

void main() {
    gl_FragDepth = gl_FragCoord.z;
    if (caLimb.x >= 0) {
        fragColor = caFragment();
        return;
    }
    // vanilla armor
    vec4 color = texture(Sampler0, caC.xy);
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    color *= (gl_FrontFacing ? caA : caB) * ColorModulator * caLight;
    fragColor = apply_fog(color, caC.z, caC.w, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}

#else

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
in vec4 vertexPerFaceColorBack;
in vec4 vertexPerFaceColorFront;
#else
in vec4 vertexColor;
#endif
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
#endif
#ifdef PER_FACE_LIGHTING
    color *= (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;
#else
    color *= vertexColor * ColorModulator;
#endif
#ifndef NO_OVERLAY
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
#endif
#ifndef EMISSIVE
    color *= lightMapColor;
#endif
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
#endif
