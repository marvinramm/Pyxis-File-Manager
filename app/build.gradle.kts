plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.pyxis.files"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.pyxis.files"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "1.8.0"

        // Only the languages Pyxis is translated into (also strips library translations).
        resourceConfigurations += listOf("en", "de", "fr", "es", "it", "nl", "pt", "pl")
        // 32-bit x86 phones no longer exist; leaving them out keeps the APK smaller.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    signingConfigs {
        // Debug builds: shared project key from signing/ (only signs the separate ".debug" app).
        create("shared") {
            storeFile = rootProject.file("signing/pyxis-shared.keystore")
            storePassword = "android"
            keyAlias = "pyxis"
            keyPassword = "android"
        }
        // Release builds: own release key, provided via environment variables
        // (GitHub secrets in the release workflow, see docs/RELEASE.md).
        val ks = System.getenv("PYXIS_KEYSTORE_FILE")
        if (!ks.isNullOrBlank()) {
            create("release") {
                storeFile = file(ks)
                storePassword = System.getenv("PYXIS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PYXIS_KEY_ALIAS")
                keyPassword = System.getenv("PYXIS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            // R8 + resource shrinking keep the APK small.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the release key (local builds) the shared key is used; such APKs
            // cannot update an installed official release.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        generateLocaleConfig = true
    }
    packaging {
        // Compressed in the APK: a smaller download, unpacked once when installing.
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += listOf(
                "META-INF/*.version", "META-INF/versions/**", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module",
                "kotlin/**", "DebugProbesKt.bin"
            )
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Optional Maven mirror for Robolectric's Android runtime jars.
            System.getenv("ROBOLECTRIC_REPO")?.let { repo -> it.systemProperty("robolectric.dependency.repo.url", repo) }
            // PYXIS_SCREENSHOTS=1 renders the README screenshots (see ScreenshotRenderer).
            if (System.getenv("PYXIS_SCREENSHOTS") == "1") it.systemProperty("roborazzi.test.record", "true")
        }
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.ui:ui-tooling-preview")

    implementation("androidx.core:core-ktx:1.15.0")
    // EXIF: photo orientation, and removing location and device data (JPEG, PNG, WebP)
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // SMB 2/3 client
    implementation("com.hierynomus:smbj:0.15.0")

    // Video and music player
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    // ZIP, 7z, RAR and TAR (1.1.7 needs compileSdk 37)
    implementation("me.zhanghai.android.libarchive:library:1.1.6")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.39.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.39.0")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
