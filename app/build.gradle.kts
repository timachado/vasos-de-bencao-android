plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
android {
 namespace = "br.com.timachado.vasos"
 compileSdk = 35
 defaultConfig {
  applicationId = "br.com.timachado.vasos"
  minSdk = 26
  targetSdk = 35
  versionCode = 14
  versionName = "1.9.1"
 }
 buildFeatures { compose = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies {
 implementation("com.tom-roush:pdfbox-android:2.0.27.0")
 implementation("androidx.credentials:credentials:1.3.0")
 implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
 implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
 implementation(platform("androidx.compose:compose-bom:2024.12.01"))
 implementation("androidx.activity:activity-compose:1.10.0")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.compose.foundation:foundation")
 implementation("androidx.compose.material:material-icons-core")
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.json:json:20240303")
}


