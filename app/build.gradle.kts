plugins {
    id("com.android.application")
}

// A missing VAD asset makes sherpa-onnx terminate the IME on the first microphone tap.
val verifySpeechAssets by tasks.registering {
    val detector = layout.projectDirectory.file("src/main/assets/silero_vad.int8.onnx")
    doLast {
        check(detector.asFile.length() == 212860L) {
            "Missing or incomplete Silero VAD. Run ./tools/fetch_deps.sh before building Reev."
        }
        for (abi in listOf("arm64-v8a", "armeabi-v7a")) {
            check(layout.projectDirectory.file("src/main/jniLibs/$abi/libreev_tinyasr.so").asFile.length() > 0L) {
                "Missing TinyASR for $abi. Run ./tools/build_tinyasr.sh before building Reev."
            }
            check(layout.projectDirectory.file("src/main/jniLibs/$abi/libreev_swipe.so").asFile.length() > 0L) {
                "Missing the swipe library for $abi. Run ./tools/build_swipe.sh before building Reev."
            }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(verifySpeechAssets) }

android {
    namespace = "com.asis.reev"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.asis.reev"
        minSdk = 26
        targetSdk = 36
        versionCode = 15
        versionName = "0.4.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        // Dependency-free on-device accessibility check; see app/src/androidTest.
        testInstrumentationRunner = "com.asis.reev.A11yProbe"
    }

    // Upload key comes from env vars (never committed). Release builds fail closed without them:
    // there is no fallback to the public debug key.
    val ksPath = System.getenv("REEV_KEYSTORE")
    val ksPass = System.getenv("REEV_KEYSTORE_PASSWORD")
    val keyPass = System.getenv("REEV_KEY_PASSWORD") ?: ksPass
    // Decided on the resolved task graph, so aggregate or abbreviated tasks (build, assemble, aR) can't slip past.
    gradle.taskGraph.whenReady {
        val packagesRelease = allTasks.any { Regex(""".*:(assemble|bundle|package|install|publish|sign)\w*Release.*""").matches(it.path) }
        if (packagesRelease && (ksPath.isNullOrBlank() || ksPass.isNullOrBlank() || keyPass.isNullOrBlank())) {
            throw GradleException("Release signing credentials are required: set REEV_KEYSTORE and REEV_KEYSTORE_PASSWORD (and REEV_KEY_PASSWORD if it differs). Refusing to fall back to the debug key.")
        }
    }
    signingConfigs {
        if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank()) create("upload") {
            storeFile = file(ksPath); storePassword = ksPass
            keyAlias = System.getenv("REEV_KEY_ALIAS") ?: "reev-upload"; keyPassword = keyPass
        }
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = false } }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

tasks.withType<Test>().configureEach {
    System.getenv("REEV_JNI")?.let { systemProperty("java.library.path", it) }
    if (System.getenv("REEV_REPLAY") != null) outputs.upToDateWhen { false }
}

dependencies {
    // Pinned and checksum-verified by tools/fetch_deps.sh.
    implementation(files("libs/sherpa-onnx-2.0.1.aar"))
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.customview:customview:1.0.0") // ExploreByTouchHelper (screen-reader nodes)
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    // org.json is a stub in unit tests; the real one lets Mode/history JSON round-trip be tested.
    testImplementation("org.json:json:20240303")
}
