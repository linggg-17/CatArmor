// CatArmor (MIT). PackBuilder puts this into the entity.vsh of every supported game version, which defines CA_LINK, CA_VERTEX and CA_LIGHTMAP,
// and CA_BASE where the driver tells the first vertex of a draw.
#ifdef CA_REVERSED // depth runs from 1 at the near plane down to 0 or -1
#define CA_NEAR 1.0
#else
#define CA_NEAR (-1.0)
#endif

#ifndef CA_BASE
#define CA_BASE 0
#ifdef CA_REVERSED // from 26.2 on a draw starts at any vertex, so corners cannot be told apart without CA_BASE
#define CA_FLAT
#endif
#endif

uniform sampler2D Sampler0;

// Armor pixels are many and cheap GPUs pay for every interpolated number, so vanilla armor and 3D armor share these.
CA_LINK(0) out vec4 caA;            // 3D: position of corner 0 times its weight, weight       vanilla: front color
CA_LINK(1) out vec4 caB;            // 3D: the same for corner 1, or corner 3 as negative      vanilla: back color
CA_LINK(2) out vec4 caC;            // 3D: the same for corner 2                               vanilla: UV, fog distances
CA_LINK(3) out vec3 caRay;          // direction from the camera, or the start of the ray when the projection is flat
CA_LINK(4) flat out ivec4 caLimb;   // -1: vanilla armor, else limb (0 center, 1 right, 2 left) * 2 + (bottom face ? 1 : 0); piece; first texel; boxes
CA_LINK(5) flat out ivec3 caBox;    // box around the cluster in limb space, x y z, 12 bits each for low and high
CA_LINK(6) flat out vec3 caNormal;
CA_LINK(7) flat out vec4 caColor;
CA_LINK(8) flat out vec4 caLight;
CA_LINK(9) flat out vec3 caEye;     // camera position, or the view direction when the projection is flat
#ifdef GLINT
CA_LINK(10) out vec2 caGlint;
#endif

int caRead(int i) {
    int width = textureSize(Sampler0, 0).x;
    ivec3 c = ivec3(texelFetch(Sampler0, ivec2(i % width, i / width), 0).rgb * 255.0 + 0.5);
    return c.r << 16 | c.g << 8 | c.b;
}

// 0 top face, 1 bottom face, -1 neither. The UV of a corner is all a vertex has to recognize its face.
int caFaceOf(ivec2 uv, int corner, int left, int width, bool mirrored) {
    bool far = corner == 0 || corner == 3, first = mirrored ? corner > 1 : corner < 2;
    if (uv == ivec2(far ? left + width : left, first ? 16 : 20)) return 0;
    if (uv == ivec2(far ? left + 2 * width : left + width, first ? 20 : 16)) return 1;
    return -1;
}

// The top and bottom face of each limb become screen rectangles that cover the 3D armor. Their normal is the direction of the
// limb, so a vertex knows the armor lies in a cylinder around its own corner even though it cannot know how the limb is turned.
// The rectangle carries the exact corner positions of the face; from those the fragment shader rebuilds the limb.
bool caVertex() {
#ifdef CA_FLAT
    return false;
#endif
    // Way out for weak devices: Glint Strength at 0% in the accessibility options gives flat armor at vanilla cost.
    if (GlintAlpha == 0.0 || caRead(0) != 0xCA7A12 || caRead(1) != 0x3DA202) return false;

    int piece = caRead(2) & 255; // 0 chestplate, 1 leggings, 2 boots
    int corner = (CA_VERTEX - CA_BASE) & 3;
    ivec2 uv = ivec2(floor(UV0 * vec2(64.0, 32.0) + 0.5));
    int limb = 0, face = caFaceOf(uv, corner, 20, 8, false);
    int left = piece == 0 ? 44 : 4;
    if (face < 0) { limb = 1; face = caFaceOf(uv, corner, left, 4, false); }
    if (face < 0) { limb = 2; face = caFaceOf(uv, corner, left, 4, true); }
    int entry = 3 + (limb * 2 + face) * 7;
    int count = face < 0 ? 0 : caRead(entry + 1);
    if (count == 0) {
        // Drop the face. Two corners of some side faces look exactly like corners of a top or bottom face and end up below
        // instead; the other two always land here, and pushing them far out of the depth range clips the whole face away.
        caLimb = ivec4(0);
        gl_Position = vec4(0.0, 0.0, -1e6, 1.0);
        return true;
    }
    caLimb = ivec4(limb * 2 + face, piece, caRead(entry), count);
    caBox = ivec3(caRead(entry + 2), caRead(entry + 3), caRead(entry + 4));
    caA = corner == 0 ? vec4(Position, 1.0) : vec4(0.0);
    caB = corner == 1 ? vec4(Position, 1.0) : corner == 3 ? vec4(-Position, -1.0) : vec4(0.0);
    caC = corner == 2 ? vec4(Position, 1.0) : vec4(0.0);

    mat4 toClip = ProjMat * ModelViewMat, toWorld = inverse(toClip);
    vec4 eye = toWorld * vec4(0.0, 0.0, 1.0, 0.0); // right even while view bobbing moves the eye inside ProjMat
    if (ProjMat[2][3] == 0.0) {
        // Inventory and other flat views: the scale is unknown, so one triangle covers the whole target.
        caEye = normalize(eye.xyz) * -CA_NEAR;
        gl_Position = corner == 3 ? vec4(0.0, 0.0, -1e6, 1.0) : vec4(corner == 1 ? 4.0 : -1.0, corner == 2 ? 4.0 : -1.0, CA_NEAR, 1.0);
        vec4 start = toWorld * vec4(gl_Position.xy, CA_NEAR, 1.0);
        caRay = start.xyz / start.w;
        return true;
    }
    caEye = eye.xyz / eye.w;

    // Heights reach back to the face itself, which keeps the cover right for every entity scale up to 1.
    float inflate = piece == 1 ? 0.5 : 1.0;
    vec3 axis = normalize(Normal) * (face == 0 ? 1.0 : -1.0);
    float level = (limb > 0 && piece == 0 ? 2.0 : 0.0) + (face == 0 ? inflate : -12.0 - inflate);
    float bottom = min(float(caBox.y >> 12) / 16.0 - 128.0 - level, 0.0) / 16.0 - 0.02;
    float top = max(float(caBox.y & 4095) / 16.0 - 128.0 - level, 0.0) / 16.0 + 0.02;
    int reach = caRead(entry + 5 + (corner >> 1));
    float radius = float((corner & 1) == 0 ? reach >> 12 : reach & 4095) / 256.0 + 0.02;

    // Exact screen rectangle of the cylinder: both end circles, tangents by the quadratic formula. Every corner computes its own
    // rectangle and each of those contains the armor, so every edge between two corners passes outside the armor: the result
    // covers it however much the four differ.
    vec3 base = Position - caEye;
    vec3 across = normalize(cross(axis, abs(axis.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0)));
    vec4 u = toClip * vec4(across * radius, 0.0), v = toClip * vec4(cross(axis, across) * radius, 0.0);
    vec2 low = vec2(20.0), high = vec2(-20.0);
    float nearest = -1.0, eyeZ = (toClip * vec4(caEye, 1.0)).z;
    for (int i = 0; i < 2; i++) {
        vec4 c = toClip * vec4(base + axis * (i == 0 ? bottom : top), 0.0); // base starts at the eye: no translation left
        if (c.w - length(vec2(u.w, v.w)) < 0.02) { // reaches behind the camera
            low = vec2(-20.0);
            high = vec2(20.0);
            nearest = 1.0;
            break;
        }
        float a = c.w * c.w - u.w * u.w - v.w * v.w;
        vec2 b = c.xy * c.w - u.xy * u.w - v.xy * v.w;
        vec2 root = sqrt(max(b * b - a * (c.xy * c.xy - u.xy * u.xy - v.xy * v.xy), 0.0));
        vec2 toEye = vec2(u.w, v.w) / max(length(vec2(u.w, v.w)), 1e-6);
        nearest = max(nearest, CA_NEAR * (c.z + eyeZ - dot(toEye, vec2(u.z, v.z))) / (c.w - dot(toEye, vec2(u.w, v.w))));
        low = min(low, (b - root) / a);
        high = max(high, (b + root) / a);
    }
    low = clamp(low, -20.0, 20.0);
    high = clamp(high, -20.0, 20.0);
    gl_Position = vec4(corner == 0 || corner == 3 ? low.x : high.x, corner < 2 ? low.y : high.y, CA_NEAR * min(nearest + 1e-5, 1.0), 1.0); // in front of the armor, see gl_FragDepth in entity.fsh
    vec4 q = toWorld * gl_Position;
    caRay = q.xyz - caEye * q.w;
    return true;
}

void main() {
    caLimb = ivec4(-1);
    caBox = ivec3(0);
    caNormal = Normal;
    caColor = Color;
    caLight = CA_LIGHTMAP;
    caEye = caRay = vec3(0.0);
    caA = caB = caC = vec4(0.0);
#ifdef GLINT
    caGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#endif
    if (caVertex()) return;

    // vanilla armor
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    caA = caB = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);
#ifdef PER_FACE_LIGHTING
    caB = minecraft_mix_light(Light0_Direction, Light1_Direction, -Normal, Color);
#endif
    caC = vec4(UV0, fog_spherical_distance(Position), fog_cylindrical_distance(Position));
}
