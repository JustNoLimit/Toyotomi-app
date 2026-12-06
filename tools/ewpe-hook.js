// EWPE Smart: AES'e giren düz metni yakala. Zamanlayıcı JSON'u burada görünür.
Java.perform(function () {
  var Cipher = Java.use('javax.crypto.Cipher');
  function dump(tag, bytes) {
    if (!bytes) return;
    try {
      var s = '';
      for (var i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i] & 0xff);
      // yalnız JSON gövdeleri; gürültüyü ele
      if (s.indexOf('{') >= 0 && (s.indexOf('"t"') >= 0 || s.indexOf('opt') >= 0 || s.indexOf('Tmr') >= 0 || s.indexOf('Timer') >= 0))
        console.log('\n>>> ' + tag + ' ' + s + '\n');
    } catch (e) {}
  }
  // tüm doFinal aşırı yüklemelerini sar
  Cipher.doFinal.overloads.forEach(function (ov) {
    if (ov.argumentTypes.length && ov.argumentTypes[0].className === '[B') {
      ov.implementation = function () {
        var b = arguments[0];
        var start = arguments.length > 1 ? arguments[1] : 0;
        var len = arguments.length > 2 ? arguments[2] : (b ? b.length : 0);
        if (b && (start || len !== b.length)) {
          var slice = Java.array('byte', Array.prototype.slice.call(b).slice(start, start + len));
          dump('ENC', slice);
        } else dump('ENC', b);
        return ov.apply(this, arguments);
      };
    }
  });
  console.log('[hook] Cipher.doFinal sarıldı. EWPE icinde zamanlayici ekle/sil.');
});
