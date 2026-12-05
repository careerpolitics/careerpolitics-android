import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.kotlin.compose)
}

// ============================================================================
// Load secrets from secrets.properties (never committed to Git)
// ============================================================================
val secretsPropertiesFile = rootProject.file("app/secrets.properties")
val secretsProperties = Properties()
if (secretsPropertiesFile.exists()) {
    secretsProperties.load(secretsPropertiesFile.inputStream())
} else {
    logger.warn("⚠️  secrets.properties not found. Using placeholder values.")
    logger.warn("📝 Copy secrets.properties.template to secrets.properties and fill in values.")
}

// Helper function to get secret or fallback to environment variable or default
fun getSecret(key: String, envVar: String? = null, default: String = ""): String {
    return secretsProperties.getProperty(key)
        ?: (envVar?.let { System.getenv(it) })
        ?: default
}

// ============================================================================
// Version — from the release tag (vX.Y.Z), not from this file
// ============================================================================
// release.yml passes the tag's X.Y.Z as APP_VERSION_NAME (or -PappVersionName=X.Y.Z).
// versionCode = X*10000 + Y*100 + Z, so it grows with every release (2.2.0 → 20200).
// Local builds without a version are "dev" with versionCode 1 and can't be uploaded over a release.
val appVersionName: String? = providers.gradleProperty("appVersionName")
    .orElse(providers.environmentVariable("APP_VERSION_NAME"))
    .orNull
    ?.takeIf { it.isNotBlank() }

fun versionCodeOf(name: String): Int {
    val parts = Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(name)?.destructured?.toList()?.map(String::toInt)
        ?: throw GradleException("App version must be X.Y.Z (got '$name')")
    val (major, minor, patch) = parts
    if (minor > 99 || patch > 99) throw GradleException("Minor and patch must be 0-99 (got '$name')")
    return major * 10_000 + minor * 100 + patch
}

// ============================================================================
// Robolectric's Android jar (libs.versions.toml): resolved by Gradle like any dependency (Maven Central, or the
// mirror configured on this machine) and copied here; the unit tests then run Robolectric offline from it
// ============================================================================
val robolectricAndroidAll: Configuration = configurations.create("robolectricAndroidAll") { isTransitive = false }
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-android-all")
val copyRobolectricAndroidAll = tasks.register<Copy>("copyRobolectricAndroidAll") {
    from(robolectricAndroidAll)
    into(robolectricJarsDir)
}

android {
    namespace = "com.murari.careerpolitics"
    // compileSdk 37 (required by Compose 1.13) only changes the APIs we compile against.
    // targetSdk stays 36 until the Android 17 behaviour changes are reviewed and tested.
    compileSdk = 37

    defaultConfig {
        applicationId = "com.murari.careerpolitics"
        minSdk = 29
        targetSdk = 36
        versionCode = appVersionName?.let(::versionCodeOf) ?: 1
        versionName = appVersionName ?: "dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // ========================================================================
        // BuildConfig Fields - Injected at compile time
        // ========================================================================
        // These values will be available as BuildConfig.FIELD_NAME in Kotlin code

        buildConfigField("String", "BASE_URL", "\"https://careerpolitics.com/\"")
        buildConfigField("String", "BASE_DOMAIN", "\"careerpolitics.com\"")
        buildConfigField("String", "FIREBASE_TOPIC", "\"all\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${getSecret("google.web.client.id", "GOOGLE_WEB_CLIENT_ID", "YOUR_WEB_CLIENT_ID.apps.googleusercontent.com")}\"")
    }

    // ========================================================================
    // Signing Configurations
    // ========================================================================
    signingConfigs {
        create("release") {
            // Load from secrets.properties or environment variables (CI/CD)
            storeFile = file(getSecret("keystore.path", "KEYSTORE_PATH", "release-keystore.jks"))
            storePassword = getSecret("keystore.password", "KEYSTORE_PASSWORD", "")
            keyAlias = getSecret("key.alias", "KEY_ALIAS", "release")
            keyPassword = getSecret("key.password", "KEY_PASSWORD", "")

            // Enable V2 signing for better security and faster verification
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = true
        }
    }

    buildTypes {
        // ====================================================================
        // DEBUG Build Type
        // ====================================================================
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false

            // Debug-specific BuildConfig fields
            // "ForemWebView" tells the platform this is the native app: it hides its web header/footer
            // and JS pull-to-refresh (the app draws its own navigation and pull-to-refresh)
            buildConfigField("String", "USER_AGENT", "\"ForemWebView/1 Android CareerPolitics-debug\"")
            buildConfigField("boolean", "ENABLE_LOGGING", "true")
            buildConfigField("boolean", "ENABLE_WEBVIEW_DEBUG", "true")
            buildConfigField("boolean", "ENABLE_CRASHLYTICS", "false")
            // Read by Crashlytics at startup (AndroidManifest meta-data): no debug crash uploads
            manifestPlaceholders["crashlyticsCollectionEnabled"] = "false"

        }

        // ====================================================================
        // RELEASE Build Type
        // ====================================================================
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

            // Production BuildConfig fields
            buildConfigField("String", "USER_AGENT", "\"ForemWebView/1 Android CareerPolitics\"")
            buildConfigField("boolean", "ENABLE_LOGGING", "false")
            buildConfigField("boolean", "ENABLE_WEBVIEW_DEBUG", "false")
            buildConfigField("boolean", "ENABLE_CRASHLYTICS", "true")
            manifestPlaceholders["crashlyticsCollectionEnabled"] = "true"

            // CRITICAL: Use release signing config for production
            signingConfig = signingConfigs.getByName("release")

            // Strip out native debug symbols
            ndk {
                debugSymbolLevel = "FULL" // Upload to Play Console for crash symbolication
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // Kotlin jvmTarget defaults to compileOptions.targetCompatibility with AGP built-in Kotlin.
    buildFeatures {
        buildConfig = true // Enable BuildConfig generation
        viewBinding = true
        compose = true // native screens (search, settings, account, now playing)
    }

    // ========================================================================
    // Lint Configuration
    // ========================================================================
    lint {
        // Fail the build on lint errors (warnings are reported but don't fail it)
        abortOnError = true
        checkReleaseBuilds = true

        // Check for security vulnerabilities
        enable += listOf(
            "HardcodedDebugMode",
            "HardcodedText",
            "SetJavaScriptEnabled",
            "ExportedReceiver",
            "ExportedService"
        )

        // Don't fail on warnings in debug builds
        warningsAsErrors = false
    }

    // ========================================================================
    // Packaging Options
    // ========================================================================
    packaging {
        resources {
            excludes += listOf(
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
    }

    // ========================================================================
    // Unit tests (plain JVM, and Robolectric for the Android classes)
    // ========================================================================
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Robolectric tests are named *RobolectricTest. -PskipRobolectric leaves them out (and the ~180 MB Android
            // jar they need): for slow networks; CI runs them.
            val skipRobolectric = providers.gradleProperty("skipRobolectric").isPresent
            all { test ->
                if (skipRobolectric) {
                    test.exclude("**/*RobolectricTest*")
                } else {
                    test.dependsOn(copyRobolectricAndroidAll)
                    test.systemProperty("robolectric.offline", "true")
                    test.systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
                }
            }
        }
    }
}

dependencies {
    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity) // enableEdgeToEdge(), predictive back, Photo Picker
    implementation(libs.appcompat)
    implementation(libs.browser)
    implementation(libs.constraintlayout)
    implementation(libs.androidx.webkit) // origin-restricted JS bridge
    implementation(libs.androidx.swiperefreshlayout) // native pull-to-refresh

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // ExoPlayer
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)

    // Firebase (versions managed by the BOM)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)

    // Google Play Billing (CP++ bought in the app; the server verifies and activates it)
    implementation(libs.billing.ktx)
    // Google Play in-app updates and in-app review
    implementation(libs.play.app.update.ktx)
    implementation(libs.play.review.ktx)

    // Background work (saved jobs' PDFs, retried device unregistering)
    implementation(libs.work.runtime.ktx)

    // OkHttp
    implementation(libs.okhttp)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    //splash
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.material)

    // Jetpack Compose (native screens; the WebView shell stays View-based)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Testing
    testImplementation(libs.junit)
    // Robolectric: Android classes (WebView, Intent, …) in local JVM tests
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    robolectricAndroidAll(libs.robolectric.android.all)
    // Real org.json for local JVM tests (android.jar only ships stubs)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
