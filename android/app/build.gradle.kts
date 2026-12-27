plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

import java.net.URI
import java.util.Properties

val envProperties = Properties().apply {
    // 1. Check workspace root .env
    val rootEnv = rootProject.file(".env")
    if (rootEnv.exists()) {
        rootEnv.inputStream().use { load(it) }
    }
    // 2. Check android folder .env
    val androidEnv = rootProject.file("android/.env")
    if (androidEnv.exists()) {
        androidEnv.inputStream().use { load(it) }
    }
    // 3. Check local.properties
    val localProps = rootProject.file("local.properties")
    if (localProps.exists()) {
        localProps.inputStream().use { load(it) }
    }
}

fun getEnv(key: String, default: String = ""): String {
    return System.getenv(key) ?: envProperties.getProperty(key)?.trim() ?: default
}

android {
    namespace = "com.auralis.music"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.auralis.music"
        minSdk = 24
        targetSdk = 35
        versionCode = 15
        versionName = "1.1.4.6"
        testInstrumentationRunner = if (providers.gradleProperty("motionArtworkTests").isPresent)
            "com.auralis.music.MotionArtworkTestRunner" else "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        val webClientId = getEnv("GOOGLE_WEB_CLIENT_ID", "30030184374-pe7h8deq7qp2josb62junld16udgnnin.apps.googleusercontent.com")
        val youtubeApiKey = getEnv("YOUTUBE_API_KEY", "")
        val spotifyClientId = getEnv("SPOTIFY_CLIENT_ID", "")
        val spotifyClientSecret = getEnv("SPOTIFY_CLIENT_SECRET", "")
        val spicyPublishableKey = getEnv("SPICY_LYRICS_PUBLISHABLE_KEY", "")
        require(spicyPublishableKey.isEmpty() || Regex("sl_pk_[A-Za-z0-9_-]+").matches(spicyPublishableKey)) {
            "SPICY_LYRICS_PUBLISHABLE_KEY must be a native publishable key"
        }
        buildConfigField("String", "SPICY_LYRICS_PUBLISHABLE_KEY", "\"$spicyPublishableKey\"")

        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$webClientId\"")
        buildConfigField("String", "YOUTUBE_API_KEY", "\"$youtubeApiKey\"")
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("String", "SPOTIFY_CLIENT_SECRET", "\"$spotifyClientSecret\"")
        val realtimeUrl = providers.gradleProperty("connect.realtime.url").orElse("").get()
        require(realtimeUrl.startsWith("wss://") && realtimeUrl.none { it.isWhitespace() || it == '"' || it == '\\' } && !realtimeUrl.contains("staging", ignoreCase = true)) {
            "Connect requires a production WSS endpoint. Set connect.realtime.url in the root gradle.properties."
        }
        buildConfigField("String", "CONNECT_REALTIME_URL", "\"$realtimeUrl\"")
        buildConfigField("boolean", "TV_PAIR_LOCAL_TEST", "false")
        // Require Cloudflare in every normal APK. Library authority still controls each account's cutover.
        fun productionSyncUrl(property: String): String {
            val url = providers.gradleProperty(property).orElse("").get().trim()
            val uri = runCatching { URI(url) }.getOrNull()
            require(uri?.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
                uri.rawQuery == null && uri.rawFragment == null && uri.path in listOf("", "/") &&
                !uri.host.contains("staging", ignoreCase = true)) {
                "$property must point to the production HTTPS Worker origin in root gradle.properties."
            }
            return url
        }
        buildConfigField("String", "LIBRARY_SYNC_URL", "\"${productionSyncUrl("library.sync.url")}\"")
        buildConfigField("String", "ACCOUNT_SYNC_URL", "\"${productionSyncUrl("account.sync.url")}\"")
        buildConfigField("String", "TOGETHER_URL", "\"${productionSyncUrl("together.sync.url")}\"")
        buildConfigField("boolean", "SYNC_PILOT", "false")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    signingConfigs {
        getByName("debug") {
            // Keep this checkout's owner key local, without changing other projects' debug key.
            val localDebugKey = file("${System.getProperty("user.home")}/.android/auralis/debug.keystore")
            if (localDebugKey.isFile) {
                storeFile = localDebugKey
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isDebuggable = true
            buildConfigField("boolean", "TV_PAIR_LOCAL_TEST",
                (providers.gradleProperty("tv.pair.localTest").orNull == "true").toString())
        }
        create("syncPilot") {
            initWith(getByName("debug"))
            buildConfigField("boolean", "TV_PAIR_LOCAL_TEST", "false")
            applicationIdSuffix = ".syncpilot"
            versionNameSuffix = "-sync-pilot"
            matchingFallbacks += listOf("debug")
            // An explicit, isolated internal variant; public URL validation remains unchanged.
            buildConfigField("boolean", "SYNC_PILOT", "true")
            val pilotLibraryUrl = if (providers.gradleProperty("sync.pilot.library").orNull == "true")
                "https://auralis-connect-staging.auralis018.workers.dev" else ""
            buildConfigField("String", "LIBRARY_SYNC_URL", "\"$pilotLibraryUrl\"")
            buildConfigField("String", "ACCOUNT_SYNC_URL", "\"https://auralis-connect-staging.auralis018.workers.dev\"")
            buildConfigField("String", "TOGETHER_URL", "\"https://auralis-connect-staging.auralis018.workers.dev\"")
            buildConfigField("String", "CONNECT_REALTIME_URL", "\"wss://auralis-connect-staging.auralis018.workers.dev/v1/connect\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor calls Java APIs that Android only has from API 33 (URLDecoder with a
        // Charset, and others). Without this, extraction throws NoSuchMethodError below Android 13.
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs = freeCompilerArgs + listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi"
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE-notice.md"
            // Both Kuromoji modules include this file; retain their contributor notices.
            merges += "META-INF/CONTRIBUTORS.md"
        }
        // Compress native libraries in the APK (Android unpacks them at install). The Discord Social
        // SDK is ~33 MB across the four ABIs and was stored uncompressed, making the APK ~45 MB;
        // compressed it's ~25 MB. Costs a slightly slower install and ~9 MB more once installed.
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    // AndroidX Core & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.core.splashscreen)

    // Jetpack Compose
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.graphics.shapes)
    implementation("sh.calvin.reorderable:reorderable:2.4.3")

    // AndroidX Media3 & ExoPlayer
    implementation(libs.androidx.media3.exoplayer)
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.transformer)
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.browser:browser:1.8.0")

    // Discord's official Android Social SDK. Its Prefab package supplies the native
    // rich-presence client used by DiscordSocialClient.
    implementation(files("libs/discord_partner_sdk.jar", "libs/libwebrtc.jar"))

    // Room Database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore Preferences
    implementation(libs.androidx.datastore.preferences)

    // Networking & Async
    implementation(libs.okhttp)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Coil & Palette
    implementation(libs.coil.compose)
    implementation(libs.androidx.palette.ktx)

    // Firebase (Auth, Firestore, Realtime DB, Cloud Messaging)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.database)
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.id)

    // Background WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Unit Testing
    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.room.testing)
    testImplementation("org.json:json:20240303")

    // Mozilla Rhino JavaScript engine for high-speed cipher evaluation
    implementation("org.mozilla:rhino:1.7.15")

    // Pinyin for Settings → Content → Romanize lyrics (Chinese lines); ~150 KB, no dictionary files.
    implementation("com.github.promeg:tinypinyin:2.0.3")

    // NewPipeExtractor for native YouTube stream extraction and cipher deobfuscation
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5") {
        exclude(group = "com.google.protobuf")
    }

    // YouTube signature/n deciphering and PO tokens for signed-in (age-restricted) downloads.
    // Vendored module, see zemer-cipher/NOTICE.md. It logs through Timber.
    implementation(project(":shared"))
    implementation(project(":zemer-cipher"))
    implementation("com.jakewharton.timber:timber:5.0.1")

    // High-performance live backdrop blur (Frosted Glass like Photo 2)
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    implementation("dev.chrisbanes.haze:haze-materials:1.3.1")

    // Material 3 Dynamic Color Theming (Google Monet / Material Color Utilities)
    implementation("com.materialkolor:material-kolor:2.0.2")

    // Android Instrumented Testing
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

// Retain release mappings for crash reports without accumulating versioned APK copies.
val desktopDir = file("${System.getProperty("user.home")}/Desktop")
val exportReleaseMapping = tasks.register<Copy>("exportReleaseMapping") {
    val version = android.defaultConfig.versionName
    onlyIf { desktopDir.isDirectory }
    from(layout.buildDirectory.file("outputs/mapping/release/mapping.txt")) {
        rename { "Auralis-$version-mapping.txt" }
    }
    into(desktopDir.resolve("Auralis Release"))
}
tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(exportReleaseMapping)
}

// Publish the canonical pair only after both builds succeed. Extra feature/pilot APKs must be
// reconciled before manual cleanup, rather than automatically deleting potentially unique fixes.
tasks.register("assembleApkPair") {
    group = "build"
    description = "Build release and debug APKs and refresh the two workspace deliverables."
    dependsOn("assembleRelease", "assembleDebug")
    doLast {
        val releaseApk = layout.buildDirectory.file("outputs/apk/release/app-release.apk").get().asFile
        val debugApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        check(releaseApk.isFile && debugApk.isFile) { "Both APKs must exist before publishing the pair." }
        project.copy {
            from(releaseApk) { rename { "Auralis-Release.apk" } }
            from(debugApk) { rename { "Auralis-Debug.apk" } }
            into(rootProject.projectDir)
        }
    }
}

val servicesJson = file("google-services.json")
if (servicesJson.exists() && servicesJson.length() > 0) {
    apply(plugin = "com.google.gms.google-services")
    // The internal clone uses the existing project's Firebase options for email/password only.
    // Its Android sandbox and Firebase session are separate; no Firebase project/app is created.
    afterEvaluate {
        tasks.named<com.google.gms.googleservices.GoogleServicesTask>("processSyncPilotGoogleServices") {
            applicationId.set("com.auralis.music")
        }
    }
}

val verifyReleaseFirebaseConfiguration by tasks.registering {
    doLast {
        check(servicesJson.isFile && servicesJson.length() > 0) {
            "Release APK requires android/app/google-services.json from the Auralis Firebase project. " +
                "Restore this local configuration before building a release; account sign-in and sync require it."
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(verifyReleaseFirebaseConfiguration)
}
