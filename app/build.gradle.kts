plugins { id("com.android.application") }
android {
    namespace = "com.s23hype.navbar"
    compileSdk { version = release(36) }
    defaultConfig {
        applicationId = "com.s23hype.navbar"
        minSdk = 35
        targetSdk = 35
        versionCode = 11
        versionName = "0.9.1-alpha"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { debug { isMinifyEnabled = false } }
}
dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.1")
}
