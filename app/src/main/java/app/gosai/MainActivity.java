package app.gosai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String[] VSW = {"Varsayılan", "Tam salınım", "En üst", "Üst-orta", "Orta", "Alt-orta", "En alt",
            "Alt bölgede salınım", "Alt-orta bölgede salınım", "Orta bölgede salınım", "Üst-orta bölgede salınım",
            "Üst bölgede salınım"};
    static final String[] HSW = {"Varsayılan", "Tam salınım", "En sol", "Sol-orta", "Orta", "Sağ-orta", "En sağ"};
    /** {parametre, etiket} — 0/1 anahtarları. SwhSlp, SlpMod ile birlikte gönderilir. */
    static final String[][] TOGGLES = {{"Tur", "Turbo"}, {"Quiet", "Sessiz"}, {"SwhSlp", "Uyku"},
            {"Lig", "Ekran ışığı"}, {"Health", "Sağlık"}, {"Blo", "X-Fan"},
            {"SvSt", "Tasarruf"}, {"StHt", "8°C ısıtma"}, {"Air", "Taze hava"}};

    final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());
    final Map<String, TextView> chips = new LinkedHashMap<>();
    Ac ac;
    JSONObject st = new JSONObject();
    boolean dark;
    int fg, sub, card, accent;
    TextView title, info, temp, vsw, hsw;
    ImageView power;

    final Runnable poll = new Runnable() {
        @Override public void run() { refresh(); ui.postDelayed(this, 10_000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ac = new Ac(this);
        st = ac.last();
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        fg = dark ? 0xFFF3F4F6 : 0xFF111827;
        sub = dark ? 0xFF9CA3AF : 0xFF6B7280;
        card = dark ? 0xFF1B1E24 : 0xFFFFFFFF;
        setContentView(build());
        render();
        if (!ac.paired()) setup();
    }

    @Override protected void onResume() { super.onResume(); if (ac.paired()) ui.post(poll); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(poll); }

    // ---------- arayüz ----------

    View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout head = row();
        title = text("Klima", 26, fg);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView gear = text("⚙", 24, sub);
        gear.setPadding(dp(12), dp(4), 0, dp(4));
        gear.setOnClickListener(v -> setup());
        head.addView(gear);
        root.addView(head);
        info = text("", 14, sub);
        info.setOnClickListener(v -> refresh());
        root.addView(info);

        // sıcaklık kartı
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setBackground(round(card, 28));
        c.setPadding(pad, pad, pad, pad);
        LinearLayout tr = row();
        tr.setGravity(Gravity.CENTER);
        tr.addView(roundBtn("−", v -> send("SetTem", Math.max(16, st.optInt("SetTem", 24) - 1))));
        temp = text("--", 64, fg);
        temp.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        temp.setGravity(Gravity.CENTER);
        tr.addView(temp, new LinearLayout.LayoutParams(0, -2, 1));
        tr.addView(roundBtn("+", v -> send("SetTem", Math.min(30, st.optInt("SetTem", 24) + 1))));
        c.addView(tr);
        power = new ImageView(this);
        power.setImageResource(R.drawable.ic_power);
        power.setPadding(dp(18), dp(18), dp(18), dp(18));
        power.setContentDescription("Aç/Kapa");
        power.setOnClickListener(v -> send("Pow", 1 - st.optInt("Pow")));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(68), dp(68));
        plp.topMargin = dp(12);
        c.addView(power, plp);
        root.addView(c, margin(-1, dp(16)));

        root.addView(section("Mod"));
        GridLayout modes = grid(3);
        for (int i = 0; i < Ac.MODES.length; i++) { int m = i; add(modes, "Mod" + i, Ac.MODES[i], v -> send("Mod", m)); }
        root.addView(modes);

        root.addView(section("Fan hızı"));
        GridLayout fans = grid(6);
        for (int i = 0; i < Ac.FANS.length; i++) { int f = i; add(fans, "WdSpd" + i, Ac.FANS[i], v -> send("WdSpd", f, "Tur", 0, "Quiet", 0)); }
        root.addView(fans);

        root.addView(section("Kanat yönü"));
        GridLayout sw = grid(2);
        vsw = add(sw, null, "", v -> pick("Dikey kanat", VSW, "SwUpDn"));
        hsw = add(sw, null, "", v -> pick("Yatay kanat", HSW, "SwingLfRig"));
        root.addView(sw);

        root.addView(section("Özellikler"));
        GridLayout tg = grid(3);
        for (String[] t : TOGGLES) {
            add(tg, t[0], t[1], v -> {
                int n = st.optInt(t[0]) != 0 ? 0 : 1;
                if (t[0].equals("SwhSlp")) send("SwhSlp", n, "SlpMod", n);
                else if (t[0].equals("Tur")) send("Tur", n, "Quiet", 0);
                else if (t[0].equals("Quiet")) send("Quiet", n, "Tur", 0);
                else send(t[0], n);
            });
        }
        root.addView(tg);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            return in;
        });
        return sv;
    }

    void render() {
        accent = st.optInt("Mod") == 4 ? 0xFFF97316
                : Build.VERSION.SDK_INT >= 31 ? getColor(android.R.color.system_accent1_500) : 0xFF2F6FEB;
        boolean on = st.optInt("Pow") == 1;
        title.setText(ac.name());
        String via = ac.via().equals("cloud") ? "  ·  ☁ Bulut" : ac.via().equals("remote") ? "  ·  Uzak" : "";
        if (st.has("room") || st.has("Pow"))
            info.setText((on ? "Açık" : "Kapalı") + (st.has("room") ? "  ·  Oda " + st.optInt("room") + "°" : "") + via);
        temp.setText(st.has("SetTem") ? st.optInt("SetTem") + "°" : "--");
        power.setBackground(oval(on ? accent : (dark ? 0xFF2A2E36 : 0xFFE5E7EB)));
        power.setColorFilter(on ? Color.WHITE : sub);
        for (Map.Entry<String, TextView> e : chips.entrySet()) {
            String k = e.getKey();
            boolean sel = k.startsWith("Mod") || k.startsWith("WdSpd")
                    ? st.optInt(k.replaceAll("\\d+$", ""), -1) == Integer.parseInt(k.replaceAll("\\D", ""))
                    && (!k.startsWith("WdSpd") || (st.optInt("Tur") == 0 && st.optInt("Quiet") == 0))
                    : st.optInt(k) != 0;
            style(e.getValue(), sel);
        }
        vsw.setText("Dikey\n" + VSW[clamp(st.optInt("SwUpDn"), VSW.length)]);
        hsw.setText("Yatay\n" + HSW[clamp(st.optInt("SwingLfRig"), HSW.length)]);
        style(vsw, st.optInt("SwUpDn") != 0);
        style(hsw, st.optInt("SwingLfRig") != 0);
    }

    // ---------- işlemler ----------

    void refresh() {
        if (!ac.paired()) return;
        io.execute(() -> {
            try {
                JSONObject s = ac.status();
                ui.post(() -> { st = s; render(); Widget.render(this, s, null); });
            } catch (Exception e) {
                ui.post(() -> info.setText("Bağlantı yok: " + e.getMessage() + " (dokun: yenile)"));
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
                ui.post(() -> { st = s; render(); Widget.render(this, s, null); });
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

    GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    LinearLayout.LayoutParams margin(int w, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
        lp.topMargin = top;
        return lp;
    }

    TextView roundBtn(String s, View.OnClickListener l) {
        TextView t = text(s, 28, fg);
        t.setGravity(Gravity.CENTER);
        t.setBackground(oval(dark ? 0xFF2A2E36 : 0xFFF1F3F7));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        t.setOnClickListener(l);
        return t;
    }

    TextView section(String s) {
        TextView t = text(s.toUpperCase(), 12, sub);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        t.setLayoutParams(margin(-1, dp(22)));
        t.setPadding(dp(4), 0, 0, dp(8));
        return t;
    }

    GridLayout grid(int cols) {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(cols);
        return g;
    }

    TextView add(GridLayout g, String key, String label, View.OnClickListener l) {
        TextView t = text(label, 14, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(14), dp(6), dp(14));
        t.setOnClickListener(l);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        g.addView(t, lp);
        if (key != null) chips.put(key, t);
        style(t, false);
        return t;
    }

    void style(TextView t, boolean sel) {
        t.setBackground(round(sel ? accent : card, 16));
        t.setTextColor(sel ? Color.WHITE : fg);
    }
}
