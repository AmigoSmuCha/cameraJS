package com.camerajs;

/**
 * The GLSL of the picture, in one place (plain Java, so the same text can be
 * compiled outside the phone too).
 *
 * The picture shader maps each point of the picture (vQ, 0..1) to a point of
 * the camera frame, then grades it:
 *
 *   plain      the frame, trimmed to the picture's shape (uCrop), mirrored
 *              for selfies (uFlip), turned upright (uTex)
 *   y2k split  the left 67 % shows the frame's middle at full size; the right
 *              33 % shows that same middle squashed to half its width, as
 *              square pixels made before the squash (so they stand tall and
 *              thin), blurred, or clear (uSide)
 *
 * then the grade (Grade.GLSL), a glow screened over it (ex.x) and grain (ex.y).
 * Blur, glow and pixels read the "soft" picture: for the camera that is the
 * frame itself, for a photo an eighth-size copy, so they stay smooth at 12 MP.
 */
final class Shaders {
    private Shaders() {}

    /** the split: the main picture's share of the width */
    static final float SPLIT = 0.67f;

    static final String VERT_PICTURE =
            "attribute vec2 aUv;\n"
            + "uniform vec4 uRect;\nuniform vec4 uPos;\n"
            + "varying vec2 vQ;\n"
            + "void main() {\n"
            + "  vec2 p = mix(uRect.xy, uRect.zw, aUv);\n"
            + "  vQ = aUv;\n"
            + "  gl_Position = vec4(uPos.x * p.x + uPos.y * p.y, uPos.z * p.x + uPos.w * p.y, 0.0, 1.0);\n"
            + "}\n";

    /** oes: the camera's texture (soft = sharp); else a photo with its soft copy in uSoftS */
    static String fragPicture(boolean oes) {
        return (oes ? "#extension GL_OES_EGL_image_external : require\n" : "")
                + "precision highp float;\n"
                + (oes ? "uniform samplerExternalOES uTexS;\n" : "uniform sampler2D uTexS;\nuniform sampler2D uSoftS;\n")
                + "uniform mat4 uTex;\nuniform vec2 uCrop;\nuniform float uFlip;\n"
                + "uniform float uSplit;\nuniform float uSide;\nuniform float uAspect;\n"
                + "uniform float uTime;\nuniform float uGrainPx;\n"
                + "varying vec2 vQ;\n"
                + Grade.GLSL
                + "vec2 at(vec2 qq) {\n"
                + "  vec2 uv = 0.5 + (qq - 0.5) * uCrop;\n"
                + "  uv.x = mix(uv.x, 1.0 - uv.x, uFlip);\n"
                + "  return (uTex * vec4(uv, 0.0, 1.0)).xy;\n"
                + "}\n"
                + "vec3 sharp(vec2 qq) { return texture2D(uTexS, at(qq)).rgb; }\n"
                + "vec3 soft(vec2 qq) { return texture2D(" + (oes ? "uTexS" : "uSoftS") + ", at(qq)).rgb; }\n"
                + BODY;
    }

    private static final String BODY =
            "vec3 ring(vec2 qq, float r) {\n"
            + "  vec2 d = vec2(r, r * uAspect);\n"
            + "  vec2 e = d * 0.7071;\n"
            + "  return (soft(qq + vec2(d.x, 0.0)) + soft(qq - vec2(d.x, 0.0)) + soft(qq + vec2(0.0, d.y))\n"
            + "        + soft(qq - vec2(0.0, d.y)) + soft(qq + e) + soft(qq - e) + soft(qq + vec2(e.x, -e.y))\n"
            + "        + soft(qq + vec2(-e.x, e.y))) * 0.125;\n"
            + "}\n"
            + "vec3 blurAt(vec2 qq, float r) { return soft(qq) * 0.2 + ring(qq, r) * 0.45 + ring(qq, r * 0.5) * 0.35; }\n"
            + "float hash(vec2 p) {\n"
            + "  vec3 p3 = fract(vec3(p.xyx) * 0.1031);\n"
            + "  p3 += dot(p3, p3.yzx + 33.33);\n"
            + "  return fract((p3.x + p3.y) * p3.z);\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 q = vQ;\n"
            + "  vec2 qq = q;\n"
            + "  bool strip = false;\n"
            + "  if (uSplit > 0.5) {\n"
            + "    if (q.x < " + SPLIT + ") {\n"
            + "      qq.x = q.x + " + (0.5f - SPLIT / 2f) + ";\n"
            + "    } else {\n"
            + "      strip = true;\n"
            + "      qq.x = " + (0.5f - SPLIT / 2f) + " + (q.x - " + SPLIT + ") / " + (1f - SPLIT) + " * " + SPLIT + ";\n"
            + "    }\n"
            + "  }\n"
            + "  vec3 c;\n"
            + "  if (strip && uSide < 0.5) {\n"
            + "    vec2 b = vec2(0.016, 0.016 * uAspect);\n"
            + "    qq = (floor(qq / b) + 0.5) * b;\n"
            + "    c = soft(qq);\n"
            + "  } else if (strip && uSide < 1.5) {\n"
            + "    c = blurAt(qq, 0.018);\n"
            + "  } else {\n"
            + "    c = sharp(qq);\n"
            + "  }\n"
            + "  vec3 g = grade(c, q);\n"
            + "  vec3 ex = mix(aEx, bEx, uMix);\n"
            + "  if (ex.x > 0.0) {\n"
            + "    vec3 bloom = grade(blurAt(qq, 0.03), q);\n"
            + "    g = 1.0 - (1.0 - g) * (1.0 - bloom * ex.x);\n"
            + "  }\n"
            + "  if (ex.y > 0.0) g += (hash(floor(gl_FragCoord.xy / uGrainPx) + uTime) - 0.5) * ex.y * 2.0;\n"
            + "  gl_FragColor = vec4(clamp(g, 0.0, 1.0), 1.0);\n"
            + "}\n";

    // the watermark over a video: its own quad, no grade
    static final String VERT_OVER =
            "attribute vec2 aUv;\n"
            + "uniform mat4 uTex;\nuniform vec4 uRect;\nuniform vec4 uPos;\n"
            + "varying vec2 vTex;\n"
            + "void main() {\n"
            + "  vec2 p = mix(uRect.xy, uRect.zw, aUv);\n"
            + "  vTex = (uTex * vec4(aUv, 0.0, 1.0)).xy;\n"
            + "  gl_Position = vec4(uPos.x * p.x + uPos.y * p.y, uPos.z * p.x + uPos.w * p.y, 0.0, 1.0);\n"
            + "}\n";

    static final String FRAG_OVER =
            "precision mediump float;\n"
            + "uniform sampler2D uTexS;\nuniform float uAlpha;\n"
            + "varying vec2 vTex;\n"
            + "void main() { gl_FragColor = texture2D(uTexS, vTex) * uAlpha; }\n";

    /** prints the shaders (for checking them outside the phone) */
    public static void main(String[] a) {
        System.out.println("@@VERT\n" + VERT_PICTURE + "@@FRAG2D\n" + fragPicture(false) + "@@FRAGOES\n" + fragPicture(true)
                + "@@VERTOVER\n" + VERT_OVER + "@@FRAGOVER\n" + FRAG_OVER);
    }
}
