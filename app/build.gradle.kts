import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.bufferedReader(Charsets.UTF_8).use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropsFile.exists() && !keystoreProps.getProperty("storeFile").isNullOrBlank()
val signDebugWithRelease = providers.gradleProperty("signDebugWithRelease")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
    .get()
val useReleaseSigningForDebug = signDebugWithRelease && hasReleaseKeystore
val coexistDebugBuild = providers.gradleProperty("coexistDebug")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(!useReleaseSigningForDebug)
    .get()
val includeAllAbis = providers.gradleProperty("includeAllAbis")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
    .get()

android {
    namespace = "cn.edu.haust.campusassistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "cn.edu.haust.campusassistant"
        minSdk = 26
        targetSdk = 36
        versionCode = 102
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (useReleaseSigningForDebug) {
                signingConfig = signingConfigs.getByName("release")
            }
            if (coexistDebugBuild) {
                applicationIdSuffix = ".debug"
                versionNameSuffix = "-beta"
            }
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
            buildConfigField("boolean", "SIGNED_WITH_RELEASE_KEY", useReleaseSigningForDebug.toString())
        }
        release {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (!includeAllAbis) {
                ndk {
                    abiFilters += listOf("arm64-v8a")
                }
            }
            buildConfigField("boolean", "SIGNED_WITH_RELEASE_KEY", hasReleaseKeystore.toString())
        }
    }

    sourceSets {
        getByName("debug") {
            if (coexistDebugBuild) {
                res.srcDir("src/debugCoexist/res")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
            }
        }
    }
}

roborazzi {
    outputDir.set(file("src/test/snapshots/images"))
}

dependencies {
    implementation(project(":core-scraper"))
    implementation(project(":kxm-coui"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.webkit)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)

    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.haze)
    implementation(libs.haze.materials)
    implementation(libs.kyant.backdrop)
    implementation(libs.maplibre.android)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
}
