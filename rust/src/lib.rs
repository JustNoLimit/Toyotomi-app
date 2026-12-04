//! Gree yerel UDP protokolü (EWPE Smart / Toyotomi Gosai). Tek giriş: `handle(json) -> json`.
use aes::cipher::{generic_array::GenericArray, BlockDecrypt, BlockEncrypt, KeyInit};
use aes::Aes128;
use aes_gcm::{aead::AeadInPlace, Aes128Gcm, Nonce, Tag};
use base64::{engine::general_purpose::STANDARD as B64, Engine};
use serde_json::{json, Map, Value};
use std::net::{ToSocketAddrs, UdpSocket};
use std::time::{Duration, Instant};

const KEY_ECB: &str = "a3K8Bx%2r8Y7#xDh";
const KEY_GCM: &str = "{yxAHAY_Lm6pbC/<";
const IV: [u8; 12] = [0x54, 0x40, 0x78, 0x44, 0x49, 0x67, 0x5a, 0x51, 0x6c, 0x5e, 0x63, 0x13];
const AAD: &[u8] = b"qualcomm-test";
const PORT: u16 = 7000;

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
        out.push(json!({"ip": ip, "mac": mac, "name": d["name"], "ver": d["ver"], "gcm": raw["tag"].is_string()}));
    }
    Ok(json!({ "devices": out }))
}

fn bind(host: &str, mac: &str, gcm_first: bool) -> R<Value> {
    for gcm in [gcm_first, !gcm_first] {
        let (key, body) = if gcm {
            (KEY_GCM, json!({"cid": mac, "mac": mac, "t": "bind", "uid": 0}))
        } else {
            (KEY_ECB, json!({"mac": mac, "t": "bind", "uid": 0}))
        };
        if let Ok(r) = exchange(host, &pack(mac, key, gcm, 1, &body)?, None) {
            if r["t"] == "bindok" {
                return Ok(json!({"key": r["key"], "gcm": gcm}));
            }
        }
    }
    Err("eşleşme başarısız".into())
}

fn status(host: &str, mac: &str, key: &str, gcm: bool) -> R<Value> {
    let req = pack(mac, key, gcm, 0, &json!({"cols": COLS, "mac": mac, "t": "status"}))?;
    let r = exchange(host, &req, Some(key))?;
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
    let mut p = p.clone();
    if p.contains_key("SetTem") && !p.contains_key("TemUn") {
        p.insert("TemUn".into(), json!(0)); // ponytail: yalnız °C
        p.insert("TemRec".into(), json!(0));
    }
    let opt: Vec<&String> = p.keys().collect();
    let val: Vec<&Value> = p.values().collect();
    let req = pack(mac, key, gcm, 0, &json!({"opt": opt, "p": val, "t": "cmd"}))?;
    let r = exchange(host, &req, Some(key))?;
    if r["t"] != "res" || r.get("r").is_some_and(|c| c != 200) {
        return Err(format!("komut reddedildi: {r}"));
    }
    Ok(json!({"ok": true}))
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
        for gcm in [false, true] {
            let k = if gcm { KEY_GCM } else { KEY_ECB };
            let (p, t) = encrypt(k, gcm, r#"{"t":"scan","x":"ü"}"#).unwrap();
            assert_eq!(decrypt(k, &p, t.as_deref()).unwrap()["x"], "ü");
            assert!(decrypt("0123456789abcdef", &p, t.as_deref()).is_err() || !gcm);
        }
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
