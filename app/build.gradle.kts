plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Versioning: a versionName ending in "-dev" is built and verified by CI but never published as a release.
val valenceVersionName = "0.1.0-dev"
val valenceVersionCode = 1

android {
    namespace = "io.github.namanwtf.valence"
    // Compose 1.13 needs the 37.2 platform to compile against (the runtime minimum is still minSdk).
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.namanwtf.valence"
        minSdk = 31
        targetSdk = 37
        versionCode = valenceVersionCode
        versionName = valenceVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["timeout_msec"] = "180000"
    }

    // Release signing: the release workflow writes the keystore to the runner's temp dir and passes its location and the
    // passwords through these environment variables. Nothing is stored in the repository, and when they are absent the release
    // build type stays unsigned (CI then publishes only a clearly labelled debug test build).
    signingConfigs {
        val ksFile = System.getenv("VALENCE_RELEASE_KEYSTORE_FILE")
        if (!ksFile.isNullOrEmpty()) {
            create("valenceRelease") {
                storeFile = file(ksFile)
                storeType = "PKCS12"
                storePassword = System.getenv("VALENCE_RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("VALENCE_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("VALENCE_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("valenceRelease")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // The release configuration (R8, resource shrinking) signed with the debug key, with its own application id: the emulator
        // runs the code that ships (see tools/ci/smoke.sh). Never published.
        create("qa") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            matchingFallbacks += "release"
            isDebuggable = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
        ignoreTestSources = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":cosmos"))

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.window:window:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-tooling-preview")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.21")
    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
}

tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
