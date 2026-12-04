package app.gosai;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String[] VSW = {"Varsayılan", "Tam salınım", "En üst", "Üst-orta", "Orta", "Alt-orta", "En alt",
            "Alt bölgede salınım", "Alt-orta bölgede salınım", "Orta bölgede salınım", "Üst-orta bölgede salınım",
            "Üst bölgede salınım"};
    static final String[] HSW = {"Varsayılan", "Tam salınım", "En sol", "Sol-orta", "Orta", "Sağ-orta", "En sağ"};
    static final String[] MODE_SHORT = {"Oto", "Soğut", "Nem al", "Fan", "Isıt"};
    static final int[] MODE_ICON = {R.drawable.ic_auto, R.drawable.ic_cool, R.drawable.ic_dry, R.drawable.ic_fan, R.drawable.ic_heat};
    static final int[] MODE_COLOR = {0xFF10B981, 0xFF3B82F6, 0xFF06B6D4, 0xFF8B5CF6, 0xFFF97316};
    /** {parametre, etiket, ikon}. SwhSlp, SlpMod ile birlikte gönderilir. */
    static final Object[][] TOGGLES = {
            {"Tur", "Turbo", R.drawable.ic_turbo}, {"Quiet", "Sessiz", R.drawable.ic_quiet},
            {"SwhSlp", "Uyku", R.drawable.ic_sleep}, {"Lig", "Ekran ışığı", R.drawable.ic_light},
            {"Health", "Sağlık", R.drawable.ic_health}, {"Blo", "X-Fan", R.drawable.ic_xfan},
            {"SvSt", "Tasarruf", R.drawable.ic_eco}, {"StHt", "8°C ısıtma", R.drawable.ic_frost},
            {"Air", "Taze hava", R.drawable.ic_air}};

    final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());
    /** Her denetim kendini durumdan yeniden boyayan bir Runnable kaydeder. */
    final List<Runnable> painters = new ArrayList<>();
    Ac ac;
    JSONObject st = new JSONObject();
    boolean dark, online;
    int fg, sub, bg, surface, surface2, accent;
    String err;
    ScrollView scroll;
    LinearLayout controls;
    TextView title, info;
    Dial dial;
    ImageView power;
    ValueAnimator anim;

    final Runnable poll = new Runnable() {
        @Override public void run() { refresh(); ui.postDelayed(this, 10_000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ac = new Ac(this);
        st = ac.last();
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        fg = dark ? 0xFFF2F4F7 : 0xFF0F172A;
        sub = dark ? 0xFF8A93A3 : 0xFF64748B;
        bg = dark ? 0xFF0B0E13 : 0xFFF3F5F9;
        surface = dark ? 0xFF161A21 : 0xFFFFFFFF;
        surface2 = dark ? 0xFF222833 : 0xFFE8ECF2;
        accent = target();
        setContentView(build());
        render();
        if (!ac.paired()) setup();
    }

    @Override protected void onResume() { super.onResume(); if (ac.paired()) ui.post(poll); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(poll); }

    boolean on() { return st.optInt("Pow") == 1; }
    int target() { return on() ? MODE_COLOR[clamp(st.optInt("Mod"), 5)] : 0xFF94A3B8; }

    // ---------- arayüz ----------

    View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(12), dp(20), dp(28));

        // başlık
        LinearLayout head = row();
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        title = text("Klima", 24, fg);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        info = text("", 13, sub);
        info.setOnClickListener(v -> refresh());
        names.addView(title);
        names.addView(info);
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView gear = icon(R.drawable.ic_settings, sub);
        gear.setPadding(dp(10), dp(10), dp(10), dp(10));
        gear.setOnClickListener(v -> setup());
        gear.setContentDescription("Ayarlar");
        painters.add(() -> gear.setBackground(ripple(surface, 99)));
        head.addView(gear, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(head);

        // kadran
        dial = new Dial(this);
        dial.fg = fg;
        dial.sub = sub;
        dial.track = dark ? 0x1FFFFFFF : 0x14000000;
        dial.onSet = v -> send("SetTem", v);
        FrameLayout df = new FrameLayout(this);
        int size = Math.min(getResources().getDisplayMetrics().widthPixels - dp(72), dp(330));
        df.addView(dial, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        root.addView(df, margin(-1, dp(8)));

        // −  güç  +
        LinearLayout pr = row();
        pr.setGravity(Gravity.CENTER);
        pr.addView(circle(R.drawable.ic_minus, 56, v -> step(-1)));
        power = circle(R.drawable.ic_power, 76, v -> send("Pow", on() ? 0 : 1));
        power.setContentDescription("Aç/Kapa");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(76), dp(76));
        plp.setMargins(dp(28), 0, dp(28), 0);
        pr.addView(power, plp);
        pr.addView(circle(R.drawable.ic_plus, 56, v -> step(1)));
        painters.add(() -> {
            power.setBackground(ripple(on() ? accent : surface, 99));
            power.setImageTintList(ColorStateList.valueOf(on() ? Color.WHITE : fg));
            power.setElevation(on() ? dp(6) : 0);
        });
        root.addView(pr, margin(-1, dp(4)));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        root.addView(controls);

        // mod
        controls.addView(section("Mod"));
        LinearLayout modes = row();
        for (int i = 0; i < 5; i++) modes.addView(modeTile(i), new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(modes);

        // fan
        controls.addView(section("Fan hızı"));
        controls.addView(fanBar());

        // kanat
        controls.addView(section("Kanat"));
        LinearLayout sw = row();
        sw.addView(wideTile(R.drawable.ic_swing_v, "Dikey", "SwUpDn", VSW), weight(0, dp(6)));
        sw.addView(wideTile(R.drawable.ic_swing_h, "Yatay", "SwingLfRig", HSW), weight(dp(6), 0));
        controls.addView(sw);

        // özellikler
        controls.addView(section("Özellikler"));
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        for (Object[] t : TOGGLES) {
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            g.addView(featureTile((String) t[0], (String) t[1], (int) t[2]), lp);
        }
        controls.addView(g);
        painters.add(() -> controls.setAlpha(on() ? 1f : 0.55f));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            return in;
        });
        painters.add(() -> {
            GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{(accent & 0x00FFFFFF) | (dark ? 0x40000000 : 0x30000000), accent & 0x00FFFFFF});
            glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glow.setGradientRadius(getResources().getDisplayMetrics().widthPixels * 0.85f);
            glow.setGradientCenter(0.5f, 0.2f);
            scroll.setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(bg), glow}));
            getWindow().setNavigationBarColor(bg);
        });
        return scroll;
    }

    View modeTile(int i) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, dp(4), 0, dp(4));
        ImageView ic = icon(MODE_ICON[i], sub);
        ic.setPadding(dp(14), dp(14), dp(14), dp(14));
        t.addView(ic, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView l = text(MODE_SHORT[i], 12, sub);
        l.setPadding(0, dp(6), 0, 0);
        t.addView(l);
        t.setOnClickListener(v -> send("Mod", i));
        t.setContentDescription(Ac.MODES[i]);
        painters.add(() -> {
            boolean sel = st.optInt("Mod", -1) == i;
            int c = sel ? MODE_COLOR[i] : surface;
            ic.setBackground(ripple(on() || !sel ? c : surface2, 99));
            ic.setImageTintList(ColorStateList.valueOf(sel ? (on() ? Color.WHITE : fg) : sub));
            l.setTextColor(sel ? fg : sub);
            l.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        });
        return t;
    }

    View fanBar() {
        LinearLayout bar = row();
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < Ac.FANS.length; i++) {
            int f = i;
            TextView s = text(Ac.FANS[i], 14, fg);
            s.setGravity(Gravity.CENTER);
            s.setPadding(0, dp(12), 0, dp(12));
            s.setOnClickListener(v -> send("WdSpd", f, "Tur", 0, "Quiet", 0));
            s.setContentDescription("Fan " + Ac.FANS[i]);
            bar.addView(s, new LinearLayout.LayoutParams(0, -2, 1));
            painters.add(() -> {
                boolean sel = st.optInt("WdSpd", -1) == f && st.optInt("Tur") == 0 && st.optInt("Quiet") == 0;
                s.setBackground(sel ? ripple(accent, 99) : ripple(Color.TRANSPARENT, 99));
                s.setTextColor(sel ? Color.WHITE : sub);
                s.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            });
        }
        painters.add(() -> bar.setBackground(round(surface, 99)));
        return bar;
    }

    View wideTile(int iconRes, String name, String key, String[] values) {
        LinearLayout t = row();
        t.setPadding(dp(14), dp(14), dp(14), dp(14));
        ImageView ic = icon(iconRes, sub);
        ic.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, 0, 0);
        TextView n = text(name, 14, fg);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView v = text("", 12, sub);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(n);
        col.addView(v);
        t.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        t.setOnClickListener(x -> pick(name + " kanat", values, key));
        painters.add(() -> {
            int val = clamp(st.optInt(key), values.length);
            v.setText(values[val]);
            t.setBackground(ripple(surface, 20));
            ic.setBackground(round(val != 0 ? accent : surface2, 12));
            ic.setImageTintList(ColorStateList.valueOf(val != 0 ? Color.WHITE : sub));
        });
        return t;
    }

    View featureTile(String key, String label, int iconRes) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(14), dp(14), dp(14));
        ImageView ic = icon(iconRes, sub);
        t.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView l = text(label, 13, fg);
        l.setPadding(0, dp(18), 0, 0);
        l.setMaxLines(1);
        t.addView(l);
        TextView s = text("", 11, sub);
        t.addView(s);
        t.setContentDescription(label);
        t.setOnClickListener(v -> {
            int n = st.optInt(key) != 0 ? 0 : 1;
            if (key.equals("SwhSlp")) send("SwhSlp", n, "SlpMod", n);
            else if (key.equals("Tur")) send("Tur", n, "Quiet", 0);
            else if (key.equals("Quiet")) send("Quiet", n, "Tur", 0);
            else send(key, n);
        });
        painters.add(() -> {
            boolean a = st.optInt(key) != 0;
            t.setBackground(ripple(a ? accent : surface, 20));
            ic.setImageTintList(ColorStateList.valueOf(a ? Color.WHITE : sub));
            l.setTextColor(a ? Color.WHITE : fg);
            s.setTextColor(a ? 0xCCFFFFFF : sub);
            s.setText(a ? "Açık" : "Kapalı");
        });
        return t;
    }

    void step(int d) {
        int v = Math.max(Dial.MIN, Math.min(Dial.MAX, st.optInt("SetTem", 24) + d));
        send("SetTem", v);
    }

    void render() {
        title.setText(ac.name());
        String via = ac.via().equals("cloud") ? "Bulut" : ac.via().equals("remote") ? "Uzak" : "Yerel ağ";
        if (err != null) info.setText("● " + err + "  ·  dokun: yenile");
        else if (st.has("Pow")) info.setText((on() ? "● Açık" : "○ Kapalı") + "  ·  " + via);
        else info.setText(ac.paired() ? "Bağlanıyor…" : "Kurulum gerekli");
        info.setTextColor(err != null ? 0xFFEF4444 : sub);

        if (!dial.dragging) {
            dial.known = st.has("SetTem");
            dial.value = st.optInt("SetTem", 24);
        }
        dial.on = on();
        dial.bottom = (st.has("Mod") ? Ac.MODES[clamp(st.optInt("Mod"), 5)] : "")
                + (st.has("room") ? "  ·  Oda " + st.optInt("room") + "°" : "");

        int to = target();
        if (to != accent) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofArgb(accent, to);
            anim.setDuration(350);
            anim.addUpdateListener(a -> { accent = (int) a.getAnimatedValue(); paint(); });
            anim.start();
        }
        paint();
    }

    void paint() {
        dial.color = accent;
        dial.invalidate();
        for (Runnable r : painters) r.run();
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
                + "(VPN) ya da \"Bulut\" ile EWPE/Gree+ hesabı (Avrupa). Evde yerel, dışarıda bulut otomatik seçilir.", 12, sub);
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
                + "Şifre saklanmaz, yalnız özeti tutulur.", 12, sub);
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

    ImageView circle(int res, int sizeDp, View.OnClickListener l) {
        ImageView i = icon(res, fg);
        int pad = sizeDp * 3 / 10;
        i.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        i.setOnClickListener(l);
        if (res != R.drawable.ic_power) painters.add(() -> i.setBackground(ripple(surface, 99)));
        i.setContentDescription(res == R.drawable.ic_plus ? "Sıcaklığı artır" : "Sıcaklığı azalt");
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

    GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    RippleDrawable ripple(int color, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), round(color, radiusDp),
                round(Color.WHITE, radiusDp));
    }

    LinearLayout.LayoutParams margin(int w, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
        lp.topMargin = top;
        return lp;
    }

    LinearLayout.LayoutParams weight(int left, int right) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(left, 0, right, 0);
        return lp;
    }

    TextView section(String s) {
        TextView t = text(s, 15, fg);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLayoutParams(margin(-1, dp(26)));
        t.setPadding(dp(4), 0, 0, dp(10));
        return t;
    }
}
