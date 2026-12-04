# Gosai Klima

EWPE Smart yerine hafif Android uygulaması (Toyotomi Gosai ve diğer Gree tabanlı klimalar). Bulut yok, hesap yok: klimayla doğrudan yerel UDP (port 7000) üzerinden konuşur.

- `rust/` — protokol çekirdeği (AES-ECB + AES-GCM firmware desteği), JNI ile çağrılır. `cargo test` sahte klimaya karşı test eder.
- `app/` — ince Java arayüzü + ana ekran widget'ı (aç/kapa, −/+, mod, fan). Ek kütüphane yok.

**Kontroller:** güç, mod (oto/soğutma/nem/fan/ısıtma), 16–30 °C, fan (oto, 1–5), turbo, sessiz, uyku, dikey/yatay kanat konum ve salınım, ekran ışığı, sağlık, X-Fan, enerji tasarrufu, 8 °C ısıtma, taze hava, oda sıcaklığı.

## Kurulum
1. Klima EWPE Smart ile Wi-Fi'a bağlanmış olmalı (bir kez). Router'da klimaya sabit IP ver.
2. APK'yı kur → ⚙ → "Ağda ara" ya da IP gir → "Eşleş" (evde, aynı Wi-Fi'da).

## Dışarıdan kontrol
Klima yalnızca yerel ağda dinler. Önerilen: evde Tailscale/WireGuard (router veya her zaman açık bir cihaz, subnet routing). Telefonda VPN açıkken klimanın yerel IP'si her yerden çalışır; farklı bir adres gerekiyorsa "Uzak adres" alanına yaz. Uygulama önce son çalışan adresi dener.
UDP 7000'i internete port yönlendirmek de çalışır ama önerilmez: protokolün anahtarları herkesçe bilinir, herkes klimanı kontrol edebilir.

## Derleme
```
rustup target add aarch64-linux-android armv7-linux-androideabi && cargo install cargo-ndk
./gradlew assembleRelease   # ANDROID_HOME / NDK gerekli
```
GitHub Actions her push'ta APK üretir (Actions → gosai-apk).
