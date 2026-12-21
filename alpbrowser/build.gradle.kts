plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// AlpBrowser: a standalone intercepting browser (WebView + the shared core-proxy MITM engine),
// driven entirely by a loopback control API so the AlpDroid agent has full control of the page,
// the network, and the decrypted TLS traffic. Deliberately lean — NO terminal/proot/Alpine
// pipeline (that lives in :app) — just browser + proxy + control bridge.
android {
    namespace = "com.alpdroid.browser"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.alpdroid.browser"
        minSdk = 26 // androidx.webkit.ProxyController + WebView interception
        targetSdk = 36
        versionCode = 28
        versionName = "0.6.16"
    }

    // Release signing mirrors :app — from the ALPDROID_* CI environment when present, else unsigned.
    // Debug uses AGP's default auto-generated debug key (alpdroid keeps no committed keystore).
    signingConfigs {
        val envStore = System.getenv("ALPDROID_KEYSTORE_FILE")?.let(::file)?.takeIf { it.isFile }
        if (envStore != null) {
            create("release") {
                storeFile = envStore
                storeType = "PKCS12"
                storePassword = System.getenv("ALPDROID_STORE_PASSWORD")
                keyAlias = System.getenv("ALPDROID_KEY_ALIAS")
                keyPassword = System.getenv("ALPDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            // BouncyCastle's bcprov/bcpkix/bcutil jars each ship an identical
            // META-INF/versions/9/OSGI-INF/MANIFEST.MF, so the APK resource merger fails on the
            // duplicate. We don't ship OSGi metadata in an APK — drop it. The related license
            // notices collide the same way across transitive deps; pick one.
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // BouncyCastle 1.8x jars each also ship META-INF/LICENSE.md (and NOTICE.md).
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/NOTICE.md"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core-proxy"))

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.webkit:webkit:1.12.1")

    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.json:json:20261213")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
