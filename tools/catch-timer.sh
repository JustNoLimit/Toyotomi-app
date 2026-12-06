#!/usr/bin/env bash
# EWPE Smart'ın klimaya gönderdiği zamanlayıcı komutunu yakalar.
# Gereksin: rootlu telefon adb ile bağlı, python3+pip, internet.
set -euo pipefail
cd "$(dirname "$0")"

echo "== 1) adb cihaz"
adb devices -l | grep -w device || { echo "HATA: telefon görünmüyor (USB hata ayıklama açık mı?)"; exit 1; }

echo "== 2) frida-tools"
command -v frida >/dev/null 2>&1 || pip install --user -q frida-tools
export PATH="$HOME/.local/bin:$PATH"
FV=$(frida --version)
echo "frida sürümü: $FV"

echo "== 3) telefon mimarisi"
ABI=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
case "$ABI" in
  arm64*) FA=android-arm64 ;;
  armeabi*) FA=android-arm ;;
  x86_64) FA=android-x86_64 ;;
  x86) FA=android-x86 ;;
  *) echo "bilinmeyen abi $ABI"; exit 1 ;;
esac
echo "abi: $ABI -> $FA"

echo "== 4) frida-server indir ($FV $FA)"
SRV="frida-server-$FV-$FA"
if [ ! -f "$SRV" ]; then
  curl -fL "https://github.com/frida/frida/releases/download/$FV/$SRV.xz" -o "$SRV.xz"
  xz -df "$SRV.xz"
fi

echo "== 5) frida-server telefona at ve başlat"
adb push "$SRV" /data/local/tmp/frida-server >/dev/null
adb shell "su -c 'chmod 755 /data/local/tmp/frida-server'"
adb shell "su -c 'killall frida-server 2>/dev/null; /data/local/tmp/frida-server -D'" || true
sleep 2
frida-ps -U >/dev/null && echo "frida-server çalışıyor"

echo "== 6) EWPE paket adı"
PKG=$(adb shell pm list packages | tr -d '\r' | sed 's/package://' | grep -iE 'ewpe|gree' | head -1)
[ -n "$PKG" ] || { echo "HATA: EWPE paketi bulunamadı"; adb shell pm list packages | grep -iE 'ewpe|gree'; exit 1; }
echo "paket: $PKG"

echo "== 7) HOOK BAŞLIYOR =="
echo ">>> Şimdi EWPE açılacak. Uygulamada: zamanlayıcı EKLE (gün+mod+sıcaklık), KAYDET, birini AÇ/KAPAT, birini SİL."
echo ">>> Yakalanan komutlar hem ekrana hem catch-timer.log dosyasına yazılır. Bitince Ctrl+C."
frida -U -f "$PKG" -l ewpe-hook.js 2>&1 | tee catch-timer.log
