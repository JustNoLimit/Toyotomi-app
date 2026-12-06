package app.gosai;

import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Base64;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Gree+/EWPE Avrupa bulutu. Protokol (imza, şifre, paket) Rust'ta; burada yalnız TLS taşıması.
 * API sunucusu normal sertifika doğrulamasıyla, MQTT/ağ geçidi geçerli zincir yoksa ilk bağlantıda sabitlenir (TOFU).
 */
final class Cloud {
    static final String API = "https://eugrih.gree.com", MQTT = "mqtt-eu.gree.com";
    static final int MQTT_PORT = 1984, TIMEOUT = 8000;

    final SharedPreferences p;

    Cloud(SharedPreferences p) { this.p = p; }

    boolean ready() { return p.contains("ckey"); }

    // ---------- HTTP API ----------

    private JSONObject api(String path, JSONObject fields, String... sign) throws Exception {
        JSONObject r = post(path, fields, sign);
        if (r.has("r") && r.optInt("r") != 200) throw new Exception(r.optString("msg", "bulut hatası " + r.opt("r")));
        return r.has("data") && r.opt("data") instanceof JSONObject ? r.getJSONObject("data") : r;
    }

    /** İmzalı istek; yanıt şifresi çözülmüş, "r" denetimi yok. Şifresiz yanıt gelirse {"raw": …}. */
    private JSONObject post(String path, JSONObject fields, String... sign) throws Exception {
        JSONObject req = new JSONObject().put("op", "cloud_body").put("fields", fields).put("sign", new JSONArray(sign));
        if (fields.has("user")) req.put("h", p.getString("ch", ""));
        String body = Ac.call(req).getString("body");
        HttpsURLConnection c = (HttpsURLConnection) new URL(API + path).openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.setRequestProperty("Gaen1", "5ac2bdf935bcca70");
        c.setRequestProperty("Charset", "utf-8");
        c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        if (c.getResponseCode() != 200) throw new Exception("bulut HTTP " + c.getResponseCode());
        String text = read(c.getInputStream());
        JSONObject o;
        try { o = new JSONObject(text); } catch (Exception e) { return new JSONObject().put("raw", text); }
        if (!o.has("enRes")) return o;
        return Ac.call(new JSONObject().put("op", "cloud_open").put("enRes", o.getString("enRes")));
    }

    // ---------- tanı (zamanlayıcı API'sini keşif) ----------

    static final String[] PROBES = {
            "GetCloudTimerOfHome", "GetCloudTimer", "GetCloudTimerOfDev", "GetCloudTimerList", "GetTimerOfHome",
            "AddCloudTimer", "AddCloudTimerOfHome", "CreateCloudTimer", "NewCloudTimer", "SaveCloudTimer", "SetCloudTimer",
            "ModCloudTimer", "ModCloudTimerOfHome", "ModifyCloudTimer", "UpdateCloudTimer", "EditCloudTimer",
            "DelCloudTimer", "DelCloudTimerOfHome", "DeleteCloudTimer", "RemoveCloudTimer",
            "EnableCloudTimer", "SwitchCloudTimer", "SetCloudTimerStatus", "ModCloudTimerStatus"};

    /**
     * Hesabın zamanlayıcılarını okur ve olası uçları yalnız {token, uid, homeId} ile dener:
     * zamanlayıcı alanı gönderilmediği için ekleme/silme uçları bir şey değiştiremez, eksik alan hatası döner.
     * Çıktıda token ve anahtarlar gizlenir.
     */
    String diag() {
        StringBuilder o = new StringBuilder("Gosai tanı\n");
        try {
            login();
            o.append("giriş: tamam\n");
            JSONArray homes = api("/App/GetHomes", auth(), "token", "uid").getJSONArray("home");
            for (int i = 0; i < homes.length(); i++) {
                Object home = homes.getJSONObject(i).get("id");
                o.append("\n== ev ").append(home).append('\n');
                JSONObject devs = post("/App/GetDevsInRoomsOfHomeV2", auth().put("homeId", home), "token", "uid", "homeId");
                o.append("cihazlar: ").append(clip(devs, 1500)).append('\n');
                for (String e : PROBES) {
                    String r;
                    try { r = clip(post("/App/" + e, auth().put("homeId", home), "token", "uid", "homeId"), 900); }
                    catch (Exception x) { r = "HATA " + x.getMessage(); }
                    o.append(e).append(" → ").append(r).append('\n');
                }
            }
        } catch (Exception e) { o.append("HATA ").append(e.getMessage()).append('\n'); }
        return o.toString();
    }

    private static String clip(JSONObject r, int max) {
        String s = r.toString().replaceAll("\"(token|key|ch|psw)\":\"[^\"]*\"", "\"$1\":\"***\"");
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private void login() throws Exception {
        JSONObject r = api("/App/UserLoginV2", new JSONObject().put("user", p.getString("cuser", "")), "user", "psw", "t");
        p.edit().putLong("uid", r.getLong("uid")).putString("token", r.getString("token")).apply();
    }

    private JSONObject auth() throws Exception {
        return new JSONObject().put("token", p.getString("token", "")).put("uid", p.getLong("uid", 0));
    }

    /** Giriş yap, hesaptaki klimaları döndür (mac, key, name, ver). Şifre yerine yalnız md5 özeti saklanır. */
    JSONArray setup(String user, String password) throws Exception {
        String h = Ac.call(new JSONObject().put("op", "cloud_hash").put("password", password)).getString("h");
        SharedPreferences.Editor ed = p.edit().putString("cuser", user).putString("ch", h);
        for (String k : p.getAll().keySet()) if (k.startsWith("pin:")) ed.remove(k);
        ed.apply();
        login();
        JSONArray out = new JSONArray();
        JSONArray homes = api("/App/GetHomes", auth(), "token", "uid").getJSONArray("home");
        for (int i = 0; i < homes.length(); i++) {
            JSONObject a = auth().put("homeId", homes.getJSONObject(i).get("id"));
            JSONArray rooms = api("/App/GetDevsInRoomsOfHomeV2", a, "token", "uid", "homeId").getJSONArray("rooms");
            for (int j = 0; j < rooms.length(); j++) {
                JSONArray devs = rooms.getJSONObject(j).getJSONArray("devs");
                for (int k = 0; k < devs.length(); k++) out.put(devs.getJSONObject(k));
            }
        }
        return out;
    }

    /** Klimayı seç; önce ECB, yanıt yoksa GCM dene. */
    void choose(JSONObject dev) throws Exception {
        p.edit().putString("cmac", dev.getString("mac").trim()).putString("ckey", dev.getString("key").trim())
                .putString("cver", dev.optString("ver", "")).putString("cname", dev.optString("name", "Klima").trim()).apply();
        try { p.edit().putBoolean("cgcm", false).apply(); status(); }
        catch (Exception e) { p.edit().putBoolean("cgcm", true).apply(); status(); }
    }

    // ---------- klima komutları ----------

    JSONObject status() throws Exception { return request(null); }

    JSONObject set(JSONObject params) throws Exception { return request(params); }

    /** Zamanlayıcı ham gövdesi; token düşerse bir kez yeniden giriş. */
    JSONObject timer(JSONObject body, String want) throws Exception {
        try { return timerSend(body, want); }
        catch (Exception e) { login(); return timerSend(body, want); }
    }

    private JSONObject timerSend(JSONObject body, String want) throws Exception {
        String mac = p.getString("cmac", "");
        JSONObject req = new JSONObject().put("op", "pack1").put("mac", mac).put("key", p.getString("ckey", ""))
                .put("gcm", p.getBoolean("cgcm", false)).put("uid", p.getLong("uid", 0)).put("body", body);
        boolean mqtt = mqttVersion(p.getString("cver", ""));
        if (mqtt) req.put("cid", String.valueOf(1_000_000_000L + new SecureRandom().nextInt(899_999_999)));
        String pack = Ac.call(req).getString("pack");
        return mqtt ? mqtt(mac, pack, want) : unpack(gateway(mac, pack));
    }

    /** Token süresi dolduysa bir kez yeniden giriş yapıp tekrar dener. */
    private JSONObject request(JSONObject params) throws Exception {
        try { return send(params); }
        catch (Exception e) { login(); return send(params); } // ponytail: hata kodları belgesiz, her hatada bir kez yeniden giriş
    }

    private JSONObject send(JSONObject params) throws Exception {
        String mac = p.getString("cmac", "");
        JSONObject req = new JSONObject().put("op", "packs").put("mac", mac).put("key", p.getString("ckey", ""))
                .put("gcm", p.getBoolean("cgcm", false)).put("uid", p.getLong("uid", 0));
        boolean mqtt = mqttVersion(p.getString("cver", ""));
        if (mqtt) req.put("cid", String.valueOf(1_000_000_000L + new SecureRandom().nextInt(899_999_999)));
        if (params != null) req.put("p", params);
        JSONArray packs = Ac.call(req).getJSONArray("packs");
        JSONObject last = null;
        String want = params == null ? "dat" : "res";
        for (int i = 0; i < packs.length(); i++) {
            last = mqtt ? mqtt(mac, packs.getString(i), want) : unpack(gateway(mac, packs.getString(i)));
            if (last.has("r") && last.optInt("r") != 200) throw new Exception("klima reddetti: " + last);
        }
        return last;
    }

    /** "V3.2" ve üstü MQTT, altı eski TLS ağ geçidi (greeclimate kuralı). */
    static boolean mqttVersion(String ver) {
        String[] v = ver.replaceAll("[^0-9.]", "").split("\\.");
        try { return Integer.parseInt(v[0]) > 3 || (Integer.parseInt(v[0]) == 3 && v.length > 1 && Integer.parseInt(v[1]) >= 2); }
        catch (Exception e) { return true; }
    }

    // ---------- eski ağ geçidi: tek satır gönder, tek satır al ----------

    private String gateway(String mac, String envelope) throws Exception {
        JSONArray online = api("/App/QueryOnline", auth().put("macs", new JSONArray().put(mac)), "token", "uid", "macs")
                .optJSONArray("online");
        if (online == null || online.length() == 0) throw new Exception("klima bulutta çevrimdışı");
        JSONObject o = online.getJSONObject(0);
        String svr = o.getString("svr");
        int c = svr.lastIndexOf(':');
        String host = svr.substring(0, c);
        int port = Integer.parseInt(svr.substring(c + 1));
        try (Socket s = o.optBoolean("isSSL") ? tls(host, port) : plain(host, port)) {
            s.getOutputStream().write((envelope + "\n").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            for (int ch; (ch = in.read()) != -1 && ch != '\n'; ) b.write(ch);
            return b.toString("UTF-8");
        }
    }

    // ---------- MQTT 3.1.1 (yalnız ihtiyaç olan paketler) ----------

    // ponytail: her istekte bağlan-kapat (~1 sn); gecikme can sıkarsa kalıcı bağlantı
    private JSONObject unpack(String msg) throws Exception {
        return Ac.call(new JSONObject().put("op", "unpack").put("key", p.getString("ckey", "")).put("msg", msg));
    }

    /**
     * Tanı: klimanın kendi MQTT kanallarını (yanıt, durum, bağlantı; denemek için istek) dinler ve gelen paketleri
     * cihaz anahtarıyla çözüp kaydeder. EWPE'nin gönderdiği zamanlayıcı komutunun biçimini görmek için.
     */
    String listen(int seconds) {
        StringBuilder o = new StringBuilder("== MQTT dinleme (" + seconds + " sn)\n");
        String mac = p.getString("cmac", "");
        long end = System.currentTimeMillis() + seconds * 1000L;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
        try { login(); } catch (Exception e) { return o.append("giriş HATA ").append(e.getMessage()).toString(); }
        // bağlantı koparsa (EWPE oturumu, arka plan kısıtı) süre dolana dek yeniden bağlan
        while (System.currentTimeMillis() < end) {
            try (SSLSocket s = tls(MQTT, MQTT_PORT)) {
                s.setSoTimeout(5000);
                OutputStream out = s.getOutputStream();
                DataInputStream in = new DataInputStream(s.getInputStream());
                String cid = String.format("app_%016x", new SecureRandom().nextLong());
                // keepalive 0: uzun dinlemede ping gerekmesin
                out.write(packet(0x10, str("MQTT"), new byte[]{4, (byte) 0xC2, 0, 0},
                        str(cid), str(String.valueOf(p.getLong("uid", 0))), str(p.getString("token", ""))));
                int ack = expect(in, 2)[1];
                o.append(f.format(new java.util.Date())).append(" bağlantı: ").append(ack).append('\n');
                if (ack == 4 || ack == 5) { login(); continue; }
                String[] topics = {"response/" + mac + "/#", "status/" + mac + "/#", "connect/" + mac, "request/" + mac};
                java.io.ByteArrayOutputStream sub = new java.io.ByteArrayOutputStream();
                sub.write(new byte[]{0, 1});
                for (String t : topics) { byte[] b = str(t); sub.write(b, 0, b.length); sub.write(1); }
                out.write(packet(0x82, sub.toByteArray()));
                byte[] sa = expect(in, 9);
                for (int i = 0; i < topics.length && i + 2 < sa.length; i++)
                    if (sa[i + 2] == (byte) 0x80) o.append("abone RED ").append(topics[i]).append('\n');
                while (System.currentTimeMillis() < end) {
                    int h;
                    try { h = in.readUnsignedByte(); } catch (java.net.SocketTimeoutException e) { continue; }
                    byte[] body = new byte[len(in)];
                    in.readFully(body);
                    if (h >> 4 != 3) continue;
                    int tl = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF), off = 2 + tl;
                    String topic = new String(body, 2, tl, StandardCharsets.UTF_8);
                    if (((h >> 1) & 3) > 0) { out.write(packet(0x40, new byte[]{body[off], body[off + 1]})); off += 2; }
                    String msg = new String(body, off, body.length - off, StandardCharsets.UTF_8);
                    String dec;
                    try {
                        JSONObject env = new JSONObject(msg);
                        String raw = Native.call(new JSONObject().put("op", "open_any").put("key", p.getString("ckey", ""))
                                .put("msg", msg).toString());
                        dec = "zarf t=" + env.optString("t") + " i=" + env.opt("i") + " → " + raw;
                    } catch (Exception e) { dec = msg.length() > 400 ? msg.substring(0, 400) + "…" : msg; }
                    // tam durum dökümü uzun; zamanlayıcıyla ilgili olmayan tekrarları kısalt
                    if (dec.contains("\"cols\"") && dec.length() > 600) dec = dec.substring(0, 120) + "… (" + dec.length() + " karakter)";
                    o.append(f.format(new java.util.Date())).append(' ').append(topic).append(": ").append(dec).append('\n');
                }
                out.write(new byte[]{(byte) 0xE0, 0});
            } catch (Exception e) {
                o.append(f.format(new java.util.Date())).append(" koptu: ").append(e.getMessage()).append('\n');
                try { Thread.sleep(2000); } catch (InterruptedException ie) { break; }
            }
        }
        return o.toString();
    }

    /** İstenen türde ("dat"/"res") yanıt gelene dek bekler; zaman aşımı TIMEOUT. */
    private JSONObject mqtt(String mac, String envelope, String want) throws Exception {
        try (SSLSocket s = tls(MQTT, MQTT_PORT)) {
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            String cid = String.format("app_%016x", new SecureRandom().nextLong());
            out.write(packet(0x10, str("MQTT"), new byte[]{4, (byte) 0xC2, 0, 60},
                    str(cid), str(String.valueOf(p.getLong("uid", 0))), str(p.getString("token", ""))));
            byte[] ack = expect(in, 2);
            if (ack[1] == 4 || ack[1] == 5) throw new AuthException();
            if (ack[1] != 0) throw new Exception("MQTT bağlantı reddi " + ack[1]);
            out.write(packet(0x82, new byte[]{0, 1}, str("response/" + mac + "/#"), new byte[]{1},
                    str("status/" + mac + "/#"), new byte[]{1}));
            expect(in, 9);
            out.write(packet(0x32, str("request/" + mac), new byte[]{0, 2}, envelope.getBytes(StandardCharsets.UTF_8)));
            while (true) {
                int h = in.readUnsignedByte();
                byte[] body = new byte[len(in)];
                in.readFully(body);
                if (h >> 4 != 3) continue; // PUBACK vb.
                int tl = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF), off = 2 + tl;
                if (((h >> 1) & 3) > 0) { out.write(packet(0x40, new byte[]{body[off], body[off + 1]})); off += 2; }
                JSONObject r;
                try { r = unpack(new String(body, off, body.length - off, StandardCharsets.UTF_8)); }
                catch (Exception e) { continue; } // başka biçimde bildirim
                boolean dat = !r.has("t"); // Rust "dat" yanıtını düz durum haritasına çevirir
                if (want.equals("dat") ? !dat : !want.equals(r.optString("t"))) continue;
                out.write(new byte[]{(byte) 0xE0, 0});
                return r;
            }
        }
    }

    private static byte[] expect(DataInputStream in, int type) throws Exception {
        int h = in.readUnsignedByte();
        byte[] b = new byte[len(in)];
        in.readFully(b);
        if (h >> 4 != type) throw new Exception("MQTT beklenmeyen paket " + (h >> 4));
        return b;
    }

    private static int len(DataInputStream in) throws Exception {
        int n = 0, mul = 1, b;
        do { b = in.readUnsignedByte(); n += (b & 127) * mul; mul *= 128; } while ((b & 128) != 0);
        return n;
    }

    private static byte[] str(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        byte[] r = new byte[b.length + 2];
        r[0] = (byte) (b.length >> 8);
        r[1] = (byte) b.length;
        System.arraycopy(b, 0, r, 2, b.length);
        return r;
    }

    private static byte[] packet(int header, byte[]... parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] x : parts) body.write(x, 0, x.length);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(header);
        int n = body.size();
        do { int d = n % 128; n /= 128; o.write(n > 0 ? d | 128 : d); } while (n > 0);
        o.write(body.toByteArray(), 0, body.size());
        return o.toByteArray();
    }

    // ---------- TLS: geçerli zincir + ana makine adı, yoksa sabitlenmiş açık anahtar ----------

    private Socket plain(String host, int port) throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), TIMEOUT);
        s.setSoTimeout(TIMEOUT);
        return s;
    }

    private SSLSocket tls(String host, int port) throws Exception {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init((KeyStore) null);
        X509TrustManager sys = (X509TrustManager) f.getTrustManagers()[0];
        String[] pin = {null};
        X509TrustManager tm = new X509TrustManager() {
            public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                try { sys.checkServerTrusted(chain, auth); }
                catch (CertificateException e) { pin[0] = sha256(chain[0].getPublicKey().getEncoded()); }
            }
            public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException { throw new CertificateException(); }
            public X509Certificate[] getAcceptedIssuers() { return sys.getAcceptedIssuers(); }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{tm}, null);
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(plain(host, port), host, port, true);
        s.startHandshake();
        String key = "pin:" + host;
        if (pin[0] == null) {
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.getSession())) {
                s.close();
                throw new Exception(host + " sertifikası bu adrese ait değil");
            }
        } else if (!p.contains(key)) {
            p.edit().putString(key, pin[0]).apply();
        } else if (!pin[0].equals(p.getString(key, ""))) {
            s.close();
            throw new Exception(host + " sertifikası değişti (bulut girişini yenile)");
        }
        return s;
    }

    private static String sha256(byte[] b) {
        try { return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }

    static final class AuthException extends Exception {
        AuthException() { super("bulut oturumu düştü"); }
    }
}
