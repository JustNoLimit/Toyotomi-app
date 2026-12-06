//! Gree yerel UDP protokolü (EWPE Smart / Toyotomi Gosai). Tek giriş: `handle(json) -> json`.
use aes::cipher::{generic_array::GenericArray, BlockDecrypt, BlockEncrypt, KeyInit};
use aes::Aes128;
use aes_gcm::{aead::AeadInPlace, Aes128Gcm, Nonce, Tag};
use base64::{
    alphabet,
    engine::{DecodePaddingMode, GeneralPurpose, GeneralPurposeConfig},
    Engine,
};
// Cihaz son karakterde artık bitli/dolgusuz base64 gönderebiliyor; çözerken hoşgörülü ol.
const B64: GeneralPurpose = GeneralPurpose::new(
    &alphabet::STANDARD,
    GeneralPurposeConfig::new()
        .with_decode_allow_trailing_bits(true)
        .with_decode_padding_mode(DecodePaddingMode::Indifferent),
);
use serde_json::{json, Map, Value};
use std::net::{ToSocketAddrs, UdpSocket};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

const KEY_ECB: &str = "a3K8Bx%2r8Y7#xDh";
const KEY_GCM: &str = "{yxAHAY_Lm6pbC/<";
const IV: [u8; 12] = [0x54, 0x40, 0x78, 0x44, 0x49, 0x67, 0x5a, 0x51, 0x6c, 0x5e, 0x63, 0x13];
const AAD: &[u8] = b"qualcomm-test";
const PORT: u16 = 7000;
// Gree+/EWPE bulut uygulama sabitleri (topluluk tersine mühendisliği, davo22/greeclimate)
const CLOUD_KEY: &str = "#G$&^jgfujy6ujxt";
const APP_ID: &str = "4920681951525131286";
const APP_HASH: &str = "0fa513124aa97781d1f3f40d61ca1a89";

const COLS: &[&str] = &[
    "Pow", "Mod", "SetTem", "TemUn", "TemSen", "WdSpd", "Air", "Blo", "Health", "SwhSlp", "SlpMod",
    "Lig", "SwingLfRig", "SwUpDn", "Quiet", "Tur", "StHt", "SvSt", "HeatCoolType",
];

type R<T> = Result<T, String>;
fn e<E: ToString>(x: E) -> String {
    x.to_string()
}

fn key16(k: &str) -> R<[u8; 16]> {
    k.as_bytes().try_into().map_err(|_| "anahtar 16 bayt olmalı".into())
}

fn encrypt(key: &str, gcm: bool, plain: &str) -> R<(String, Option<String>)> {
    let k = key16(key)?;
    let mut buf = plain.as_bytes().to_vec();
    if gcm {
        let tag = Aes128Gcm::new(&k.into())
            .encrypt_in_place_detached(Nonce::from_slice(&IV), AAD, &mut buf)
            .map_err(e)?;
        return Ok((B64.encode(buf), Some(B64.encode(tag))));
    }
    let pad = 16 - buf.len() % 16;
    buf.extend(std::iter::repeat(pad as u8).take(pad));
    let c = Aes128::new(&k.into());
    buf.chunks_mut(16).for_each(|b| c.encrypt_block(GenericArray::from_mut_slice(b)));
    Ok((B64.encode(buf), None))
}

fn decrypt(key: &str, pack: &str, tag: Option<&str>) -> R<Value> {
    let k = key16(key)?;
    let mut buf = B64.decode(pack).map_err(e)?;
    if let Some(t) = tag {
        let t = B64.decode(t).map_err(e)?;
        if t.len() != 16 {
            return Err("geçersiz etiket".into());
        }
        Aes128Gcm::new(&k.into())
            .decrypt_in_place_detached(Nonce::from_slice(&IV), AAD, &mut buf, Tag::from_slice(&t))
            .map_err(|_| "şifre çözülemedi (anahtar yanlış?)")?;
    } else {
        if buf.is_empty() || buf.len() % 16 != 0 {
            return Err("geçersiz paket".into());
        }
        let c = Aes128::new(&k.into());
        buf.chunks_mut(16).for_each(|b| c.decrypt_block(GenericArray::from_mut_slice(b)));
        // ponytail: dolguya güvenmek yerine son '}' sonrasını kes; bazı firmware'ler tuhaf dolgu yapıyor
        let end = buf.iter().rposition(|&b| b == b'}').ok_or("şifre çözülemedi (anahtar yanlış?)")?;
        buf.truncate(end + 1);
    }
    serde_json::from_slice(&buf).map_err(e)
}

fn pack(mac: &str, key: &str, gcm: bool, i: u8, body: &Value) -> R<Value> {
    let (p, tag) = encrypt(key, gcm, &body.to_string())?;
    let mut v = json!({"cid": "app", "i": i, "t": "pack", "uid": 0, "tcid": mac, "pack": p});
    if let Some(t) = tag {
        v["tag"] = t.into();
    }
    Ok(v)
}

/// key None = genel anahtar (tarama/eşleşme); GCM, yanıttaki "tag" alanından anlaşılır.
fn unpack(v: &Value, key: Option<&str>) -> R<Value> {
    let tag = v["tag"].as_str();
    let key = key.unwrap_or(if tag.is_some() { KEY_GCM } else { KEY_ECB });
    decrypt(key, v["pack"].as_str().ok_or("yanıtta pack yok")?, tag)
}

fn exchange(host: &str, req: &Value, key: Option<&str>) -> R<Value> {
    let addr = (host, PORT).to_socket_addrs().map_err(e)?.next().ok_or("adres çözülemedi")?;
    let s = UdpSocket::bind("0.0.0.0:0").map_err(e)?;
    s.set_read_timeout(Some(Duration::from_millis(1500))).map_err(e)?;
    let msg = req.to_string();
    let mut buf = [0u8; 4096];
    for _ in 0..2 {
        s.send_to(msg.as_bytes(), addr).map_err(e)?;
        if let Ok((n, _)) = s.recv_from(&mut buf) {
            let v: Value = serde_json::from_slice(&buf[..n]).map_err(e)?;
            return unpack(&v, key);
        }
    }
    Err("klima yanıt vermedi".into())
}

/// target: yayın adresi ya da tek bir IP.
fn scan(target: &str, ms: u64) -> R<Value> {
    let s = UdpSocket::bind("0.0.0.0:0").map_err(e)?;
    s.set_broadcast(true).map_err(e)?;
    s.send_to(br#"{"t":"scan"}"#, (target, PORT)).map_err(e)?;
    let end = Instant::now() + Duration::from_millis(ms);
    let mut out: Vec<Value> = vec![];
    let mut buf = [0u8; 4096];
    loop {
        let left = end.saturating_duration_since(Instant::now());
        if left.is_zero() {
            break;
        }
        s.set_read_timeout(Some(left)).map_err(e)?;
        let Ok((n, from)) = s.recv_from(&mut buf) else { break };
        let Ok(raw) = serde_json::from_slice::<Value>(&buf[..n]) else { continue };
        let Ok(d) = unpack(&raw, None) else { continue };
        let ip = from.ip().to_string();
        if out.iter().any(|o| o["ip"] == ip) {
            continue;
        }
        let mac = d["mac"].as_str().or(d["cid"].as_str()).unwrap_or("");
        out.push(json!({"ip": ip, "mac": mac, "name": d["name"], "ver": d["ver"], "lock": d["lock"], "gcm": raw["tag"].is_string()}));
    }
    Ok(json!({ "devices": out }))
}

fn bind(host: &str, mac: &str, gcm_first: bool) -> R<Value> {
    let mut err = vec![];
    for gcm in [gcm_first, !gcm_first] {
        let (key, body) = if gcm {
            (KEY_GCM, json!({"cid": mac, "mac": mac, "t": "bind", "uid": 0}))
        } else {
            (KEY_ECB, json!({"mac": mac, "t": "bind", "uid": 0}))
        };
        match exchange(host, &pack(mac, key, gcm, 1, &body)?, None) {
            Ok(r) if r["t"] == "bindok" => return Ok(json!({"key": r["key"], "gcm": gcm})),
            Ok(r) => err.push(format!("{}: {r}", if gcm { "GCM" } else { "ECB" })),
            Err(x) => err.push(format!("{}: {x}", if gcm { "GCM" } else { "ECB" })),
        }
    }
    Err(format!("eşleşme başarısız ({})", err.join("; ")).into())
}

fn status(host: &str, mac: &str, key: &str, gcm: bool) -> R<Value> {
    let req = pack(mac, key, gcm, 0, &json!({"cols": COLS, "mac": mac, "t": "status"}))?;
    dat_map(&exchange(host, &req, Some(key))?)
}

fn dat_map(r: &Value) -> R<Value> {
    let (Some(cols), Some(dat)) = (r["cols"].as_array(), r["dat"].as_array()) else {
        return Err("beklenmeyen durum yanıtı".into());
    };
    let mut m = Map::new();
    for (c, v) in cols.iter().zip(dat) {
        if let Some(c) = c.as_str() {
            m.insert(c.into(), v.clone());
        }
    }
    // ponytail: yeni firmware'ler oda sıcaklığını +40 ofsetli gönderir; 40 üstü = ofsetli kabul
    if let Some(t) = m.get("TemSen").and_then(Value::as_i64) {
        m.insert("room".into(), json!(if t >= 40 { t - 40 } else { t }));
    }
    Ok(Value::Object(m))
}

fn set(host: &str, mac: &str, key: &str, gcm: bool, p: &Map<String, Value>) -> R<Value> {
    let p = with_temp(p);
    let opt: Vec<&String> = p.keys().collect();
    let val: Vec<&Value> = p.values().collect();
    let req = pack(mac, key, gcm, 0, &json!({"opt": opt, "p": val, "t": "cmd"}))?;
    let r = exchange(host, &req, Some(key))?;
    if r["t"] != "res" || r.get("r").is_some_and(|c| c != 200) {
        return Err(format!("komut reddedildi: {r}"));
    }
    Ok(json!({"ok": true}))
}

fn with_temp(p: &Map<String, Value>) -> Map<String, Value> {
    let mut p = p.clone();
    if p.contains_key("SetTem") && !p.contains_key("TemUn") {
        p.insert("TemUn".into(), json!(0)); // ponytail: yalnız °C
        p.insert("TemRec".into(), json!(0));
    }
    p
}

/// Bulutta komutlar tek tek gider: önce Mod, sıcaklık grubu birlikte, en son Pow (greeclimate sırası).
fn cloud_cmds(p: &Map<String, Value>) -> Vec<Value> {
    let p = with_temp(p);
    let temp = ["SetTem", "TemRec", "TemUn"];
    let mut groups: Vec<Vec<&String>> = vec![];
    groups.extend(p.keys().filter(|k| *k == "Mod").map(|k| vec![k]));
    let t: Vec<&String> = p.keys().filter(|k| temp.contains(&k.as_str())).collect();
    if !t.is_empty() {
        groups.push(t);
    }
    groups.extend(p.keys().filter(|k| !["Mod", "Pow"].contains(&k.as_str()) && !temp.contains(&k.as_str())).map(|k| vec![k]));
    groups.extend(p.keys().filter(|k| *k == "Pow").map(|k| vec![k]));
    // bip bayrağı her komutla gitmeli, tek başına değil
    let buzz = p.keys().find(|k| *k == "Buzzer_ON_OFF");
    groups.retain(|g| g.len() != 1 || Some(g[0]) != buzz);
    groups
        .into_iter()
        .map(|mut g| {
            g.extend(buzz);
            json!({"t": "cmd", "opt": g, "p": g.iter().map(|k| &p[k.as_str()]).collect::<Vec<_>>()})
        })
        .collect()
}

fn md5(s: &str) -> String {
    use md5::Digest;
    format!("{:x}", md5::Md5::digest(s.as_bytes()))
}

/// UTC "YYYY-MM-DD HH:MM:SS" (Hinnant civil_from_days).
fn utc(secs: u64) -> String {
    let (d, s) = ((secs / 86400) as i64, secs % 86400);
    let z = d + 719468;
    let era = z.div_euclid(146097);
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe + era * 400 + (m <= 2) as i64;
    format!("{y:04}-{m:02}-{day:02} {:02}:{:02}:{:02}", s / 3600, s / 60 % 60, s % 60)
}

/// Bulut HTTP gövdesi: api imzası + datVc + alanlar, AES-ECB(CLOUD_KEY), base64.
/// "h" verilirse giriş: psw = md5(h + t), t alanı eklenir.
fn cloud_body(q: &Value, now: u64) -> R<Value> {
    let t = utc(now);
    let mut f = q["fields"].as_object().cloned().unwrap_or_default();
    if let Some(h) = q["h"].as_str() {
        f.insert("psw".into(), md5(&format!("{h}{t}")).into());
        f.insert("t".into(), t.clone().into());
    }
    let str_of = |v: &Value| match v {
        Value::String(s) => s.clone(),
        Value::Array(a) => a.iter().map(|x| x.as_str().map(String::from).unwrap_or(x.to_string())).collect::<Vec<_>>().join("_"),
        v => v.to_string(),
    };
    let sign: Vec<String> = q["sign"].as_array().into_iter().flatten().filter_map(Value::as_str).map(|k| str_of(&f[k])).collect();
    f.insert("api".into(), json!({"appId": APP_ID, "r": now, "t": t, "vc": md5(&format!("{APP_ID}_{APP_HASH}_{t}_{now}"))}));
    f.insert("datVc".into(), md5(&format!("{APP_HASH}_{}", sign.join("_"))).into());
    Ok(json!({ "body": encrypt(CLOUD_KEY, false, &Value::Object(f).to_string())?.0 }))
}

pub fn handle(req: &str) -> String {
    let run = || -> R<Value> {
        let q: Value = serde_json::from_str(req).map_err(e)?;
        let s = |k: &str| q[k].as_str().unwrap_or("");
        let gcm = q["gcm"].as_bool().unwrap_or(false);
        match s("op") {
            "scan" => scan(s("target"), q["ms"].as_u64().unwrap_or(2500)),
            "bind" => bind(s("ip"), s("mac"), gcm),
            "status" => status(s("ip"), s("mac"), s("key"), gcm),
            "set" => set(s("ip"), s("mac"), s("key"), gcm, q["p"].as_object().ok_or("p yok")?),
            // --- bulut: taşıma Java'da (TLS), protokol burada ---
            "cloud_hash" => Ok(json!({"h": md5(&(md5(s("password")) + s("password")))})),
            "cloud_body" => cloud_body(&q, SystemTime::now().duration_since(UNIX_EPOCH).map_err(e)?.as_secs()),
            "cloud_open" => decrypt(CLOUD_KEY, s("enRes"), None),
            "packs" => {
                let bodies = match q["p"].as_object() {
                    Some(p) => cloud_cmds(p),
                    None => vec![json!({"cols": COLS, "mac": s("mac"), "t": "status"})],
                };
                let mut out = vec![];
                for b in bodies {
                    let mut v = pack(s("mac"), s("key"), gcm, 0, &b)?;
                    v["uid"] = q["uid"].clone();
                    v["cid"] = q.get("cid").cloned().unwrap_or("app".into());
                    out.push(v.to_string());
                }
                Ok(json!({ "packs": out }))
            }
            // zamanlayıcı vb. ham gövde — yerel UDP, cihaz anahtarı
            "lan" => exchange(s("ip"), &pack(s("mac"), s("key"), gcm, 0, &q["body"])?, Some(s("key"))),
            // zamanlayıcı vb. ham gövde — bulut için tek zarf üret
            "pack1" => {
                let mut v = pack(s("mac"), s("key"), gcm, 0, &q["body"])?;
                v["uid"] = q["uid"].clone();
                v["cid"] = q.get("cid").cloned().unwrap_or("app".into());
                Ok(json!({ "pack": v.to_string() }))
            }
            // tanı: önce cihaz anahtarı, olmazsa genel anahtar; iç JSON olduğu gibi
            "open_any" => {
                let v: Value = serde_json::from_str(s("msg")).map_err(e)?;
                unpack(&v, Some(s("key"))).or_else(|_| unpack(&v, None))
            }
            "unpack" => {
                let v: Value = serde_json::from_str(s("msg")).map_err(e)?;
                let d = unpack(&v, Some(s("key")))?;
                if d["t"] == "dat" { dat_map(&d) } else { Ok(d) }
            }
            op => Err(format!("bilinmeyen işlem: {op}")),
        }
    };
    match run() {
        Ok(v) => v.to_string(),
        Err(err) => json!({ "error": err }).to_string(),
    }
}

#[no_mangle]
pub extern "system" fn Java_app_gosai_Native_call<'l>(
    mut env: jni::JNIEnv<'l>,
    _: jni::objects::JClass<'l>,
    req: jni::objects::JString<'l>,
) -> jni::sys::jstring {
    let req: String = env.get_string(&req).map(Into::into).unwrap_or_default();
    env.new_string(handle(&req)).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip() {
        // artık bitli son karakter ve eksik dolgu kabul
        assert_eq!(B64.decode("QR==").unwrap(), b"A");
        assert_eq!(B64.decode("QQ").unwrap(), b"A");
        for gcm in [false, true] {
            let k = if gcm { KEY_GCM } else { KEY_ECB };
            let (p, t) = encrypt(k, gcm, r#"{"t":"scan","x":"ü"}"#).unwrap();
            assert_eq!(decrypt(k, &p, t.as_deref()).unwrap()["x"], "ü");
            assert!(decrypt("0123456789abcdef", &p, t.as_deref()).is_err() || !gcm);
        }
    }

    #[test]
    fn cloud() {
        assert_eq!(utc(0), "1970-01-01 00:00:00");
        assert_eq!(utc(1_795_000_000), "2026-11-18 11:06:40");
        // Python referansıyla aynı: md5(md5(p)+p)
        assert_eq!(md5("abc"), "900150983cd24fb0d6963f7d28e17f72");
        let b = cloud_body(&json!({"fields": {"token": "tk", "uid": 7, "macs": ["a", "b"]}, "sign": ["token", "uid", "macs"]}), 0).unwrap();
        let d = decrypt(CLOUD_KEY, b["body"].as_str().unwrap(), None).unwrap();
        assert_eq!(d["datVc"], md5(&format!("{APP_HASH}_tk_7_a_b")));
        assert_eq!(d["api"]["vc"], md5(&format!("{APP_ID}_{APP_HASH}_1970-01-01 00:00:00_0")));
        let c = cloud_cmds(json!({"Pow": 1, "Lig": 0, "SetTem": 22, "Mod": 1}).as_object().unwrap());
        let opts: Vec<String> = c.iter().map(|x| x["opt"].to_string()).collect();
        assert_eq!(opts, [r#"["Mod"]"#, r#"["SetTem","TemRec","TemUn"]"#, r#"["Lig"]"#, r#"["Pow"]"#]);
        let c = cloud_cmds(json!({"Pow": 1, "Buzzer_ON_OFF": 1}).as_object().unwrap());
        assert_eq!(c[0]["opt"].to_string(), r#"["Pow","Buzzer_ON_OFF"]"#);
        assert_eq!(c.len(), 1);
    }

    /// Sahte klima (ECB ve GCM) üzerinden tarama → eşleşme → komut → durum.
    #[test]
    fn fake_device() {
        let dev = UdpSocket::bind(("127.0.0.1", PORT)).unwrap();
        std::thread::spawn(move || {
            let mut buf = [0u8; 4096];
            let mut st = json!({"Pow": 0, "SetTem": 24, "TemSen": 66});
            loop {
                let (n, from) = dev.recv_from(&mut buf).unwrap();
                let req: Value = serde_json::from_slice(&buf[..n]).unwrap();
                let gcm = req["tag"].is_string();
                let key = if gcm { KEY_GCM } else { "devicekey1234567" };
                let body = if req["t"] == "scan" {
                    json!({"t": "dev", "cid": "aabbcc", "mac": "aabbcc", "name": "Gosai", "ver": "V3.0"})
                } else {
                    let i = req["i"] == 1;
                    let d = unpack(&req, if i { None } else { Some(key) }).unwrap();
                    match d["t"].as_str().unwrap() {
                        "bind" => json!({"t": "bindok", "mac": "aabbcc", "key": key}),
                        "cmd" => {
                            for (o, v) in d["opt"].as_array().unwrap().iter().zip(d["p"].as_array().unwrap()) {
                                st[o.as_str().unwrap()] = v.clone();
                            }
                            json!({"t": "res", "r": 200, "opt": d["opt"], "p": d["p"]})
                        }
                        _ => {
                            let cols = d["cols"].as_array().unwrap().clone();
                            let dat: Vec<Value> = cols.iter().map(|c| st[c.as_str().unwrap()].clone()).collect();
                            json!({"t": "dat", "cols": cols, "dat": dat})
                        }
                    }
                };
                let generic = if gcm { KEY_GCM } else { KEY_ECB };
                let k = if body["t"] == "dev" || body["t"] == "bindok" { generic } else { key };
                let resp = pack("app", k, gcm, 0, &body).unwrap();
                dev.send_to(resp.to_string().as_bytes(), from).unwrap();
            }
        });

        let v: Value = serde_json::from_str(&handle(r#"{"op":"scan","target":"127.0.0.1","ms":500}"#)).unwrap();
        assert_eq!(v["devices"][0]["mac"], "aabbcc");
        for gcm in [false, true] {
            let b: Value =
                serde_json::from_str(&handle(&json!({"op":"bind","ip":"127.0.0.1","mac":"aabbcc","gcm":gcm}).to_string()))
                    .unwrap();
            assert_eq!(b["gcm"], gcm, "{b}");
            let base = json!({"ip":"127.0.0.1","mac":"aabbcc","key":b["key"],"gcm":gcm});
            let mut set = base.clone();
            set["op"] = "set".into();
            set["p"] = json!({"Pow": 1, "SetTem": 21});
            assert_eq!(handle(&set.to_string()), r#"{"ok":true}"#);
            let mut st = base.clone();
            st["op"] = "status".into();
            let s: Value = serde_json::from_str(&handle(&st.to_string())).unwrap();
            assert_eq!((s["Pow"].as_i64(), s["SetTem"].as_i64(), s["room"].as_i64()), (Some(1), Some(21), Some(26)));
        }
    }
}
