import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun loadProps(path: String): Properties {
    val p = Properties()
    val f = rootProject.file(path)
    if (f.exists()) {
        FileInputStream(f).use { p.load(it) }
    }
    return p
}

val envProps = loadProps("env.properties")
val keystoreProps = loadProps("keystore.properties")

fun env(name: String): String =
    envProps.getProperty(name)
        ?: System.getenv(name)
        ?: dummyEnv[name]
        ?: error("Missing env property: $name")

fun envOpt(name: String): String? =
    envProps.getProperty(name)
        ?: System.getenv(name)

fun ksOpt(name: String): String? =
    keystoreProps.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: System.getenv(name)?.takeIf { it.isNotBlank() }

/** Lets unit tests / local debug configure without env.properties. */
val dummyEnv = mapOf(
    "DEV_BACKEND_URL" to "https://dev.invalid",
    "DEV_WEB_CLIENT_ID" to "dummy-dev-web-client-id.apps.googleusercontent.com",
    "PROD_BACKEND_URL" to "https://prod.invalid",
    "PROD_WEB_CLIENT_ID" to "dummy-prod-web-client-id.apps.googleusercontent.com",
)

val releaseStorePath = ksOpt("storeFile")
val canSignRelease = !releaseStorePath.isNullOrBlank() &&
    !ksOpt("storePassword").isNullOrBlank() &&
    !ksOpt("keyAlias").isNullOrBlank() &&
    !ksOpt("keyPassword").isNullOrBlank() &&
    file(releaseStorePath!!).isFile

android {
    namespace = "com.imkolganov.datagate"
    compileSdk = 37
    // Must be installed: without it AGP cannot find llvm-strip and packages .so with debug info.
    ndkVersion = "29.0.14206865"

    externalNativeBuild {
        cmake {
            path = file("../native-openvpn3/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    defaultConfig {
        applicationId = "com.imkolganov.datagate"
        minSdk = 24
        targetSdk = 36
        versionCode = 25
        // Keep native-openvpn3/CMakeLists.txt DATAGATE_OPENVPN_VERSION in sync with versionName.
        versionName = "1.0.25"

        val githubRepo = (project.findProperty("github.repo") as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: "IMKolganov/DataGateAndroid"
        buildConfigField("String", "GITHUB_RELEASES_REPO", "\"$githubRepo\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // Phones and TV boxes: ARM only. Separate non-ARM build: -Pdatagate.abis=x86,x86_64
            val abis = (project.findProperty("datagate.abis") as String?)?.split(",")?.map { it.trim() }
            abiFilters += abis ?: listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = ksOpt("storePassword")
                keyAlias = ksOpt("keyAlias")
                keyPassword = ksOpt("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // default debug signing
        }

        release {
            isMinifyEnabled = false
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    flavorDimensions += "env"

    productFlavors {
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"

            resValue("string", "app_name", "DataGate Dev")

            buildConfigField("String", "BACKEND_BASE_URL", "\"${env("DEV_BACKEND_URL")}\"")
            buildConfigField("String", "WEB_CLIENT_ID", "\"${env("DEV_WEB_CLIENT_ID")}\"")
            buildConfigField("String", "CRASH_REPORT_TOKEN", "\"${envOpt("DEV_CRASH_REPORT_TOKEN") ?: ""}\"")
        }

        create("prod") {
            dimension = "env"

            resValue("string", "app_name", "DataGate")

            buildConfigField("String", "BACKEND_BASE_URL", "\"${env("PROD_BACKEND_URL")}\"")
            buildConfigField("String", "WEB_CLIENT_ID", "\"${env("PROD_WEB_CLIENT_ID")}\"")
            buildConfigField("String", "CRASH_REPORT_TOKEN", "\"${envOpt("PROD_CRASH_REPORT_TOKEN") ?: ""}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    packaging {
        jniLibs {
            // Universal APK carries two ABIs: compress .so to cut download size; only one gets extracted on install.
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

// BouncyCastle is not an app dependency: it only reaches the Robolectric unit-test classpath and the
// lint/test-platform tool classpaths, so it never ships in the APK and minSdk is unaffected. The
// stale transitive versions (1.78.1, 1.79) still trip dependency scanners on CVE-2026-8763, so pin
// the whole group — bcprov/bcpkix/bcutil must stay on one version.
val bouncyCastleVersion = libs.versions.bouncycastle.get()
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.bouncycastle") {
            useVersion(bouncyCastleVersion)
            because("CVE-2026-8763: name-constraint bypass, fixed in 1.85")
        }
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.material.icons.extended)

    // Official XTLS/libXray Android AAR (submodule: native-libxray).
    // Produce with: ./scripts/libxray/build-android.sh download
    val libXrayAar = file("libs/libxray.aar")
    check(libXrayAar.isFile) {
        "Missing ${libXrayAar.path}. Run: ./scripts/libxray/build-android.sh download " +
            "(see docs/BUILD_LIBXRAY.md)"
    }
    implementation(files(libXrayAar))

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.credential.manager.core)
    implementation(libs.androidx.credential.manager.play)
    implementation(libs.googleid)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.microsoft.signalr)
    implementation(libs.gson)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.compose.material)
    implementation(libs.vico.compose.m3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
