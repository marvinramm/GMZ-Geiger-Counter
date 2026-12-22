import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.gmz.connect"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.gmz.connect"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    androidResources {
        // Only ship the app's own languages (drops unused library translations).
        localeFilters += listOf("en", "de", "fr", "es", "it", "nl")
        generateLocaleConfig = true // per-app language on Android 13+
    }

    // Every language stays in the app, because it can be changed inside the app
    bundle { language { enableSplit = false } }

    signingConfigs {
        // Signing key, first match wins:
        //  1. GMZ_KEYSTORE_FILE & co. environment variables (GitHub Actions, from the repository secrets)
        //  2. ~/.gmz/signing.properties (the maintainer's machine, never committed)
        //  3. the public development key from signing/ (forks and development builds)
        // Official releases are signed with the private key, so builds with the public key can't replace them.
        create("gmz") {
            val ks = System.getenv("GMZ_KEYSTORE_FILE")
            val local = File(System.getProperty("user.home"), ".gmz/signing.properties")
            if (!ks.isNullOrBlank()) {
                storeFile = file(ks)
                storePassword = System.getenv("GMZ_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GMZ_KEY_ALIAS")
                keyPassword = System.getenv("GMZ_KEY_PASSWORD")
            } else if (local.isFile) {
                val p = Properties().apply { local.inputStream().use { load(it) } }
                storeFile = File(local.parentFile, p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            } else {
                storeFile = rootProject.file("signing/gmz-shared.keystore")
                storePassword = "android"
                keyAlias = "gmz"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("gmz")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("gmz")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    lint {
        // New library versions are chosen by hand, together with the other apps.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        // False alarms: "seit dem", "%d per second"
        disable += listOf("Typos", "PluralsCandidate")
        warningsAsErrors = false
        abortOnError = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // ./gradlew :mobile:testDebugUnitTest -Pscreenshots renders the UI to docs/screenshots/
                it.systemProperty("roborazzi.test.record", project.hasProperty("screenshots").toString())
                it.systemProperty("gmz.screenshots", project.hasProperty("screenshots").toString())
                it.systemProperty("gmz.screenshotDir", rootProject.file("docs/screenshots").absolutePath)
                it.maxHeapSize = "3g"
            }
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Robolectric's Android image, resolved by Gradle (cached, works behind proxies) instead of at test time.
val robolectricRuntime: Configuration by configurations.creating
val copyRobolectricRuntime by tasks.registering(Sync::class) {
    from(robolectricRuntime)
    into(layout.buildDirectory.dir("robolectric-runtime"))
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-runtime").get().asFile.absolutePath)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    robolectricRuntime(libs.robolectric.android.all)
}
