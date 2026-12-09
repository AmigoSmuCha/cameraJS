package com.camerajs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The settings, as photosJS has them (one quiet list, every row its choice and
 * a line on what it does), and the watermark's own page with a live preview.
 */
final class Pages extends FrameLayout {
    private final CameraActivity a;
    private final float dp;
    private final LinearLayout main, mark, stk;
    private final Bar mainBar, markBar, stkBar;
    private final StickerManager stickers;
    private final SettingsPage mainList, markList;
    private final Preview preview;
    private final EditText words;
    private final List<SettingsPage.Row> mainRows = new ArrayList<>(), markRows = new ArrayList<>();
    private Theme t;

    Pages(CameraActivity act) {
        super(act);
        a = act;
        dp = getResources().getDisplayMetrics().density;
        t = act.theme();
        setClickable(true);

        main = new LinearLayout(act);
        main.setOrientation(LinearLayout.VERTICAL);
        mainBar = new Bar(act, "settings", "done", new Runnable() {
            @Override
            public void run() {
                close();
            }
        });
        main.addView(mainBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48 * dp)));
        mainList = new SettingsPage(act);
        main.addView(mainList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addView(main, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mark = new LinearLayout(act);
        mark.setOrientation(LinearLayout.VERTICAL);
        markBar = new Bar(act, "watermark", "back", new Runnable() {
            @Override
            public void run() {
                back();
            }
        });
        mark.addView(markBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48 * dp)));
        preview = new Preview(act);
        mark.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        words = new EditText(act);
        words.setSingleLine(true);
        words.setImeOptions(EditorInfo.IME_ACTION_DONE);
        words.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        words.setTypeface(L.font(act));
        words.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12 * dp);
        words.setHint("your words");
        words.setGravity(Gravity.CENTER_VERTICAL);
        int p = Math.round(12 * dp);
        words.setPadding(p, 0, p, 0);
        words.setVisibility(GONE);
        words.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (action == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    doneWords();
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * dp));
        wl.setMargins(Math.round(14 * dp), Math.round(4 * dp), Math.round(14 * dp), Math.round(4 * dp));
        mark.addView(words, wl);
        markList = new SettingsPage(act);
        mark.addView(markList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        mark.setVisibility(GONE);
        addView(mark, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        stk = new LinearLayout(act);
        stk.setOrientation(LinearLayout.VERTICAL);
        stkBar = new Bar(act, "sticker manager", "back", new Runnable() {
            @Override
            public void run() {
                back();
            }
        });
        stk.addView(stkBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48 * dp)));
        stickers = new StickerManager(act);
        stk.addView(stickers, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        stk.setVisibility(GONE);
        addView(stk, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildMain();
        buildMark();
        setTheme(t);
        setLook();
    }

    // ---------------------------------------------------------------- showing

    void showSettings() {
        main.setVisibility(VISIBLE);
        mark.setVisibility(GONE);
        stk.setVisibility(GONE);
        refresh();
        setAlpha(0f);
        setVisibility(VISIBLE);
        animate().alpha(1f).setDuration(Math.max(1, Motion.ms(160))).start();
    }

    private void showStickers() {
        stk.setVisibility(VISIBLE);
        main.setVisibility(GONE);
        stickers.relayout();
        refresh();
    }

    private void showMark() {
        mark.setVisibility(VISIBLE);
        main.setVisibility(GONE);
        refresh();
    }

    void close() {
        doneWords();
        animate().alpha(0f).setDuration(Math.max(1, Motion.ms(140))).withEndAction(new Runnable() {
            @Override
            public void run() {
                setVisibility(GONE);
                setAlpha(1f);
            }
        }).start();
    }

    /** the back key: words first, then the watermark page, then the settings */
    void back() {
        if (words.getVisibility() == VISIBLE) {
            doneWords();
            return;
        }
        if (stk.getVisibility() == VISIBLE) {
            if (stickers.back()) return;
            stk.setVisibility(GONE);
            main.setVisibility(VISIBLE);
            refresh();
            return;
        }
        if (mark.getVisibility() == VISIBLE) {
            mark.setVisibility(GONE);
            main.setVisibility(VISIBLE);
            refresh();
            return;
        }
        close();
    }

    void refresh() {
        mainList.setRows(mainRows);
        markList.setRows(markRows);
        preview.invalidate();
        mainBar.invalidate();
        markBar.invalidate();
        stkBar.invalidate();
        if (stk.getVisibility() == VISIBLE) stickers.relayout();
    }

    void setTheme(Theme th) {
        t = th;
        setBackgroundColor(th.bg);
        main.setBackgroundColor(th.bg);
        mark.setBackgroundColor(th.bg);
        stk.setBackgroundColor(th.bg);
        stickers.setTheme(th);
        mainList.setTheme(th);
        markList.setTheme(th);
        GradientDrawable g = new GradientDrawable();
        g.setColor(th.plate);
        g.setStroke(Math.max(1, Math.round(dp / 2)), th.hair);
        g.setCornerRadius(10 * dp);
        words.setBackground(g);
        words.setTextColor(th.text);
        words.setHintTextColor(th.s2);
        refresh();
    }

    void setLook() {
        int face = L.heading(getContext());
        float s = L.textScale(getContext());
        mainList.setLook(face, s);
        markList.setLook(face, s);
        mainBar.setScale(s);
        markBar.setScale(s);
        stkBar.setScale(s);
        stickers.setLook(face, s);
        int w = getResources().getDisplayMetrics().widthPixels;
        preview.getLayoutParams().height = Math.round((w - 28 * dp) * 0.5f + 16 * dp);
        preview.requestLayout();
        refresh();
    }

    // ---------------------------------------------------------------- words

    private void editWords() {
        words.setText(Watermark.words(getContext()));
        words.setVisibility(VISIBLE);
        words.requestFocus();
        words.setSelection(words.getText().length());
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(words, InputMethodManager.SHOW_IMPLICIT);
    }

    private void doneWords() {
        if (words.getVisibility() != VISIBLE) return;
        L.putString(getContext(), "wmWords", words.getText().toString().trim());
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(words.getWindowToken(), 0);
        words.clearFocus();
        words.setVisibility(GONE);
        refresh();
    }

    // ---------------------------------------------------------------- rows

    private static SettingsPage.Row head(final String name) {
        return new SettingsPage.Row() {
            public String label() { return name; }
            public String desc() { return ""; }
            public String value() { return null; }
            public void step(int dir) { }
        };
    }

    private SettingsPage.Row choice(final String name, final String what, final String[] names, final String key,
                                    final int def, final Runnable after) {
        return new SettingsPage.Row() {
            public String label() { return name; }
            public String desc() { return what; }
            public String value() { return names[now()]; }
            private int now() { return Math.max(0, Math.min(names.length - 1, L.getInt(getContext(), key, def))); }
            public void step(int dir) {
                L.putInt(getContext(), key, (now() + dir + names.length) % names.length);
                if (after != null) after.run();
                preview.invalidate();
            }
        };
    }

    private static String[] pct(int[] v) {
        String[] s = new String[v.length];
        for (int i = 0; i < v.length; i++) s[i] = v[i] + " %";
        return s;
    }

    private void buildMain() {
        final Context c = getContext();
        List<SettingsPage.Row> r = mainRows;
        r.add(head("shutter"));
        r.add(choice("volume keys", "a photo, or start and stop a video; or zoom",
                new String[]{"shutter", "zoom", "off"}, "vol", 0, null));
        r.add(choice("side key", "the red key: make cameraJS its PTT app in the phone's settings",
                new String[]{"shutter", "off"}, "side", 0, null));
        r.add(new SettingsPage.Row() {
            public String label() { return "which key"; }
            public String desc() { return "tap its arrows, then press the key cameraJS should listen to"; }
            public String value() { return a.learning() ? "press it now" : "key " + a.sideKey(); }
            public void step(int dir) {
                a.learnKey();
                refresh();
            }
        });

        r.add(head("corners"));
        r.add(choice("top right tap", "holding it lists torch, timer, watermark, grid, settings",
                new String[]{"last tweaked", "torch", "timer", "watermark", "grid", "settings"}, "quickTap", 0,
                new Runnable() {
                    @Override
                    public void run() {
                        a.onGridChanged();
                    }
                }));
        r.add(choice("top left tap", "holding it lists the themes with their filters, and y2k",
                new String[]{"next filter", "filter list"}, "topLeft", 0, null));

        r.add(head("photo"));
        r.add(choice("shape", "the whole sensor, or 16:9 to fill the screen",
                new String[]{"4:3", "16:9"}, "shape", 0, new Runnable() {
                    @Override
                    public void run() {
                        a.reopen();
                    }
                }));
        r.add(choice("quality", "how much detail the file keeps",
                new String[]{"jpeg 85", "jpeg 90", "jpeg 95", "jpeg 100"}, "quality", 2, null));
        r.add(choice("mirror selfies", "the front camera as a mirror, live and saved",
                new String[]{"always", "never"}, "mirror", 0, new Runnable() {
                    @Override
                    public void run() {
                        a.onMirrorChanged();
                    }
                }));

        r.add(head("video"));
        r.add(choice("quality", "30 frames a second",
                new String[]{"1080p", "720p"}, "vq", 0, new Runnable() {
                    @Override
                    public void run() {
                        if (a.video()) a.reopen();
                    }
                }));
        r.add(choice("sound", "the microphone records along",
                new String[]{"on", "off"}, "sound", 0, null));

        r.add(head("look"));
        r.add(new SettingsPage.Row() {
            public String label() { return "theme"; }
            public String desc() { return "cameraJS's own, with its filter; the top left chooses them too"; }
            public String value() { return a.theme().name; }
            public void step(int dir) {
                int n = Theme.ALL.length;
                a.chooseTheme((a.themeIndex() + dir + n) % n);
                refresh();
            }
        });
        r.add(new SettingsPage.Row() {
            public String label() { return "filter"; }
            public String desc() { return "the theme's own filter on the picture, or none"; }
            public String value() { return a.filter() != 0 ? "on" : "off"; }
            public void step(int dir) {
                a.setFilterOn(a.filter() == 0);
                refresh();
            }
        });
        r.add(choice("font", "for every word in cameraJS", Heading.NAMES, "heading", Heading.PLAIN,
                new Runnable() {
                    @Override
                    public void run() {
                        a.onLookChanged();
                    }
                }));
        r.add(choice("text size", "words and rows grow together", L.TEXT_NAMES, "text", 1,
                new Runnable() {
                    @Override
                    public void run() {
                        a.onLookChanged();
                    }
                }));
        r.add(choice("grid", "thirds, a level line, or both", CameraActivity.QUICK_VALUES[3], "grid", 0,
                new Runnable() {
                    @Override
                    public void run() {
                        a.onGridChanged();
                    }
                }));
        r.add(choice("motion", "how things move: off is instant", Motion.NAMES, "motion", Motion.FULL,
                new Runnable() {
                    @Override
                    public void run() {
                        Motion.load(c);
                    }
                }));
        r.add(choice("watermark", "date, time and words on every photo", new String[]{"off", "on"}, "wm", 1, null));
        r.add(new SettingsPage.Row() {
            public String label() { return "watermark look"; }
            public String desc() { return "what it says, its face, size and place"; }
            public String value() { return "open ›"; }
            public void step(int dir) {
                showMark();
            }
        });

        r.add(head("y2k"));
        Runnable y2kChanged = new Runnable() {
            @Override
            public void run() {
                a.onY2kChanged();
            }
        };
        String[] looks = new String[Grade.LOOKS.length + 1];
        looks[0] = "every shot";
        System.arraycopy(Grade.LOOKS, 0, looks, 1, Grade.LOOKS.length);
        r.add(choice("look", "the 67 / 33 split's colour; 'every shot' gives the next photo another", looks, "y2kLook", 0, y2kChanged));
        String[] strips = new String[Grade.STRIPS.length + 1];
        strips[0] = "every shot";
        System.arraycopy(Grade.STRIPS, 0, strips, 1, Grade.STRIPS.length);
        r.add(choice("strip", "the squashed third beside the picture", strips, "y2kStrip", 0, y2kChanged));
        r.add(choice("stickers", "how many land on each photo, from its look's own (on the saved photo, not the viewfinder)",
                new String[]{"none", "1", "2", "3", "4", "5", "6"}, "y2kStickers", 3, null));
        r.add(new SettingsPage.Row() {
            public String label() { return "import stickers"; }
            public String desc() {
                if (!a.stickerNote.isEmpty()) return a.stickerNote;
                return "a zip of images; its stickers.txt says which look each belongs to";
            }
            public String value() { return "choose a zip ›"; }
            public void step(int dir) {
                a.pickStickerZip();
            }
        });
        r.add(new SettingsPage.Row() {
            public String label() { return "sticker manager"; }
            public String desc() {
                int n = Stickers.total(c);
                if (n == 0) return "none yet: import a zip first";
                StringBuilder b = new StringBuilder();
                for (String l : Grade.LOOKS) {
                    if (b.length() > 0) b.append(", ");
                    b.append(l).append(' ').append(Stickers.count(c, l));
                }
                return b.toString();
            }
            public String value() { return "open ›"; }
            public void step(int dir) {
                showStickers();
            }
        });

        r.add(head("back lights"));
        r.add(new SettingsPage.Row() {
            public String label() { return "with the torch"; }
            public String desc() {
                if (Sh.granted()) return "the back lights shine while the torch is on (through Shizuku)";
                if (Sh.running()) return "Shizuku is running: allow cameraJS when it asks";
                return "needs Shizuku running: only the shell may switch them";
            }
            public String value() { return L.getInt(c, "leds", 0) == 0 ? "on" : "off"; }
            public void step(int dir) {
                L.putInt(c, "leds", L.getInt(c, "leds", 0) == 0 ? 1 : 0);
                if (L.getInt(c, "leds", 0) == 0 && Sh.running() && !Sh.granted()) Sh.request();
                a.onLedsChanged();
            }
        });

        r.add(head("about"));
        r.add(new SettingsPage.Row() {
            public String label() {
                try {
                    return "cameraJS " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
                } catch (Throwable e) {
                    return "cameraJS";
                }
            }
            public String desc() { return "photos and videos go to DCIM/Camera; the newest version is on GitHub"; }
            public String value() { return ""; }
            public void step(int dir) { }
        });
        r.add(new SettingsPage.Row() {
            public String label() { return "last problem"; }
            public String desc() {
                String s = L.getString(c, "crash", "");
                if (s.isEmpty()) return "none so far";
                String first = s.split("\n----\n")[0];
                return first.length() > 300 ? first.substring(0, 300) : first;
            }
            public String value() { return ""; }
            public void step(int dir) { }
        });
    }

    private void buildMark() {
        final Context c = getContext();
        List<SettingsPage.Row> r = markRows;
        r.add(choice("watermark", "stamped on every photo you take", new String[]{"off", "on"}, "wm", 1, null));
        r.add(choice("shows", "date, time, your words, or a mix", Watermark.SHOWS, "wmShow", 0, null));
        r.add(new SettingsPage.Row() {
            public String label() { return "your words"; }
            public String desc() { return "tap its arrows to write them"; }
            public String value() {
                String w = Watermark.words(c);
                return w.isEmpty() ? "none" : w;
            }
            public void step(int dir) {
                editWords();
            }
        });
        r.add(choice("date", "how the date is written; '26 11 27 as film cameras did", Watermark.DATES, "wmDate", 0, null));
        r.add(choice("time", "the clock's style", Watermark.TIMES, "wmTime", 0, null));
        r.add(choice("font", "the photosJS faces, then an old camera's: segments, dot matrix",
                Watermark.FONTS, "wmFont", 0, null));
        r.add(choice("size", "of the photo's short side, so it reads alike", pct(Watermark.SIZES), "wmSize", 1, null));
        r.add(choice("place", "any corner, or low in the middle", Watermark.PLACES, "wmPlace", 0, null));
        r.add(choice("opacity", "how strongly it sits on the photo", pct(Watermark.ALPHAS), "wmAlpha", 2, null));
        r.add(choice("colour", "cream and lamp follow the theme; then the old date stamps' lights",
                Watermark.COLOURS, "wmColour", 0, null));
        r.add(choice("finish", "a soft shade under it, a lamp's glow around it, or nothing",
                Watermark.FINISHES, "wmFinish", 0, null));
        r.add(choice("in the viewfinder", "see it while you aim", new String[]{"hidden", "shown"}, "wmView", 0, null));
        r.add(choice("videos too", "stamped into videos as well", new String[]{"off", "on"}, "wmVideo", 1, null));
    }

    // ---------------------------------------------------------------- the page's top line

    private final class Bar extends View {
        private final String title, action;
        private final Runnable onAction;
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private boolean down;

        Bar(Context c, String title, String action, Runnable onAction) {
            super(c);
            this.title = title;
            this.action = action;
            this.onAction = onAction;
            p.setTypeface(L.font(c));
            setScale(1f);
        }

        void setScale(float s) {
            p.setTextSize(12 * dp * s);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            cv.drawColor(t.bg);
            float base = getHeight() / 2f + p.getTextSize() * 0.36f;
            p.setColor(t.text);
            Heading.text(cv, title, 14 * dp, base, p);
            p.setColor(down ? t.accent : t.s1);
            Heading.text(cv, action, getWidth() - 14 * dp - Heading.measure(action, p), base, p);
            Paint h = new Paint();
            h.setColor(t.hair);
            cv.drawRect(14 * dp, getHeight() - 1, getWidth() - 14 * dp, getHeight(), h);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            boolean right = e.getX() > getWidth() * 0.6f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down = right;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (down && right) onAction.run();
                    down = false;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    down = false;
                    invalidate();
                    return true;
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- the watermark, live

    private final class Preview extends View {
        private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();

        Preview(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas cv) {
            cv.drawColor(t.bg);
            RectF r = new RectF(14 * dp, 8 * dp, getWidth() - 14 * dp, getHeight() - 8 * dp);
            if (r.height() <= 0) return;
            cv.save();
            clip.reset();
            clip.addRoundRect(r, 10 * dp, 10 * dp, Path.Direction.CW);
            cv.clipPath(clip);
            // a quiet stand-in for a photo: dusk over water
            f.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{0xff1b2640, 0xff4d4a66, 0xffc98660, 0xff2a2936},
                    new float[]{0f, 0.45f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(r, f);
            f.setShader(null);
            Watermark.draw(getContext(), cv, r.left, r.top, r.width(), r.height(), System.currentTimeMillis(), t);
            cv.restore();
            f.setStyle(Paint.Style.STROKE);
            f.setStrokeWidth(1);
            f.setColor(t.hair);
            cv.drawRoundRect(r, 10 * dp, 10 * dp, f);
            f.setStyle(Paint.Style.FILL);
        }
    }
}
