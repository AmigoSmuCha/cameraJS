package com.camerajs;

/**
 * The filters: none, and one mood per theme. Each is a short recipe that the
 * same GLSL runs for the live picture, the video and the saved photo, so what
 * the viewfinder shows is what the file gets.
 *
 * A recipe, in order:
 *   gain      white balance (warm = more red, less blue)
 *   tone      saturation, contrast, brightness
 *   shadow    a tint added where it's dark
 *   high      a tint added where it's bright
 *   lo / top  where black and white land (lifted, softened, coloured)
 *   fx        -, soft S-curve, -
 *
 * No vignette (the user, 2026-11-27): darkening the edges after the lifted
 * black left a light spot in the middle of a black picture. A black picture
 * now comes out one even tone.
 */
final class Grade {
    private Grade() {}

    // the filters after "no filter" are the themes' own, in Theme.ALL's order:
    // filter i + 1 belongs to theme i (choosing one chooses the other)

    static final String[] NAMES = {"no filter", "clay", "parchment", "miasma", "graphite", "retrica"};

    // gain, tone, shadow, high, lo, top, fx
    static final float[][][] P = {
        // none
        {{1, 1, 1}, {1, 1, 0}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {1, 1, 1}, {0, 0, 0}},
        // clay: warm earth, blacks like the ground, cream highlights
        {{1.06f, 1f, 0.9f}, {0.88f, 1.04f, 0f}, {0.03f, 0.005f, -0.02f}, {0.02f, 0f, -0.04f},
                {0.075f, 0.06f, 0.05f}, {0.98f, 0.95f, 0.86f}, {0, 0.15f, 0}},
        // parchment: old paper, little colour left, soft
        {{1.04f, 1f, 0.88f}, {0.45f, 0.94f, 0.01f}, {0.02f, 0.01f, -0.01f}, {0.03f, 0.02f, -0.05f},
                {0.1f, 0.085f, 0.06f}, {0.96f, 0.92f, 0.8f}, {0, 0f, 0}},
        // miasma: murky, sage in the shadows, old gold in the light
        {{0.98f, 1f, 0.94f}, {0.72f, 1.08f, -0.04f}, {-0.03f, 0.02f, 0.025f}, {0.04f, 0.03f, -0.05f},
                {0.05f, 0.055f, 0.045f}, {0.95f, 0.92f, 0.8f}, {0, 0.2f, 0}},
        // graphite: black and white through a yellow glass, firm
        {{1.1f, 1f, 0.85f}, {0f, 1.12f, 0f}, {0, 0, 0}, {0, 0, 0},
                {0.06f, 0.06f, 0.06f}, {0.96f, 0.96f, 0.96f}, {0, 0.25f, 0}},
        // retrica: the 2016 selfie look: matte violet blacks, soft and a little washed,
        // peach in the light, a cool breath in the shadows, creamy whites
        {{1.04f, 0.98f, 0.96f}, {0.8f, 0.86f, 0.03f}, {-0.01f, 0.015f, 0.035f}, {0.045f, 0.015f, -0.01f},
                {0.12f, 0.1f, 0.14f}, {0.97f, 0.94f, 0.9f}, {0, 0f, 0}},
    };

    static final String[] PARTS = {"Gain", "Tone", "Sh", "Hi", "Lo", "Top", "Fx"};

    /** uniforms a* and b* (two filters, mixed by uMix for the cross-fade) and grade(c, q) */
    static final String GLSL =
            "uniform vec3 aGain, aTone, aSh, aHi, aLo, aTop, aFx;\n"
            + "uniform vec3 bGain, bTone, bSh, bHi, bLo, bTop, bFx;\n"
            + "uniform float uMix;\n"
            + "const vec3 LUM = vec3(0.2126, 0.7152, 0.0722);\n"
            + "vec3 grade1(vec3 c, vec3 gain, vec3 tone, vec3 sh, vec3 hi, vec3 lo, vec3 top, vec3 fx, vec2 q) {\n"
            + "  c *= gain;\n"
            + "  float l = dot(c, LUM);\n"
            + "  c = mix(vec3(l), c, tone.x);\n"
            + "  c = (c - 0.5) * tone.y + 0.5 + tone.z;\n"
            + "  c = clamp(c, 0.0, 1.0);\n"
            + "  c = mix(c, c * c * (3.0 - 2.0 * c), fx.y);\n"
            + "  l = dot(c, LUM);\n"
            + "  c += sh * (1.0 - l) * (1.0 - l) + hi * l * l;\n"
            + "  return lo + clamp(c, 0.0, 1.0) * (top - lo);\n"
            + "}\n"
            + "vec3 grade(vec3 c, vec2 q) {\n"
            + "  vec3 a = grade1(c, aGain, aTone, aSh, aHi, aLo, aTop, aFx, q);\n"
            + "  if (uMix <= 0.0) return a;\n"
            + "  vec3 b = grade1(c, bGain, bTone, bSh, bHi, bLo, bTop, bFx, q);\n"
            + "  return mix(a, b, uMix);\n"
            + "}\n";
}
