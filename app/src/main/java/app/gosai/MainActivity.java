package app.gosai;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TimePicker;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** EWPE düzeni: üstte durum çipleri ve oda sıcaklığı, ortada küre, altta kartlar ve açılır paneller. */
public class MainActivity extends Activity {
    static final String[] VSW = {"Varsayılan", "Tam salınım", "En üst", "Üst-orta", "Orta", "Alt-orta", "En alt",
            "Alt bölgede salınım", "Alt-orta bölgede salınım", "Orta bölgede salınım", "Üst-orta bölgede salınım",
            "Üst bölgede salınım"};
    static final String[] HSW = {"Varsayılan", "Tam salınım", "En sol", "Sol-orta", "Orta", "Sağ-orta", "En sağ"};
    static final String[] SPEEDS = {"Düşük", "Orta-düşük", "Orta", "Orta-yüksek", "Yüksek"};
    // Mod sırası protokoldeki gibi: 0 oto, 1 soğutma, 2 nem, 3 fan, 4 ısıtma
    static final int[] MODE_ICON = {R.drawable.ic_auto, R.drawable.ic_cool, R.drawable.ic_dry, R.drawable.ic_fan, R.drawable.ic_heat};
    static final int[] MODE_COLOR = {0xFF7C8CF0, 0xFF4E95F0, 0xFF3FB4D9, 0xFF4CB98E, 0xFFF58A5E};
    static final int[] MODE_LIGHT = {0xFFC9D0FB, 0xFFAFD3FB, 0xFFAEE3F3, 0xFFB2E6CF, 0xFFFBD3A2};
    static final int[] MODE_BG = {0xFFF0F1FC, 0xFFECF3FC, 0xFFEAF6FA, 0xFFECF7F1, 0xFFFBEFE8};
    static final int[] PANEL_ORDER = {1, 4, 3, 2, 0}; // EWPE: Soğutma, Isıtma, Fan, Nem, Oto
    static final int TEXT = 0xFF2E3442, SUB = 0xFF8A909B, IDLE = 0xFFEDEBEA, CARD = 0xD9FFFFFF;

    final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());
    final List<Runnable> painters = new ArrayList<>();
    Ac ac;
    JSONObject st = new JSONObject();
    String err;
    int accent, light, bg;
    ValueAnimator anim;
    ScrollView scroll;
    TextView title, room, info;
    GridLayout chips;
    Dial dial;
    LinearLayout modePanel, windPanel;

    final Runnable poll = new Runnable() {
        @Override public void run() { refresh(); ui.postDelayed(this, 10_000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ac = new Ac(this);
        st = ac.last();
        int[] t = target();
        accent = t[0]; light = t[1]; bg = t[2];
        setContentView(build());
        render();
        if (!ac.paired()) setup();
    }

    @Override protected void onResume() { super.onResume(); if (ac.paired()) ui.post(poll); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(poll); }

    boolean on() { return st.optInt("Pow") == 1; }
    int mode() { return clamp(st.optInt("Mod"), 5); }
    int[] target() {
        return on() ? new int[]{MODE_COLOR[mode()], MODE_LIGHT[mode()], MODE_BG[mode()]}
                : new int[]{0xFFA3ABB6, 0xFFE4E7EB, 0xFFF3F4F6};
    }
    boolean beep() { return ac.p.getBoolean("beep", true); }

    String fanName() {
        if (st.optInt("Tur") != 0) return "Turbo";
        if (st.optInt("Quiet") != 0) return "Sessiz";
        int w = st.optInt("WdSpd");
        return w == 0 ? "Oto" : SPEEDS[clamp(w - 1, 5)];
    }

    // ---------- arayüz ----------

    View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));

        // başlık
        FrameLayout head = new FrameLayout(this);
        title = text("Klima", 22, TEXT);
        head.addView(title, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        ImageView more = icon(R.drawable.ic_more, TEXT);
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setBackground(ripple(Color.TRANSPARENT, 99));
        more.setContentDescription("Ayarlar");
        more.setOnClickListener(v -> {
            android.widget.PopupMenu m = new android.widget.PopupMenu(this, v);
            m.getMenu().add("Bağlantı ayarları");
            m.getMenu().add("Tanı (yerel ağ)");
            m.getMenu().add("Dinle: EWPE zamanlayıcısı (3 dk)");
            m.setOnMenuItemClickListener(i -> {
                String t = i.getTitle().toString();
                if (t.startsWith("Tanı")) diag(false);
                else if (t.startsWith("Dinle")) diag(true);
                else setup();
                return true;
            });
            m.show();
        });
        head.addView(more, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(head, new LinearLayout.LayoutParams(-1, dp(52)));

        // açık özellik çipleri
        chips = new GridLayout(this);
        chips.setColumnCount(4);
        chips.setPadding(dp(8), dp(4), 0, 0);
        root.addView(chips);

        // oda sıcaklığı + bağlantı
        LinearLayout rb = new LinearLayout(this);
        rb.setOrientation(LinearLayout.VERTICAL);
        rb.setPadding(dp(40), dp(18), 0, 0);
        room = text("--℃", 24, TEXT);
        rb.addView(room);
        rb.addView(text("İç sıcaklık", 15, TEXT));
        info = text("", 12, SUB);
        info.setOnClickListener(v -> refresh());
        rb.addView(info);
        root.addView(rb);

        // küre
        dial = new Dial(this);
        dial.onSet = v -> send("SetTem", v);
        FrameLayout df = new FrameLayout(this);
        int size = Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(400));
        df.addView(dial, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        root.addView(df);

        // −  +
        LinearLayout pm = row();
        pm.setGravity(Gravity.CENTER);
        pm.addView(soft(R.drawable.ic_minus, v -> step(-1), "Sıcaklığı azalt"));
        pm.addView(new View(this), new LinearLayout.LayoutParams(dp(110), 1));
        pm.addView(soft(R.drawable.ic_plus, v -> step(1), "Sıcaklığı artır"));
        root.addView(pm, margin(-1, -dp(12)));

        // ana düğmeler + açılır paneller
        LinearLayout main = card();
        LinearLayout buttons = row();
        buttons.addView(roundButton(R.drawable.ic_power, "Güç", () -> on(), () -> send("Pow", on() ? 0 : 1)), weight());
        buttons.addView(roundButton(R.drawable.ic_grid, "Mod", () -> false, () -> toggle(modePanel)), weight());
        buttons.addView(roundButton(R.drawable.ic_fan, "Fan ve Yön", () -> false, () -> toggle(windPanel)), weight());
        buttons.addView(roundButton(R.drawable.ic_timer, "Zamanlayıcı", () -> false, this::openTimers), weight());
        main.addView(buttons);
        root.addView(main, margin(-1, dp(24)));

        modePanel = card();
        GridLayout mg = grid();
        for (int m : PANEL_ORDER) {
            mg.addView(roundButtonModeStyle(m), cell());
        }
        modePanel.addView(mg);
        modePanel.setVisibility(View.GONE);
        root.addView(modePanel, margin(-1, dp(12)));

        windPanel = card();
        windPanel.addView(heading(R.drawable.ic_fan, "Fan hızı"));
        windPanel.addView(speedTrack());
        LinearLayout pills = row();
        pills.setPadding(0, dp(8), 0, dp(8));
        pills.addView(pill(R.drawable.ic_auto, "Oto", () -> st.optInt("WdSpd") == 0 && st.optInt("Tur") == 0 && st.optInt("Quiet") == 0,
                () -> send("WdSpd", 0, "Tur", 0, "Quiet", 0)), weight());
        pills.addView(pill(R.drawable.ic_headphones, "Sessiz", () -> st.optInt("Quiet") != 0,
                () -> send("Quiet", st.optInt("Quiet") != 0 ? 0 : 1, "Tur", 0)), weight());
        pills.addView(pill(R.drawable.ic_turbo, "Turbo", () -> st.optInt("Tur") != 0,
                () -> send("Tur", st.optInt("Tur") != 0 ? 0 : 1, "Quiet", 0)), weight());
        windPanel.addView(pills);
        View line = new View(this);
        line.setBackgroundColor(0x14000000);
        windPanel.addView(line, margin(-1, dp(8)));
        line.getLayoutParams().height = 1;
        windPanel.addView(heading(R.drawable.ic_swing_v, "Hava yönü"));
        GridLayout wg = grid();
        wg.addView(roundButton(R.drawable.ic_swing_v, "Yukarı-aşağı", () -> st.optInt("SwUpDn") == 1,
                () -> send("SwUpDn", st.optInt("SwUpDn") == 1 ? 0 : 1)), cell());
        wg.addView(roundButton(R.drawable.ic_swing_h, "Sağ-sol", () -> st.optInt("SwingLfRig") == 1,
                () -> send("SwingLfRig", st.optInt("SwingLfRig") == 1 ? 0 : 1)), cell());
        wg.addView(roundButton(R.drawable.ic_swing_v, "Dikey açı", () -> st.optInt("SwUpDn") >= 2,
                () -> pick("Dikey kanat", VSW, "SwUpDn")), cell());
        wg.addView(roundButton(R.drawable.ic_swing_h, "Yatay açı", () -> st.optInt("SwingLfRig") >= 2,
                () -> pick("Yatay kanat", HSW, "SwingLfRig")), cell());
        windPanel.addView(wg);
        windPanel.setVisibility(View.GONE);
        root.addView(windPanel, margin(-1, dp(12)));

        // özellikler
        LinearLayout feat = card();
        GridLayout fg = grid();
        fg.addView(feature("Lig", "Işık", R.drawable.ic_light, null), cell());
        fg.addView(feature("Blo", "X-Fan", R.drawable.ic_xfan, new int[]{1, 2}), cell());
        fg.addView(feature("Health", "Sağlık", R.drawable.ic_tree, null), cell());
        fg.addView(feature("StHt", "8℃ ısıtma", R.drawable.ic_frost, new int[]{4}), cell());
        fg.addView(feature("SvSt", "Tasarruf", R.drawable.ic_se, new int[]{1}), cell());
        fg.addView(feature("SwhSlp", "Uyku", R.drawable.ic_sleep, new int[]{1, 2, 4}), cell());
        fg.addView(roundButton(R.drawable.ic_sound, "Ses", this::beep, () -> {
            ac.p.edit().putBoolean("beep", !beep()).apply();
            render();
        }), cell());
        feat.addView(fg);
        root.addView(feat, margin(-1, dp(12)));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            return in;
        });
        painters.add(() -> {
            scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{bg, 0xFFF9F9FA}));
            getWindow().setNavigationBarColor(0xFFF7F7F8);
        });
        return scroll;
    }

    void toggle(View panel) {
        boolean show = panel.getVisibility() != View.VISIBLE;
        modePanel.setVisibility(View.GONE);
        windPanel.setVisibility(View.GONE);
        if (show) {
            panel.setVisibility(View.VISIBLE);
            ui.post(() -> scroll.smoothScrollTo(0, panel.getBottom()));
        }
    }

    /** 56dp yuvarlak düğme + etiket; seçiliyken mod renginde dolu. */
    View roundButton(int iconRes, String label, java.util.function.BooleanSupplier active, Runnable click) {
        return roundButton(iconRes, label, active, click, null, null);
    }

    View roundButton(int iconRes, String label, java.util.function.BooleanSupplier active, Runnable click,
                     java.util.function.BooleanSupplier enabled, Integer fixedColor) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, dp(8), 0, dp(8));
        ImageView ic = icon(iconRes, TEXT);
        ic.setPadding(dp(16), dp(16), dp(16), dp(16));
        t.addView(ic, new LinearLayout.LayoutParams(dp(60), dp(60)));
        TextView l = text(label, 14, TEXT);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(8), 0, 0);
        t.addView(l);
        t.setContentDescription(label);
        t.setOnClickListener(v -> {
            if (enabled != null && !enabled.getAsBoolean()) { toast(label + " bu modda kullanılamaz"); return; }
            click.run();
        });
        painters.add(() -> {
            boolean a = active.getAsBoolean(), en = enabled == null || enabled.getAsBoolean();
            int c = fixedColor != null ? fixedColor : accent;
            ic.setBackground(a ? gradientCircle(c) : ripple(fixedColor != null ? 0xFFE3ECFA : IDLE, 99));
            ic.setImageTintList(ColorStateList.valueOf(a ? Color.WHITE : fixedColor != null ? 0xFF8AA6D8 : 0xFF3A4150));
            t.setAlpha(en ? 1f : 0.4f);
        });
        return t;
    }

    View roundButtonModeStyle(int m) {
        return roundButton(MODE_ICON[m], Ac.MODES[m], () -> st.optInt("Mod", -1) == m, () -> send("Mod", m),
                null, MODE_COLOR[m]);
    }

    View feature(String key, String label, int iconRes, int[] modes) {
        java.util.function.BooleanSupplier en = modes == null ? null : () -> {
            for (int m : modes) if (mode() == m) return true;
            return false;
        };
        return roundButton(iconRes, label, () -> st.optInt(key) != 0, () -> {
            int n = st.optInt(key) != 0 ? 0 : 1;
            if (key.equals("SwhSlp")) send("SwhSlp", n, "SlpMod", n);
            else send(key, n);
        }, en, null);
    }

    View speedTrack() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), 0);
        LinearLayout track = row();
        track.setPadding(dp(6), dp(6), dp(6), dp(6));
        track.setBackground(round(0xFFEFEEEC, 99));
        LinearLayout labels = row();
        for (int i = 0; i < 5; i++) {
            int w = i + 1;
            FrameLayout slot = new FrameLayout(this);
            ImageView dot = icon(R.drawable.ic_fan, 0xFF6B7280);
            dot.setPadding(dp(8), dp(8), dp(8), dp(8));
            slot.addView(dot, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            slot.setOnClickListener(v -> send("WdSpd", w, "Tur", 0, "Quiet", 0));
            slot.setContentDescription("Fan " + SPEEDS[i]);
            track.addView(slot, weight());
            TextView l = text(SPEEDS[i], 13, TEXT);
            l.setGravity(Gravity.CENTER);
            labels.addView(l, weight());
            painters.add(() -> {
                boolean a = st.optInt("WdSpd") == w && st.optInt("Tur") == 0 && st.optInt("Quiet") == 0;
                dot.setBackground(a ? gradientCircle(accent) : round(0xFFDCDDDD, 99));
                dot.setImageTintList(ColorStateList.valueOf(a ? Color.WHITE : 0xFF6B7280));
            });
        }
        box.addView(track);
        labels.setPadding(0, dp(8), 0, 0);
        box.addView(labels);
        return box;
    }

    View pill(int iconRes, String label, java.util.function.BooleanSupplier active, Runnable click) {
        LinearLayout p = row();
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(12), dp(10), dp(12), dp(10));
        ImageView ic = icon(iconRes, TEXT);
        p.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView l = text(label, 15, TEXT);
        l.setPadding(dp(10), 0, 0, 0);
        p.addView(l);
        p.setOnClickListener(v -> click.run());
        painters.add(() -> {
            boolean a = active.getAsBoolean();
            p.setBackground(a ? gradientPill(accent) : ripple(0xFFEFEEEC, 99));
            ic.setImageTintList(ColorStateList.valueOf(a ? Color.WHITE : TEXT));
            l.setTextColor(a ? Color.WHITE : TEXT);
        });
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(6), 0, dp(6), 0);
        wrap.addView(p);
        return wrap;
    }

    View heading(int iconRes, String s) {
        LinearLayout h = row();
        h.setPadding(dp(8), dp(12), 0, dp(8));
        ImageView ic = icon(iconRes, Color.WHITE);
        ic.setPadding(dp(8), dp(8), dp(8), dp(8));
        painters.add(() -> ic.setBackground(gradientCircle(accent)));
        h.addView(ic, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView t = text(s, 18, TEXT);
        t.setPadding(dp(14), 0, 0, 0);
        h.addView(t);
        return h;
    }

    void step(int d) {
        send("SetTem", Math.max(Dial.MIN, Math.min(Dial.MAX, st.optInt("SetTem", 24) + d)));
    }

    void render() {
        title.setText(ac.name());
        room.setText(st.has("room") ? st.optInt("room") + "℃" : "--℃");
        String via = ac.via().equals("cloud") ? "Bulut" : ac.via().equals("remote") ? "Uzak" : "Yerel ağ";
        info.setText(err != null ? err + " · dokun: yenile" : st.has("Pow") ? via : ac.paired() ? "Bağlanıyor…" : "Kurulum gerekli");
        info.setTextColor(err != null ? 0xFFE5484D : SUB);

        if (!dial.dragging) {
            dial.known = st.has("SetTem");
            dial.value = st.optInt("SetTem", 24);
        }
        dial.on = on();
        dial.label = on() ? Ac.MODES[mode()] + "  |  " + fanName() : "Kapalı";

        // durum çipleri: açık olan özellikler
        chips.removeAllViews();
        String[][] list = {{"Lig", "Işık"}, {"Health", "Sağlık"}, {"SwUpDn", "Yukarı-aşağı"}, {"SwingLfRig", "Sağ-sol"},
                {"SwhSlp", "Uyku"}, {"SvSt", "Tasarruf"}, {"Blo", "X-Fan"}, {"StHt", "8℃"}};
        int[] icons = {R.drawable.ic_light, R.drawable.ic_tree, R.drawable.ic_swing_v, R.drawable.ic_swing_h,
                R.drawable.ic_sleep, R.drawable.ic_se, R.drawable.ic_xfan, R.drawable.ic_frost};
        for (int i = 0; i < list.length; i++) if (st.optInt(list[i][0]) != 0) chips.addView(chip(icons[i], list[i][1]));
        if (beep()) chips.addView(chip(R.drawable.ic_sound, "Ses"));

        int[] to = target();
        if (to[0] != accent || to[2] != bg) {
            int[] from = {accent, light, bg};
            if (anim != null) anim.cancel();
            ArgbEvaluator ev = new ArgbEvaluator();
            anim = ValueAnimator.ofFloat(0, 1);
            anim.setDuration(400);
            anim.addUpdateListener(a -> {
                float f = a.getAnimatedFraction();
                accent = (int) ev.evaluate(f, from[0], to[0]);
                light = (int) ev.evaluate(f, from[1], to[1]);
                bg = (int) ev.evaluate(f, from[2], to[2]);
                paint();
            });
            anim.start();
        }
        paint();
    }

    void paint() {
        dial.color = accent;
        dial.light = light;
        dial.invalidate();
        for (Runnable r : painters) r.run();
    }

    View chip(int iconRes, String label) {
        LinearLayout c = row();
        c.setPadding(0, dp(4), dp(18), dp(4));
        c.addView(icon(iconRes, accent), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = text(label, 15, TEXT);
        t.setPadding(dp(6), 0, 0, 0);
        c.addView(t);
        return c;
    }

    // ---------- işlemler ----------

    void refresh() {
        if (!ac.paired()) return;
        io.execute(() -> {
            try {
                JSONObject s = ac.status();
                ui.post(() -> { st = s; err = null; render(); Widget.render(this, s, null); });
            } catch (Exception e) {
                ui.post(() -> { err = e.getMessage(); render(); });
            }
        });
    }

    /** send("Pow", 1, "Mod", 2 …) — iyimser güncelle, gönder, gerçek durumu oku. */
    void send(Object... kv) {
        if (!ac.paired()) { setup(); return; }
        JSONObject p = new JSONObject();
        try {
            for (int i = 0; i < kv.length; i += 2) p.put((String) kv[i], kv[i + 1]);
            st = Widget.merge(st, p);
        } catch (Exception ignored) { }
        render();
        io.execute(() -> {
            try {
                ac.set(p);
                JSONObject s = ac.status();
                ui.post(() -> { st = s; err = null; render(); Widget.render(this, s, null); });
            } catch (Exception e) {
                ui.post(() -> toast("Gönderilemedi: " + e.getMessage()));
                refresh();
            }
        });
    }

    void pick(String title, String[] items, String key) {
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(items, clamp(st.optInt(key), items.length), (d, w) -> { d.dismiss(); send(key, w); })
                .show();
    }

    void setup() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(24), dp(8), dp(24), 0);
        EditText ip = edit("Klima IP (örn. 192.168.1.50)", ac.p.getString("ip", ""));
        EditText remote = edit("Uzak adres (VPN/DDNS, isteğe bağlı)", ac.p.getString("remote", ""));
        l.addView(ip);
        l.addView(remote);
        TextView hint = text("Eşleşme evde, klimayla aynı Wi-Fi'da yapılmalı. Dışarıdan kontrol: uzak adres "
                + "(VPN) ya da \"Bulut\" ile EWPE/Gree+ hesabı (Avrupa). Evde yerel, dışarıda bulut otomatik seçilir.", 12, SUB);
        hint.setPadding(0, dp(8), 0, 0);
        l.addView(hint);
        new AlertDialog.Builder(this).setTitle("Klima bağlantısı").setView(l)
                .setPositiveButton("Eşleş", (d, w) -> pair(ip.getText().toString().trim(), remote.getText().toString().trim()))
                .setNeutralButton("Ağda ara", (d, w) -> scan(remote.getText().toString().trim()))
                .setNegativeButton("Bulut", (d, w) -> cloudSetup()).show();
    }

    void cloudSetup() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(24), dp(8), dp(24), 0);
        EditText user = edit("E-posta", ac.p.getString("cuser", ""));
        EditText pass = edit("Şifre", "");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(user);
        l.addView(pass);
        TextView hint = text("Gree tek oturuma izin verir: burada giriş yapınca EWPE Smart oturumu kapanır. "
                + "Şifre saklanmaz, yalnız özeti tutulur.", 12, SUB);
        hint.setPadding(0, dp(8), 0, 0);
        l.addView(hint);
        new AlertDialog.Builder(this).setTitle("EWPE / Gree+ bulutu (Avrupa)").setView(l)
                .setPositiveButton("Giriş", (d, w) -> {
                    String u = user.getText().toString().trim(), pw = pass.getText().toString();
                    toast("Giriş yapılıyor…");
                    io.execute(() -> {
                        try {
                            JSONArray devs = ac.cloud.setup(u, pw);
                            ui.post(() -> {
                                if (devs.length() == 0) { toast("Hesapta klima yok"); return; }
                                if (devs.length() == 1) { cloudChoose(devs.optJSONObject(0)); return; }
                                String[] names = new String[devs.length()];
                                for (int i = 0; i < devs.length(); i++) names[i] = devs.optJSONObject(i).optString("name").trim();
                                new AlertDialog.Builder(this).setTitle("Klima seç")
                                        .setItems(names, (dd, i) -> cloudChoose(devs.optJSONObject(i))).show();
                            });
                        } catch (Exception e) { ui.post(() -> toast("Bulut hatası: " + e.getMessage())); }
                    });
                })
                .setNegativeButton("İptal", null).show();
    }

    void cloudChoose(JSONObject dev) {
        toast("Klimaya bağlanılıyor…");
        io.execute(() -> {
            try {
                ac.cloud.choose(dev);
                ac.p.edit().putString("via", "cloud").apply();
                if (!ac.p.contains("key")) ac.autoLocal();
                ui.post(() -> { toast("Bulut hazır"); ui.removeCallbacks(poll); ui.post(poll); });
            } catch (Exception e) { ui.post(() -> toast("Klimaya ulaşılamadı: " + e.getMessage())); }
        });
    }

    /** Yerel ağ tanısı ya da EWPE trafiğini MQTT'de dinleme; sonuç kopyalanabilir metin. */
    void diag(boolean listen) {
        if (!ac.cloud.ready()) { toast("Önce Bulut girişi yap"); return; }
        if (listen) {
            new AlertDialog.Builder(this).setTitle("3 dakika dinlenecek")
                    .setMessage("Şimdi EWPE Smart'ı aç (giriş yapman gerekebilir) ve sırayla: zamanlayıcı ekle (birkaç gün, mod, "
                            + "sıcaklık seç), birini kapatıp aç, birini sil. Sonra buraya dön; 3 dakika dolunca sonuç açılır.")
                    .setPositiveButton("Başlat", (d, w) -> runDiag(true)).setNegativeButton("İptal", null).show();
        } else runDiag(false);
    }

    void runDiag(boolean listen) {
        toast(listen ? "Dinleniyor… EWPE'ye geç" : "Tanı çalışıyor…");
        io.execute(() -> {
            StringBuilder o = new StringBuilder();
            if (listen) o.append(ac.cloud.listen(180));
            else o.append(ac.localDiag()).append("kayıtlı IP: ").append(ac.p.getString("ip", "-")).append(", yol: ").append(ac.via()).append('\n');
            String out = o.toString();
            ui.post(() -> {
                TextView t = text(out, 11, TEXT);
                t.setTextIsSelectable(true);
                t.setPadding(dp(20), dp(8), dp(20), dp(8));
                ScrollView sv = new ScrollView(this);
                sv.addView(t);
                new AlertDialog.Builder(this).setTitle("Tanı sonucu").setView(sv)
                        .setPositiveButton("Kopyala", (d, w) -> {
                            getSystemService(android.content.ClipboardManager.class)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("tanı", out));
                            toast("Kopyalandı, sohbete yapıştır");
                        })
                        .setNegativeButton("Kapat", null).show();
            });
        });
    }

    static final String[] DAYS = {"Paz", "Pzt", "Sal", "Çar", "Per", "Cum", "Cmt"};

    void openTimers() {
        if (!ac.paired()) { toast("Önce klimaya bağlan"); return; }
        toast("Zamanlayıcılar yükleniyor…");
        io.execute(() -> {
            try {
                JSONArray list = ac.timers();
                ui.post(() -> showTimers(list == null ? new JSONArray() : list));
            } catch (Exception e) { ui.post(() -> toast("Okunamadı: " + e.getMessage())); }
        });
    }

    void showTimers(JSONArray list) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), dp(8));
        if (list.length() == 0) l.addView(text("Kayıtlı zamanlayıcı yok.", 14, SUB));
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            LinearLayout r = row();
            r.setPadding(0, dp(10), 0, dp(10));
            int on = t.optJSONArray("cmd").optJSONObject(0).optJSONArray("p").optInt(0);
            TextView tv = text(String.format("%02d:%02d  %s  %s", t.optInt("hr"), t.optInt("min"),
                    days(t.optJSONArray("week")), on == 1 ? "Aç" : "Kapat"),
                    15, t.optInt("enable") == 0 ? TEXT : SUB);
            tv.setOnClickListener(v -> editTimer(t));
            r.addView(tv, weight());
            r.addView(text(t.optInt("enable") == 0 ? "Etkin" : "Kapalı", 12, SUB));
            l.addView(r);
        }
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Zamanlayıcı").setView(wrap(l))
                .setPositiveButton("Ekle", (x, w) -> editTimer(null)).setNegativeButton("Kapat", null).show();
        d.getClass();
    }

    /** t null ise yeni; aksi halde düzenleme. Cihaz yalnız aç/kapat saklar. */
    void editTimer(JSONObject t) {
        boolean isNew = t == null;
        TimePicker tp = new TimePicker(this);
        tp.setIs24HourView(true);
        if (!isNew) { tp.setHour(t.optInt("hr")); tp.setMinute(t.optInt("min")); }
        final boolean[] wk = new boolean[7];
        if (!isNew) for (int i = 0; i < 7; i++) wk[i] = t.optJSONArray("week").optInt(i) == 1;
        LinearLayout days = row();
        for (int i = 0; i < 7; i++) {
            final int idx = i;
            TextView c = chip(DAYS[i], wk[i]);
            c.setOnClickListener(v -> { wk[idx] = !wk[idx]; ((TextView) v).setBackground(round(wk[idx] ? 0xFF4E95F0 : IDLE, 16)); c.setTextColor(wk[idx] ? 0xFFFFFFFF : TEXT); });
            days.addView(c, weight());
        }
        int curOn = isNew ? 1 : t.optJSONArray("cmd").optJSONObject(0).optJSONArray("p").optInt(0);
        final int[] onOff = {curOn};
        LinearLayout act = row();
        TextView aOn = chip("Aç", curOn == 1), aOff = chip("Kapat", curOn == 0);
        aOn.setOnClickListener(v -> { onOff[0] = 1; aOn.setBackground(round(0xFF4CB98E, 16)); aOn.setTextColor(0xFFFFFFFF); aOff.setBackground(round(IDLE, 16)); aOff.setTextColor(TEXT); });
        aOff.setOnClickListener(v -> { onOff[0] = 0; aOff.setBackground(round(0xFFF58A5E, 16)); aOff.setTextColor(0xFFFFFFFF); aOn.setBackground(round(IDLE, 16)); aOn.setTextColor(TEXT); });
        act.addView(aOn, weight()); act.addView(aOff, weight());
        Switch en = new Switch(this);
        en.setText("Etkin");
        en.setChecked(isNew || t.optInt("enable") == 0);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(8), dp(16), dp(8));
        l.addView(tp);
        l.addView(text("Günler (seçilmezse her gün)", 12, SUB));
        l.addView(days);
        l.addView(text("İşlem", 12, SUB));
        l.addView(act);
        l.addView(en);

        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(isNew ? "Yeni zamanlayıcı" : "Düzenle")
                .setView(wrap(l))
                .setPositiveButton("Kaydet", (x, w) -> saveTimer(isNew, isNew ? -1 : t.optInt("id"), tp.getHour(), tp.getMinute(), wk, onOff[0], en.isChecked()))
                .setNegativeButton("İptal", null);
        if (!isNew) b.setNeutralButton("Sil", (x, w) -> delTimer(t.optInt("id")));
        b.show();
    }

    void saveTimer(boolean isNew, int id, int hr, int min, boolean[] wk, int on, boolean enabled) {
        io.execute(() -> {
            try {
                JSONArray week = new JSONArray();
                boolean any = false;
                for (boolean d : wk) any |= d;
                for (boolean d : wk) week.put(any ? (d ? 1 : 0) : 1);
                int slot = id;
                if (isNew) {
                    boolean[] used = new boolean[10];
                    JSONArray cur = ac.timers();
                    if (cur != null) for (int i = 0; i < cur.length(); i++) used[cur.optJSONObject(i).optInt("id")] = true;
                    slot = 0; while (slot < 10 && used[slot]) slot++;
                    if (slot == 10) { ui.post(() -> toast("10 zamanlayıcı dolu")); return; }
                }
                JSONObject body = new JSONObject().put("id", slot).put("enable", enabled ? 0 : 1)
                        .put("hr", hr).put("min", min).put("sec", 0)
                        .put("name", String.format("%02d:%02d", hr, min)).put("week", week)
                        .put("cmd", new JSONArray().put(new JSONObject()
                                .put("mac", new JSONArray().put(ac.mac())).put("opt", new JSONArray().put("Pow"))
                                .put("p", new JSONArray().put(on))));
                ac.timerSave(body, isNew);
                ui.post(() -> { toast("Kaydedildi"); openTimers(); });
            } catch (Exception e) { ui.post(() -> toast("Kaydedilemedi: " + e.getMessage())); }
        });
    }

    void delTimer(int id) {
        io.execute(() -> {
            try { ac.timerDelete(id); ui.post(() -> { toast("Silindi"); openTimers(); }); }
            catch (Exception e) { ui.post(() -> toast("Silinemedi: " + e.getMessage())); }
        });
    }

    String days(JSONArray week) {
        if (week == null) return "Her gün";
        int n = 0; StringBuilder s = new StringBuilder();
        for (int i = 0; i < 7; i++) if (week.optInt(i) == 1) { n++; s.append(DAYS[i]).append(' '); }
        return n == 0 || n == 7 ? "Her gün" : s.toString().trim();
    }

    TextView chip(String s, boolean on) {
        TextView t = text(s, 13, on ? 0xFFFFFFFF : TEXT);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        t.setBackground(round(on ? 0xFF4E95F0 : IDLE, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        return t;
    }

    ScrollView wrap(View v) { ScrollView s = new ScrollView(this); s.addView(v); return s; }

    void scan(String remote) {
        toast("Aranıyor…");
        io.execute(() -> {
            try {
                JSONArray d = Ac.scan("255.255.255.255");
                ui.post(() -> {
                    if (d.length() == 0) { toast("Klima bulunamadı, IP'yi elle gir"); setup(); return; }
                    String[] names = new String[d.length()];
                    for (int i = 0; i < d.length(); i++) {
                        JSONObject o = d.optJSONObject(i);
                        names[i] = o.optString("name") + "  (" + o.optString("ip") + ")";
                    }
                    new AlertDialog.Builder(this).setTitle("Bulunan klimalar")
                            .setItems(names, (dd, w) -> pair(d.optJSONObject(w).optString("ip"), remote)).show();
                });
            } catch (Exception e) { ui.post(() -> toast("Arama hatası: " + e.getMessage())); }
        });
    }

    void pair(String ip, String remote) {
        if (ip.isEmpty()) { toast("IP gerekli"); setup(); return; }
        toast("Eşleşiyor…");
        io.execute(() -> {
            try {
                ac.pair(ip, remote);
                ui.post(() -> { toast("Eşleşti"); ui.removeCallbacks(poll); ui.post(poll); });
            } catch (Exception e) { ui.post(() -> toast("Eşleşme hatası: " + e.getMessage())); }
        });
    }

    // ---------- küçük yardımcılar ----------

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    static int clamp(int v, int n) { return Math.max(0, Math.min(n - 1, v)); }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    ImageView icon(int res, int tint) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(tint));
        return i;
    }

    View soft(int res, View.OnClickListener l, String desc) {
        ImageView i = icon(res, 0xFF5B616B);
        i.setPadding(dp(24), dp(24), dp(24), dp(24));
        i.setBackground(ripple(0x99FFFFFF, 99));
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(80), dp(80)));
        i.setOnClickListener(l);
        i.setContentDescription(desc);
        return i;
    }

    EditText edit(String hint, String val) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(val);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return e;
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(8), dp(8), dp(8), dp(8));
        c.setBackground(round(CARD, 24));
        return c;
    }

    GridLayout grid() {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(4);
        return g;
    }

    GridLayout.LayoutParams cell() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        return lp;
    }

    GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** Seçili düğme: üstten açık tonlu mod rengi. */
    GradientDrawable gradientCircle(int c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{lighten(c), c});
        g.setShape(GradientDrawable.OVAL);
        return g;
    }

    GradientDrawable gradientPill(int c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c, lighten(c)});
        g.setCornerRadius(dp(99));
        return g;
    }

    static int lighten(int c) {
        return Color.rgb(Color.red(c) + (255 - Color.red(c)) * 2 / 5, Color.green(c) + (255 - Color.green(c)) * 2 / 5,
                Color.blue(c) + (255 - Color.blue(c)) * 2 / 5);
    }

    RippleDrawable ripple(int color, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), round(color, radiusDp), round(Color.WHITE, radiusDp));
    }

    LinearLayout.LayoutParams margin(int w, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
        lp.topMargin = top;
        return lp;
    }

    LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
}
