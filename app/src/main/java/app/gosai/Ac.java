package app.gosai;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kayıtlı klima + engelleyici ağ çağrıları (ana iş parçacığında çağırma). */
final class Ac {
    static final String[] MODES = {"Otomatik", "Soğutma", "Nem alma", "Fan", "Isıtma"};
    static final String[] FANS = {"Oto", "1", "2", "3", "4", "5"};

    final SharedPreferences p;
    final Cloud cloud;

    Ac(Context c) { p = c.getSharedPreferences("ac", 0); cloud = new Cloud(p); }

    boolean paired() { return p.contains("key") || cloud.ready(); }

    String name() { return p.getString("name", p.getString("cname", "Klima")); }

    String mac() { String m = p.getString("mac", ""); return m.isEmpty() ? p.getString("cmac", "") : m; }

    JSONObject last() {
        try { return new JSONObject(p.getString("last", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONObject call(JSONObject req) throws Exception {
        JSONObject r = new JSONObject(Native.call(req.toString()));
        if (r.has("error")) throw new Exception(r.getString("error"));
        return r;
    }

    /** Yollar: yerel IP, uzak adres, bulut. Önce en son çalışan denenir. */
    private JSONObject run(String op, JSONObject req) throws Exception {
        java.util.List<String> ways = new java.util.ArrayList<>();
        if (p.contains("key")) { ways.add("ip"); ways.add("remote"); }
        if (cloud.ready()) ways.add("cloud");
        String via = p.getString("via", "ip");
        if (ways.remove(via)) ways.add(0, via);
        req.put("op", op).put("mac", p.getString("mac", "")).put("key", p.getString("key", ""))
           .put("gcm", p.getBoolean("gcm", false));
        Exception last = new Exception("bağlantı ayarı yok");
        for (String w : ways) {
            String host = p.getString(w, "");
            if (!w.equals("cloud") && host.isEmpty()) continue;
            try {
                JSONObject r = !w.equals("cloud") ? call(req.put("ip", host))
                        : op.equals("status") ? cloud.status() : cloud.set(req.getJSONObject("p"));
                p.edit().putString("via", w).apply();
                return r;
            } catch (Exception e) { last = e; }
        }
        throw last;
    }

    String via() { return p.getString("via", ""); }

    /** Zamanlayıcı ham gövdesini (setT/queryT/updateT/deleteT) ip/remote/cloud sırasıyla gönderir. */
    JSONObject timer(JSONObject body, String want) throws Exception {
        java.util.List<String> ways = new java.util.ArrayList<>();
        if (p.contains("key")) { ways.add("ip"); ways.add("remote"); }
        if (cloud.ready()) ways.add("cloud");
        String via = p.getString("via", "ip");
        if (ways.remove(via)) ways.add(0, via);
        Exception last = new Exception("bağlantı ayarı yok");
        for (String w : ways) {
            try {
                if (w.equals("cloud")) return cloud.timer(body, want);
                String host = p.getString(w, "");
                if (host.isEmpty()) continue;
                return call(new JSONObject().put("op", "lan").put("ip", host).put("mac", p.getString("mac", ""))
                        .put("key", p.getString("key", "")).put("gcm", p.getBoolean("gcm", false)).put("body", body));
            } catch (Exception e) { last = e; }
        }
        throw last;
    }

    JSONArray timers() throws Exception {
        return timer(new JSONObject().put("t", "queryT").put("index", 0).put("count", 10), "listT").optJSONArray("list");
    }

    void timerSave(JSONObject t, boolean isNew) throws Exception {
        timer(t.put("t", isNew ? "setT" : "updateT").put("tz", 3), "resT");
    }

    void timerDelete(int id) throws Exception { timer(new JSONObject().put("t", "deleteT").put("id", id), "resT"); }

    JSONObject status() throws Exception {
        JSONObject s = run("status", new JSONObject());
        p.edit().putString("last", s.toString()).apply();
        return s;
    }

    void set(JSONObject params) throws Exception {
        // "Ses" kapalıysa her komutla birlikte bip'i sustur (klima bu bayrağı durumda bildirmez)
        if (!p.getBoolean("beep", true)) params.put("Buzzer_ON_OFF", 1);
        run("set", new JSONObject().put("p", params));
    }

    static JSONArray scan(String target) throws Exception {
        return call(new JSONObject().put("op", "scan").put("target", target)).getJSONArray("devices");
    }

    /** IP'ye tek hedefli tarama ile MAC'i al, eşleş, kaydet. */
    void pair(String ip, String remote) throws Exception {
        JSONArray d = scan(ip);
        if (d.length() == 0) throw new Exception(ip + " yanıt vermedi");
        JSONObject dev = d.getJSONObject(0);
        String mac = dev.getString("mac");
        JSONObject b = cloudKey(ip, mac, dev.optBoolean("gcm"));
        if (b == null) {
            try {
                b = call(new JSONObject().put("op", "bind").put("ip", ip).put("mac", mac).put("gcm", dev.optBoolean("gcm")));
            } catch (Exception e) {
                throw new Exception(e.getMessage() + (dev.optInt("lock") == 1
                        ? " — klima kilitli (EWPE'de cihaz kilidi açık)" : " — önce Bulut girişi yap, anahtar oradan alınır"));
            }
        }
        p.edit().putString("ip", ip).putString("remote", remote).putString("mac", mac)
                .putString("key", b.getString("key")).putBoolean("gcm", b.getBoolean("gcm"))
                .putString("name", dev.optString("name", "Klima")).putString("via", "ip").apply();
    }

    /** Bulut cihaz anahtarı yerelde de geçerli: eşleşmeden doğrudan dene. MAC bulutta "00" ekli olabilir. */
    private JSONObject cloudKey(String ip, String mac, boolean gcm) {
        String cmac = p.getString("cmac", ""), ckey = p.getString("ckey", "");
        if (ckey.isEmpty() || mac.isEmpty() || !(cmac.startsWith(mac) || mac.startsWith(cmac))) return null;
        for (boolean g : new boolean[]{gcm, !gcm}) {
            try {
                call(new JSONObject().put("op", "status").put("ip", ip).put("mac", mac).put("key", ckey).put("gcm", g));
                return new JSONObject().put("key", ckey).put("gcm", g);
            } catch (Exception ignored) { }
        }
        return null;
    }

    /** Bulut girişinden sonra: aynı klimayı yerel ağda bul, bulut anahtarıyla yerel bağlantıyı kur. Bulamazsa sessiz. */
    void autoLocal() {
        try {
            String cmac = p.getString("cmac", "");
            JSONArray d = scan("255.255.255.255");
            for (int i = 0; i < d.length(); i++) {
                String mac = d.getJSONObject(i).optString("mac");
                if (!mac.isEmpty() && (cmac.startsWith(mac) || mac.startsWith(cmac))) {
                    pair(d.getJSONObject(i).getString("ip"), p.getString("remote", ""));
                    return;
                }
            }
        } catch (Exception ignored) { }
    }

    /** Tanı: yerel ağda tarama → durum (bulut anahtarı, ECB/GCM) → eşleşme; her adımın sonucu. */
    String localDiag() {
        StringBuilder o = new StringBuilder("== yerel adımlar\n");
        String mac = p.getString("cmac", ""), key = p.getString("ckey", "");
        try {
            JSONArray d = scan("255.255.255.255");
            o.append("tarama: ").append(d).append('\n');
            if (d.length() == 0) return o.toString();
            String ip = d.getJSONObject(0).getString("ip");
            try { o.append("tek hedef tarama: ").append(scan(ip)).append('\n'); }
            catch (Exception e) { o.append("tek hedef tarama HATA ").append(e.getMessage()).append('\n'); }
            for (boolean g : new boolean[]{false, true}) {
                try {
                    call(new JSONObject().put("op", "status").put("ip", ip).put("mac", mac).put("key", key).put("gcm", g));
                    o.append("durum (bulut anahtarı, ").append(g ? "GCM" : "ECB").append("): tamam\n");
                } catch (Exception e) { o.append("durum (bulut anahtarı, ").append(g ? "GCM" : "ECB").append("): ").append(e.getMessage()).append('\n'); }
            }
            try {
                JSONObject b = call(new JSONObject().put("op", "bind").put("ip", ip).put("mac", mac).put("gcm", false));
                o.append("eşleşme: tamam, gcm=").append(b.optBoolean("gcm")).append(", anahtar bulutla aynı: ")
                        .append(key.equals(b.optString("key"))).append('\n');
            } catch (Exception e) { o.append("eşleşme: ").append(e.getMessage()).append('\n'); }
        } catch (Exception e) { o.append("HATA ").append(e.getMessage()).append('\n'); }
        return o.toString();
    }
}
