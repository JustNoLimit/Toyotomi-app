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

    JSONObject status() throws Exception {
        JSONObject s = run("status", new JSONObject());
        p.edit().putString("last", s.toString()).apply();
        return s;
    }

    void set(JSONObject params) throws Exception { run("set", new JSONObject().put("p", params)); }

    static JSONArray scan(String target) throws Exception {
        return call(new JSONObject().put("op", "scan").put("target", target)).getJSONArray("devices");
    }

    /** IP'ye tek hedefli tarama ile MAC'i al, eşleş, kaydet. */
    void pair(String ip, String remote) throws Exception {
        JSONArray d = scan(ip);
        if (d.length() == 0) throw new Exception(ip + " yanıt vermedi");
        JSONObject dev = d.getJSONObject(0);
        String mac = dev.getString("mac");
        JSONObject b = call(new JSONObject().put("op", "bind").put("ip", ip).put("mac", mac)
                .put("gcm", dev.optBoolean("gcm")));
        p.edit().putString("ip", ip).putString("remote", remote).putString("mac", mac)
                .putString("key", b.getString("key")).putBoolean("gcm", b.getBoolean("gcm"))
                .putString("name", dev.optString("name", "Klima")).putString("via", "ip").apply();
    }
}
