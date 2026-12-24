#version 150
// Phone launchers translate shaders through SPIR-V, always claim this extension, then fail on phones that lack it
#if defined(GL_ARB_conservative_depth) && !defined(GL_SPIRV) && !defined(VULKAN)
#extension GL_ARB_conservative_depth : enable
#define CA_DEPTH
#endif

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

// CatArmor: this pipeline draws armor and nothing else, all other entity pipelines keep the vanilla code below.
#if defined(ALPHA_CUTOUT) && defined(NO_OVERLAY) && !defined(NO_CARDINAL_LIGHTING) && !defined(EMISSIVE)
#moj_import <minecraft:light.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:globals.glsl>
#define CA_LINK(n)
//#armor
#else

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
#endif
    color *= vertexColor * ColorModulator;
#ifndef NO_OVERLAY
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
#endif
#ifndef EMISSIVE
    color *= lightMapColor;
#endif
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
#endif
