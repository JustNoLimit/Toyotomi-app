# Gosai Klima

EWPE Smart yerine hafif Android uygulaması (Toyotomi Gosai ve diğer Gree tabanlı klimalar). Evde hesap gerekmez: klimayla doğrudan yerel UDP (port 7000) üzerinden konuşur. Dışarıdan kontrol için isteğe bağlı Gree bulutu (Avrupa). APK ~0,9 MB (EWPE Smart ~172 MB).

- `rust/` — protokol çekirdeği (AES-ECB + AES-GCM firmware desteği), JNI ile çağrılır. `cargo test` sahte klimaya karşı test eder.
- `app/` — ince Java arayüzü + ana ekran widget'ı (aç/kapa, −/+, mod, fan). Ek kütüphane yok.

**Kontroller:** güç, mod (oto/soğutma/nem/fan/ısıtma), 16–30 °C, fan (oto, 1–5), turbo, sessiz, uyku, dikey/yatay kanat konum ve salınım, ekran ışığı, sağlık, X-Fan, enerji tasarrufu, 8 °C ısıtma, taze hava, oda sıcaklığı, bip sesi.

**Zamanlayıcı:** klimanın kendi saatinde çalışır (telefon kapalıyken de), 10 kayıt, gün tekrarı, etkin/pasif. Firmware (WB05RT13) zamanlayıcıda yalnız aç/kapat saklar; mod/sıcaklık klimanın son ayarından gelir. Protokol: `setT` / `queryT` / `updateT` / `deleteT` (GCM, cihaz anahtarı).

**Görünüm:** EWPE düzeni, telefonun temasına göre açık/karanlık, animasyonlu küre.

**İndir:** [apk/Gosai.apk](apk/Gosai.apk)

## Kurulum
1. Klima EWPE Smart ile Wi-Fi'a bağlanmış olmalı (bir kez). Router'da klimaya sabit IP ver.
2. APK'yı kur → ⋮ → "Ağda ara" ya da IP gir → "Eşleş" (evde, aynı Wi-Fi'da).

## Dışarıdan kontrol
İki yol var; uygulama en son çalışanı önce dener (evde yerel, dışarıda otomatik geçiş).

1. **Bulut (Avrupa):** ⋮ → "Bulut" → EWPE Smart / Gree+ e-posta ve şifre. Komutlar `eugrih.gree.com` (giriş, cihaz listesi) ve `mqtt-eu.gree.com:1984` (MQTT, firmware ≥ V3.2) ya da Gree'nin eski TLS ağ geçidi üzerinden gider. Gree hesap başına tek oturuma izin verir: giriş yapınca EWPE Smart oturumu kapanır (ayrı hesap açıp aile üyesi olarak davet etmek bunu çözer). Şifre saklanmaz, yalnız `md5(md5(şifre)+şifre)` özeti tutulur. API resmî değildir (topluluk tersine mühendisliği), Gree değiştirirse bozulabilir. MQTT/ağ geçidi sertifikası geçerli zincir yoksa ilk bağlantıda sabitlenir.
2. **VPN:** Tailscale/WireGuard ile ev ağına bağlan; klimanın yerel IP'si ya da "Uzak adres" alanı kullanılır. Buluta veri gitmez.

UDP 7000'i internete port yönlendirmek önerilmez: protokolün anahtarları herkesçe bilinir.

## Derleme
```
rustup target add aarch64-linux-android armv7-linux-androideabi && cargo install cargo-ndk
./gradlew assembleRelease   # ANDROID_HOME / NDK gerekli
```
GitHub Actions her push'ta APK üretir (Actions → gosai-apk).
