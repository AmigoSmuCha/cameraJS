package com.camerajs;

import android.content.Context;

/**
 * photosJS's first four themes and cornish acid as "retrica" (cameraJS keeps
 * its own choice). Each theme comes with its filter: Grade's filter i + 1. A theme is six
 * roles; every other tone is derived from them: s1 (secondary text), s2 (hints),
 * s3 (barely-there marks), hair.
 */
final class Theme {
    final String key, name;
    final int bg, plate, text, accent, highlight, warning;
    final int s1, s2, s3, hair;

    private Theme(String key, int bg, int plate, int text, int accent, int highlight, int warning) {
        this.key = key;
        this.name = key;
        this.bg = 0xFF000000 | bg;
        this.plate = 0xFF000000 | plate;
        this.text = 0xFF000000 | text;
        this.accent = 0xFF000000 | accent;
        this.highlight = 0xFF000000 | highlight;
        this.warning = 0xFF000000 | warning;
        this.s1 = mix(this.text, this.bg, 0.35f);
        this.s2 = mix(this.text, this.bg, 0.55f);
        this.s3 = mix(this.text, this.bg, 0.72f);
        this.hair = mix(this.text, this.bg, 0.86f);
    }

    /** a theme part way to another (cross-fades), every role mixed */
    Theme toward(Theme o, float u) {
        if (u <= 0f) return this;
        if (u >= 1f) return o;
        return new Theme(o.key, mix(bg, o.bg, u), mix(plate, o.plate, u), mix(text, o.text, u),
                mix(accent, o.accent, u), mix(highlight, o.highlight, u), mix(warning, o.warning, u));
    }

    // bg, plate, text, accent (the lamp), highlight (the calm second), warning
    static final Theme[] ALL = {
        new Theme("clay", 0x1c1c1c, 0x262626, 0xebdbb2, 0xfd4a00, 0x83a598, 0xfabd2f),
        new Theme("parchment", 0x1e1e1e, 0x282828, 0xcbb890, 0xfe8019, 0x458588, 0xcc241d),
        new Theme("miasma", 0x171412, 0x221d19, 0xd7c483, 0x83a598, 0xeca824, 0xc8553d),
        new Theme("graphite", 0x1b1b1b, 0x272727, 0xd8d8d8, 0xf5f5f5, 0xffe5cf, 0xd9826b),
        // photosJS's "cornish acid", under the name of its filter (the user, 2026-11-28)
        new Theme("retrica", 0x161818, 0x1f2121, 0xe2dbca, 0xef6f97, 0x65aca8, 0xf2c84b),
    };

    static int index(String key) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i].key.equals(key)) return i;
        return 0;
    }

    static Theme get(Context c) {
        return ALL[index(L.getString(c, "theme", "clay"))];
    }

    /** a + (b - a) * t per channel, opaque. */
    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + ((((b >> 16) & 255) - ((a >> 16) & 255)) * t));
        int g = Math.round(((a >> 8) & 255) + ((((b >> 8) & 255) - ((a >> 8) & 255)) * t));
        int bl = Math.round((a & 255) + (((b & 255) - (a & 255)) * t));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(255 * a)));
        return (color & 0x00FFFFFF) | (al << 24);
    }
}
