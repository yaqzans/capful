// Android 17 took its first fingerprint class away. Phones before that still have it, and it is the only way to ask for a finger
// without Android's own window. This only tells the compiler what it looks like: nothing of this goes into the app.
plugins { id("com.android.library") }

android {
    namespace = "app.hishab.old"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    buildTypes { create("speed") { initWith(getByName("release")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
