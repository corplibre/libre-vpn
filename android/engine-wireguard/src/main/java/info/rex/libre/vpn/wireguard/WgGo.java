package info.rex.libre.vpn.wireguard;

import androidx.annotation.Nullable;

/** JNI bridge to wireguard-go (see go/). Not thread safe: call from one thread. */
final class WgGo {
    static {
        System.loadLibrary("wg-go");
    }

    private WgGo() {}

    /** Takes ownership of tunFd. Returns a handle, or a negative value on failure. */
    static native int wgTurnOn(String ifName, int tunFd, String settings);

    static native void wgTurnOff(int handle);

    static native int wgGetSocketV4(int handle);

    static native int wgGetSocketV6(int handle);

    /** The device state in UAPI format. Contains keys. */
    @Nullable static native String wgGetConfig(int handle);

    static native String wgVersion();
}
