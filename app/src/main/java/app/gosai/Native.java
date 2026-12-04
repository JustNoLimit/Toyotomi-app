package app.gosai;

/** Rust çekirdeği (rust/src/lib.rs). İstek ve yanıt JSON. */
final class Native {
    static { System.loadLibrary("gosai"); }
    static native String call(String req);
}
