plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "de.x4tapper"
    compileSdk = 35
    defaultConfig { applicationId = "de.x4tapper"; minSdk = 26; targetSdk = 35; versionCode = 12; versionName = "12.0" }
    buildFeatures { buildConfig = true }
    // SchlÃ¼ssel fÃ¼r die Fehlerberichte: liegt nur lokal in berichte.key (nicht im Repo)
    val berichtKey = rootProject.file("berichte.key").let { if (it.exists()) it.readText().trim() else "" }
    defaultConfig { buildConfigField("String", "BERICHT_KEY", "\"$berichtKey\"") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
