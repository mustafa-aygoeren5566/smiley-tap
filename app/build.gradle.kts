plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "de.x4tapper"
    compileSdk = 35
    defaultConfig { applicationId = "de.x4tapper"; minSdk = 26; targetSdk = 35; versionCode = 3; versionName = "3.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
