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

    Ac(Context c) { p = c.getSharedPreferences("ac", 0); }

    boolean paired() { return p.contains("key"); }

    JSONObject last() {
        try { return new JSONObject(p.getString("last", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONObject call(JSONObject req) throws Exception {
        JSONObject r = new JSONObject(Native.call(req.toString()));
        if (r.has("error")) throw new Exception(r.getString("error"));
        return r;
    }

    /** Önce son çalışan adres, sonra diğeri (yerel IP / uzak adres). */
    private JSONObject run(String op, JSONObject req) throws Exception {
        String ip = p.getString("ip", ""), remote = p.getString("remote", "");
        String[] hosts = p.getBoolean("viaRemote", false) ? new String[]{remote, ip} : new String[]{ip, remote};
        req.put("op", op).put("mac", p.getString("mac", "")).put("key", p.getString("key", ""))
           .put("gcm", p.getBoolean("gcm", false));
        Exception last = new Exception("adres yok");
        for (String h : hosts) {
            if (h.isEmpty()) continue;
            try {
                JSONObject r = call(req.put("ip", h));
                p.edit().putBoolean("viaRemote", h.equals(remote) && !h.equals(ip)).apply();
                return r;
            } catch (Exception e) { last = e; }
        }
        throw last;
    }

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
                .putString("name", dev.optString("name", "Klima")).putBoolean("viaRemote", false).apply();
    }
}
