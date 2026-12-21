plugins { id("com.android.application") }
android {
    namespace = "es.inter2011.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "es.inter2011.app"
        minSdk = 24
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }
    val ks = file("inter.keystore")
    signingConfigs {
        create("inter") {
            storeFile = ks
            storePassword = System.getenv("KEYSTORE_PASS")
            keyAlias = "inter"
            keyPassword = System.getenv("KEYSTORE_PASS")
        }
    }
    buildTypes {
        release { isMinifyEnabled = false }
        debug { if (ks.exists()) signingConfig = signingConfigs.getByName("inter") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += listOf("mp4") }
}
dependencies {
    implementation(platform("org.jetbrains.kotlin:kotlin-bom:1.8.22"))
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
