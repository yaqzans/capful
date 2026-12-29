package android.hardware.fingerprint;

import android.os.CancellationSignal;
import android.os.Handler;

/** What phones up to Android 16 have. Only for the compiler, see build.gradle.kts. */
public class FingerprintManager {
    FingerprintManager() {}
    public boolean isHardwareDetected() { throw new RuntimeException(); }
    public boolean hasEnrolledFingerprints() { throw new RuntimeException(); }
    public void authenticate(CryptoObject crypto, CancellationSignal cancel, int flags, AuthenticationCallback callback, Handler handler) { throw new RuntimeException(); }

    public static final class CryptoObject {}
    public static class AuthenticationResult {}

    public abstract static class AuthenticationCallback {
        public void onAuthenticationError(int code, CharSequence message) {}
        public void onAuthenticationHelp(int code, CharSequence message) {}
        public void onAuthenticationSucceeded(AuthenticationResult result) {}
        public void onAuthenticationFailed() {}
    }
}
