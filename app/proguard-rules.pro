# Android calls these by name, and its class is only in phones up to Android 16 (see old/).
-dontwarn android.hardware.fingerprint.**
-keep class app.hishab.Finger$Answer { *; }
