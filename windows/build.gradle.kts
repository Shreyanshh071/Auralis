import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties
import java.util.concurrent.TimeUnit

// The Windows app: a Compose Desktop app over its own core (windows/core). The Android app and
// :shared are never changed for Windows.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Windows has its own release sequence. Never derive this from the Android app version.
val windowsVersion = Properties().apply { file("version.properties").inputStream().use(::load) }
    .getProperty("version").also { require(it.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) }

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// The full runtime also supplies GeneratedMessageLite for NewPipe. Keeping both jars loads
// incompatible duplicate well-known types (e.g. Timestamp) when Firestore starts its stream.
configurations.configureEach { exclude(group = "com.google.protobuf", module = "protobuf-javalite") }

// Keep Compose's compile API, but use the matching patched JVM/native renderer at runtime.
// Both artifacts must move together; mixing the DLL with another Skiko JAR is unsafe.
val osName = System.getProperty("os.name").lowercase()
val osArch = System.getProperty("os.arch").lowercase()
val skikoRuntime = when {
    osName.contains("win") -> "org.jetbrains.skiko:skiko-awt-runtime-windows-x64:0.8.25"
    osName.contains("mac") -> if (osArch == "aarch64") "org.jetbrains.skiko:skiko-awt-runtime-macos-arm64:0.8.25" else "org.jetbrains.skiko:skiko-awt-runtime-macos-x64:0.8.25"
    else -> "org.jetbrains.skiko:skiko-awt-runtime-linux-x64:0.8.25"
}
configurations.matching { it.name in setOf("runtimeClasspath", "testRuntimeClasspath") }.configureEach {
    resolutionStrategy.force("org.jetbrains.skiko:skiko-awt:0.8.25", skikoRuntime)
}
dependencies {
    // NewPipe needs protobuf at runtime. The old Firestore transport supplied it transitively.
    implementation("com.google.protobuf:protobuf-java:3.25.8")
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    implementation(project(":windows-core"))
    implementation(libs.okhttp)
    implementation(compose.desktop.currentOs)
    implementation("ca.weblite:webview:1.14.0")
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.swing)
    // Artwork (Coil 3, the multiplatform version of the phone's image loader) and the JSON library
    // that Android has built in.
    implementation(libs.coil3.compose)
    implementation(libs.coil3.network.okhttp)
    implementation(libs.org.json)
    implementation("org.xerial:sqlite-jdbc:3.46.1.0")
    // Windows media overlay through the Windows Runtime (same JNA build VLCJ uses).
    implementation("net.java.dev.jna:jna-jpms:5.14.0")
    implementation("net.java.dev.jna:jna-platform-jpms:5.14.0")
}

// Creates two temporary anonymous participants, checks the room protocol, then removes both.
tasks.register<JavaExec>("probePlaylistSync") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbePlaylistSyncKt")
}
tasks.register<JavaExec>("repairPlaylistSyncAddition") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbePlaylistSyncKt")
    args("--restore-addition", project.findProperty("playlistId")?.toString().orEmpty(),
        project.findProperty("playlistRepairBackup")?.toString().orEmpty())
}

tasks.register<JavaExec>("verifyRoomService") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.together.RoomServiceCheckKt")
}

// libVLC ships inside the installer, so users don't need VLC installed. It is copied at build
// time from a local 64-bit VLC 3 (AURALIS_VLC_DIR, default the standard install folder), keeping
// only what audio playback over HTTPS needs; no VLC binaries live in git. VLC is LGPL/GPL:
// its COPYING.txt and README.txt go with it. No plugins.dat here: VLC's plugin cache stores file
// times, which packaging and installing change. VlcAudioPlayer writes it on the installed copy
// instead (scanning every plugin at each start took 5-20s inside the app).
val vlcSourceDir = providers.environmentVariable("AURALIS_VLC_DIR")
    .orElse(if (osName.contains("win")) "C:/Program Files/VideoLAN/VLC" else "/Applications/VLC.app")
val bundledVlcRoot = layout.buildDirectory.dir("vlc-resources")
val prepareVlc by tasks.registering(Sync::class) {
    val source = file(vlcSourceDir.get())
    from(source) {
        include("libvlc.dll", "libvlccore.dll", "COPYING.txt", "README.txt", "AUTHORS.txt")
        // Audio output, filters, mixing, packetizers and stream filters: all of them.
        include("plugins/audio_output/**", "plugins/audio_filter/**", "plugins/audio_mixer/**")
        include("plugins/packetizer/**", "plugins/stream_filter/**", "plugins/demux/**")
        include("plugins/logger/**", "plugins/keystore/**")
        // HTTPS streams (TLS through GnuTLS) and local files.
        include(
            "plugins/access/libhttp_plugin.dll", "plugins/access/libhttps_plugin.dll",
            "plugins/access/libfilesystem_plugin.dll", "plugins/access/libidummy_plugin.dll",
            "plugins/access/libimem_plugin.dll", "plugins/access/libaccess_concat_plugin.dll",
            "plugins/misc/libgnutls_plugin.dll", "plugins/misc/liblogger_plugin.dll", "plugins/misc/libxml_plugin.dll"
        )
        // Animated covers: decoded video handed to the app as frames (memory output + pixel conversion).
        include("plugins/video_output/libvmem_plugin.dll", "plugins/video_chroma/**")
        // Audio codecs (FFmpeg's avcodec covers AAC; Opus is YouTube's usual format).
        include(
            listOf("avcodec", "opus", "vorbis", "mpg123", "flac", "faad", "araw", "lpcm", "adpcm", "aes3", "g711", "speex")
                .map { "plugins/codec/lib${it}_plugin.dll" }
        )
    }
    into(bundledVlcRoot.map { it.dir("windows-x64/vlc") })
    doFirst {
        if (osName.contains("win") && !File(source, "libvlc.dll").isFile) {
            throw GradleException("64-bit VLC 3 not found at $source. Install VLC or set AURALIS_VLC_DIR to its folder.")
        }
    }
}

// Native Boring Notch music UI, built locally from the pinned GPL sources. No Xcode project,
// package downloads, or separate user installation is needed. This feature targets Apple Silicon.
val nativeNotchResources = layout.buildDirectory.dir("notch-resources")
val prepareMacVlc by tasks.registering(Exec::class) {
    onlyIf { osName.contains("mac") }
    inputs.dir(vlcSourceDir)
    inputs.dir("macos-vlc")
    inputs.file(rootProject.file("scripts/bundle-macos-vlc.py"))
    outputs.dir(nativeNotchResources.map { it.dir("macos-arm64/vlc") })
    commandLine("python3", rootProject.file("scripts/bundle-macos-vlc.py").absolutePath,
        "--source", vlcSourceDir.get(), "--destination", nativeNotchResources.get().dir("macos-arm64/vlc").asFile.absolutePath,
        "--notices", project.file("macos-vlc").absolutePath)
}
val macSignInBrowser = layout.buildDirectory.dir("signin-browser")
val prepareMacSignInBrowser by tasks.registering(Exec::class) {
    onlyIf { osName.contains("mac") }
    inputs.dir("macos-browser")
    inputs.file(rootProject.file("scripts/bundle-macos-browser.py"))
    outputs.dir(macSignInBrowser)
    commandLine("python3", rootProject.file("scripts/bundle-macos-browser.py").absolutePath,
        "--manifest", project.file("macos-browser/chromium.json").absolutePath,
        "--cache", layout.buildDirectory.dir("dependency-cache").get().asFile.absolutePath,
        "--output", macSignInBrowser.get().asFile.absolutePath)
}
val nativeNotchApp = nativeNotchResources.map { it.dir("macos-arm64/auralis-notch/Auralis Notch.app") }
val prepareMacNotch by tasks.registering(Exec::class) {
    onlyIf { osName.contains("mac") }
    inputs.dir("macos-notch")
    inputs.file("icons/auralis.icns")
    outputs.dir(nativeNotchApp)
    commandLine("bash", project.file("macos-notch/build.sh").absolutePath, nativeNotchApp.get().asFile.absolutePath)
    doFirst {
        require(osArch in setOf("aarch64", "arm64")) { "Auralis Notch builds target Apple Silicon Macs." }
    }
}

tasks.withType<Test>().configureEach {
    if (osName.contains("mac")) {
        dependsOn(prepareMacNotch, prepareMacVlc, prepareMacSignInBrowser)
        systemProperty("auralis.notch.helper", nativeNotchApp.get().file("Contents/MacOS/AuralisNotch").asFile.absolutePath)
        systemProperty("auralis.test.vlcDir", nativeNotchResources.get().dir("macos-arm64/vlc").asFile.absolutePath)
    }
}


// One class-data archive per build (see the jvmArgs below).
val cdsArchive = "auralis-cds-${System.currentTimeMillis().toString(36)}.jsa"

fun macBinaryHasExternalDeps(binary: File): Boolean {
    if (!binary.isFile) return false
    val idOut = ProcessBuilder("otool", "-D", binary.absolutePath).start().run {
        val text = inputStream.bufferedReader().readText()
        waitFor()
        text.lines().drop(1).firstOrNull { it.isNotBlank() }?.trim()
    }
    val depsOut = ProcessBuilder("otool", "-L", binary.absolutePath).start().run {
        val text = inputStream.bufferedReader().readText()
        check(waitFor() == 0) { "otool -L failed for ${binary.absolutePath}" }
        text.lines().drop(1)
    }
    return depsOut.withIndex().any { (idx, line) ->
        val dep = line.trim().substringBefore(" (")
        dep.isNotBlank() && !(idx == 0 && dep == idOut) &&
            !dep.startsWith("/System/") && !dep.startsWith("/usr/lib/") && !dep.startsWith("@")
    }
}

fun findStandaloneMacJdk21(): File? {
    val roots = listOf(
        File("/Library/Java/JavaVirtualMachines"),
        File(System.getProperty("user.home"), "Library/Java/JavaVirtualMachines")
    )
    return roots.flatMap { it.listFiles()?.toList().orEmpty() }
        .map { File(it, "Contents/Home") }
        .firstOrNull { home ->
            val release = File(home, "release").takeIf { it.isFile }?.readText().orEmpty()
            val fontmanager = File(home, "lib/libfontmanager.dylib")
            release.contains("JAVA_VERSION=\"21.") && fontmanager.isFile && !macBinaryHasExternalDeps(fontmanager)
        }
}

compose.desktop {
    application {
        mainClass = "com.auralis.music.windows.MainKt"
        // Follow the OS address order on dual-stack networks instead of forcing IPv4 first.
        jvmArgs("-Djava.net.preferIPv6Addresses=system")
        if (osName.contains("mac")) {
            val currentJdk = File(javaHome)
            val fontmanager = File(currentJdk, "lib/libfontmanager.dylib")
            if (fontmanager.isFile && macBinaryHasExternalDeps(fontmanager)) {
                findStandaloneMacJdk21()?.let { javaHome = it.absolutePath }
            }
        }
        if (osName.contains("win")) {
            jvmArgs(
                // Skia draws through its own Direct3D device; Java2D's separate Direct3D pipeline
                // only cost ~0.7s of the first frame (measured with the startup sampler).
                "-Dsun.java2d.d3d=false",
                // Use the native Windows renderer. --render-api still overrides this at startup.
                "-Dskiko.renderApi=DIRECT3D",
                // Heap: the app uses ~100 MB of Java heap (measured 2026-11-27), but with no ceiling the
                // JVM allowed a quarter of the PC's RAM (6 GB on 24 GB) and kept what it grew to. A 2 GB
                // ceiling is still ~20x the need; idle periodic collections and a low free ratio hand
                // unused heap back to Windows instead of keeping it committed.
                // Start smaller on large-memory PCs without raising the minimum heap or reducing headroom.
                "-XX:InitialHeapSize=64m",
                "-Xmx2g",
                // Bound temporary allocation bursts during launch and library refreshes.
                // Long-lived library data can still grow independently of the young generation.
                "-XX:MaxNewSize=96m",
                "-XX:G1PeriodicGCInterval=60000",
                "-XX:MinHeapFreeRatio=10",
                "-XX:MaxHeapFreeRatio=30",
                "-XX:SharedArchiveFile=\$APPDIR/$cdsArchive",
                "-XX:DumpLoadedClassList=\$APPDIR/auralis-classes.lst",
                "-Dauralis.cdsArchive=$cdsArchive"
            )
        } else if (osName.contains("mac")) {
            jvmArgs(
                "-Dapple.awt.enableTemplateImages=true",
                "-Dskiko.renderApi=METAL",
                "-Dio.grpc.netty.shaded.io.netty.handler.ssl.noOpenSsl=true",
                "-Dio.netty.handler.ssl.noOpenSsl=true",
                "-Dio.grpc.netty.shaded.io.netty.transport.noNative=true",
                "-Dio.netty.transport.noNative=true"
            )
        }
        val realtimeUrl = providers.gradleProperty("connect.realtime.url").orElse("").get()
        require(realtimeUrl.startsWith("wss://") && realtimeUrl.none { it.isWhitespace() || it == '"' || it == '\\' } &&
            !realtimeUrl.contains("staging", ignoreCase = true)) {
            "Connect requires a production WSS endpoint. Set connect.realtime.url in the root gradle.properties."
        }
        jvmArgs("-Dauralis.connectRealtimeUrl=$realtimeUrl")
        // Blank while the Cloudflare library rollout is off (docs/library-sync/spec.md, D2): the app
        // then never contacts the library service and keeps syncing the library through Firestore.
        val libraryUrl = providers.gradleProperty("library.sync.url").orElse("").get().trim()
        require(libraryUrl.isEmpty() || (libraryUrl.startsWith("https://") && libraryUrl.none { it.isWhitespace() || it == '"' || it == '\\' } &&
            !libraryUrl.contains("staging", ignoreCase = true))) {
            "library.sync.url must be blank or a production HTTPS endpoint."
        }
        if (libraryUrl.isNotEmpty()) jvmArgs("-Dauralis.librarySyncUrl=$libraryUrl")
        // Account sync for settings (and later listening history): blank keeps them on Firestore.
        val accountSyncUrl = providers.gradleProperty("account.sync.url").orElse("").get().trim()
        require(accountSyncUrl.isEmpty() || (accountSyncUrl.startsWith("https://") && accountSyncUrl.none { it.isWhitespace() || it == '"' || it == '\\' } &&
            !accountSyncUrl.contains("staging", ignoreCase = true))) {
            "account.sync.url must be blank or a production HTTPS endpoint."
        }
        if (accountSyncUrl.isNotEmpty()) jvmArgs("-Dauralis.accountSyncUrl=$accountSyncUrl")
        // Listen Together on the Cloudflare room server: blank keeps every room on Firestore.
        val togetherUrl = providers.gradleProperty("together.sync.url").orElse("").get().trim()
        require(togetherUrl.isEmpty() || (togetherUrl.startsWith("https://") && togetherUrl.none { it.isWhitespace() || it == '"' || it == '\\' } &&
            !togetherUrl.contains("staging", ignoreCase = true))) {
            "together.sync.url must be blank or a production HTTPS endpoint."
        }
        if (togetherUrl.isNotEmpty()) jvmArgs("-Dauralis.togetherSyncUrl=$togetherUrl")
        // Software rendering is exercised by verifySoftwareRendering before enabling it
        // in the installer; GPU rendering remains until that performance check passes.

        // packageReleaseMsi / packageReleaseExe shrink unused library code (see proguard-rules.pro).
        buildTypes.release.proguard {
            // 7.5 reads Java 21 class files; the 7.2 that Compose 1.7 defaults to cannot.
            version.set("7.5.0")
            obfuscate.set(false)
            optimize.set(false)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }

        nativeDistributions {
            if (osName.contains("win")) {
                appResourcesRootDir.set(bundledVlcRoot)
                targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            } else if (osName.contains("mac")) {
                appResourcesRootDir.set(nativeNotchResources)
                targetFormats(TargetFormat.Dmg, TargetFormat.Pkg)
                macOS {
                    bundleID = "com.auralis.music"
                    minimumSystemVersion = "14.0"
                    iconFile.set(project.file("icons/auralis.icns"))
                }
            }
            // From suggestRuntimeModules, plus jdk.crypto.ec (TLS with elliptic-curve ciphers, which
            // jdeps can't see) and java.naming.
            // jdk.httpserver: the local stream relay (LocalStreamRelay).
            modules("java.instrument", "java.net.http", "java.sql", "jdk.dynalink", "jdk.unsupported", "jdk.crypto.ec", "java.naming", "jdk.httpserver", "jdk.localedata")
            packageName = "Auralis"
            // The owner controls version bumps; keep Windows independent of Android's version.
            packageVersion = windowsVersion
            description = "Auralis music player"
            vendor = "Auralis"
            windows {
                menuGroup = "Auralis"
                shortcut = true
                perUserInstall = true
                // Fixed forever: Windows uses it to recognise newer installers as upgrades.
                upgradeUuid = "caf1f182-19ab-4e7d-951d-aeeab415f8ae"
                iconFile.set(project.file("icons/auralis.ico"))
            }
        }
    }
}

// Gradle skips prepareVlc (NO-SOURCE) when its VLC folder doesn't exist, so the check inside it
// never runs and the app image was built without libVLC. Check the result before every app image.
tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
    if (osName.contains("win")) doFirst {
        if (!bundledVlcRoot.get().file("windows-x64/vlc/libvlc.dll").asFile.isFile) {
            throw GradleException("64-bit VLC 3 not found at ${vlcSourceDir.get()}. Install VLC or set AURALIS_VLC_DIR to its folder.")
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    if (osName.contains("win")) dependsOn(prepareVlc)
    if (osName.contains("mac")) {
        dependsOn(prepareMacNotch, prepareMacVlc)
        // Gradle's resource Sync normalizes regular files to 0644 unless told otherwise.
        // A signed Mach-O copied as a resource must remain executable after packaging.
        if (this is AbstractCopyTask) filesMatching("**/Contents/MacOS/AuralisNotch") {
            permissions { unix("rwxr-xr-x") }
        }
    }
}

tasks.matching { it.name == "run" }.configureEach {
    if (osName.contains("mac")) dependsOn(prepareMacNotch, prepareMacVlc, prepareMacSignInBrowser)
}

tasks.matching { it.name == "createDistributable" }.configureEach {
    if (osName.contains("mac")) {
        dependsOn(prepareMacSignInBrowser)
        inputs.dir(macSignInBrowser)
        doLast {
            val app = layout.buildDirectory.dir("compose/binaries/main/app/Auralis.app").get().asFile
            val resources = File(app, "Contents/app/resources")
            // Gradle/jpackage resource copies dereference framework symlinks and strip executables.
            // Copy Chromium as an intact app, then seal the completed outer app again.
            val browserCopy = ProcessBuilder("ditto", macSignInBrowser.get().asFile.absolutePath,
                File(resources, "signin-browser").absolutePath).inheritIO().start()
            check(browserCopy.waitFor() == 0) { "Could not bundle the private sign-in browser." }
            val executable = layout.buildDirectory.file(
                "compose/binaries/main/app/Auralis.app/Contents/app/resources/auralis-notch/Auralis Notch.app/Contents/MacOS/AuralisNotch"
            ).get().asFile
            check(executable.isFile) { "Packaged Auralis Notch is missing." }
            // Compose/jpackage's second resource copy also drops the mode even when Sync preserves
            // it. Repair the completed app image before DMG creation; this does not change signed bytes.
            check(executable.setExecutable(true, false) && executable.canExecute()) { "Could not make packaged Auralis Notch executable." }
            val nativeSmoke = ProcessBuilder(executable.absolutePath, "--self-test").inheritIO().start()
            check(nativeSmoke.waitFor(10, TimeUnit.SECONDS) && nativeSmoke.exitValue() == 0) {
                nativeSmoke.destroyForcibly()
                "Packaged Auralis Notch failed its native smoke test."
            }
            val seal = ProcessBuilder("codesign", "--force", "--sign", "-", "--preserve-metadata=entitlements,requirements,flags,runtime",
                app.absolutePath).inheritIO().start()
            check(seal.waitFor() == 0) { "Could not sign the completed Auralis app." }
            val runtimeSmoke = ProcessBuilder(File(app, "Contents/MacOS/Auralis").absolutePath,
                "--verify-bundled-runtime").inheritIO().start()
            check(runtimeSmoke.waitFor(60, TimeUnit.SECONDS) && runtimeSmoke.exitValue() == 0) {
                runtimeSmoke.destroyForcibly()
                "Packaged audio/browser runtime verification failed."
            }
            val verify = ProcessBuilder("codesign", "--verify", "--deep", "--strict", app.absolutePath).inheritIO().start()
            check(verify.waitFor() == 0) { "The runtime check changed the signed app bundle." }
            val verifyBundleDeps = ProcessBuilder("python3", rootProject.file("scripts/verify-macos-bundle.py").absolutePath,
                "--app", app.absolutePath).inheritIO().start()
            check(verifyBundleDeps.waitFor() == 0) { "Packaged app bundle contains external non-system dependencies." }
        }
    }
}

// The installers keep gaming overlays (NVIDIA, RivaTuner) off Auralis (see scripts/add-msi-overlay-step.ps1).
tasks.matching { it.name == "packageMsi" || it.name == "packageReleaseMsi" }.configureEach {
    if (osName.contains("win")) {
        val script = rootProject.file("scripts/add-msi-overlay-step.ps1")
        doLast {
            outputs.files.asFileTree.matching { include("**/*.msi") }.forEach { msi ->
                val process = ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.path, "-Msi", msi.path)
                    .inheritIO().start()
                check(process.waitFor() == 0) { "Adding the gaming-overlay step to ${msi.name} failed" }
            }
        }
    }
}

// Development check: draws Windows screens to PNGs without a window (see dev/RenderScreens.kt).
// ./gradlew :windows:renderScreens [-Pscreens=profile,settings]
tasks.register<JavaExec>("renderScreens") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.RenderScreensKt")
    val outDir = layout.buildDirectory.dir("screens").get().asFile
    args = listOf(outDir.absolutePath) + (findProperty("screens")?.toString()?.split(",") ?: emptyList())
}

tasks.register<JavaExec>("renderPlayerTabs") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.RenderPlayerTabsKt")
    workingDir(rootProject.projectDir)
}

// Explicit authenticated, read-only account/library check; no browser databases are read.
tasks.register<JavaExec>("verifyYouTubeLibrary") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.VerifyYouTubeLibraryKt")
}

// Owner-provided desktop OAuth and Firebase configuration, outside version control.
val desktopResources = tasks.named<ProcessResources>("processResources") {
    from("local-resources")
    from("version.properties") { rename { "windows-version.properties" } }
    from("icons/auralis.ico") { into("app-icon") }
}

val verifyDesktopFirebaseConfiguration by tasks.registering {
    dependsOn(desktopResources)
    val bundledConfig = desktopResources.map { it.destinationDir.resolve("firebase-desktop.json") }
    inputs.files(bundledConfig)
    doLast {
        val file = bundledConfig.get()
        check(file.isFile) {
            "Desktop packaging requires windows/local-resources/firebase-desktop.json from the Auralis Firebase project."
        }
        val fields = runCatching { groovy.json.JsonSlurper().parse(file) as? Map<*, *> }.getOrNull()
        val projectId = fields?.get("projectId") as? String
        val apiKey = fields?.get("apiKey") as? String
        check(projectId?.matches(Regex("[a-z][a-z0-9-]+")) == true && apiKey?.matches(Regex("AIza[-_A-Za-z0-9]+")) == true) {
            "Desktop Firebase configuration is invalid. Use the production desktop client configuration."
        }
    }
}

tasks.matching {
    it.name in setOf(
        "createDistributable", "createReleaseDistributable",
        "packageMsi", "packageReleaseMsi", "packageExe", "packageReleaseExe",
        "packageDmg", "packageReleaseDmg", "packagePkg", "packageReleasePkg",
    )
}.configureEach { dependsOn(verifyDesktopFirebaseConfiguration) }

tasks.register<JavaExec>("verifyRoomPlayback") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.together.RoomPlaybackCheckKt")
}

// Opens only its own disposable test window; never controls the installed app.
tasks.register<JavaExec>("verifyWindowFrame") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.WindowFrameCheckKt")
}

tasks.register<JavaExec>("checkWindowsRelease") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.CheckWindowsReleaseKt")
}

tasks.register<JavaExec>("verifyPlaybackControls") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.PlaybackControlsCheckKt")
}

tasks.register<JavaExec>("verifySoftwareRendering") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.SoftwareRenderingCheckKt")
    jvmArgs("-Dskiko.renderApi=${findProperty("softwareBackend") ?: "SOFTWARE_FAST"}", "-Dsun.java2d.d3d=false")
    if (findProperty("basicRendererCheck") != null) jvmArgs("-Dauralis.check.basic=true")
    findProperty("rendererPart")?.let { jvmArgs("-Dauralis.check.part=$it") }
}

// Development check: ./gradlew :windows:probeLyrics -Pargs="Title::Artist::durationSec[::videoId]"
tasks.register<JavaExec>("probeLyrics") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeLyricsKt")
    args = (findProperty("args")?.toString() ?: "").split("::")
    findProperty("dataDir")?.let { systemProperty("auralis.probeDataDir", it.toString()) }
}

// Development check: ./gradlew :windows:probeStream -Pargs="videoId"
tasks.register<JavaExec>("probeStream") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeStreamKt")
    args = listOfNotNull(findProperty("args")?.toString())
    findProperty("streamClients")?.let { systemProperty("auralis.streamClients", it.toString()) }
    findProperty("signedIn")?.let { systemProperty("auralis.signedIn", it.toString()) }
}

// Development check: ./gradlew :windows:probeStartup -Pargs="vlcDir::videoId::videoId..." (silent; time to sound)
tasks.register<JavaExec>("probeStartup") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeStartupKt")
    args = listOfNotNull(findProperty("args")?.toString())
    findProperty("relayCachingMs")?.let { systemProperty("auralis.relayCachingMs", it.toString()) }
}

// Development check: ./gradlew :windows:probeFirebaseDown -Pargs="vlcDir::videoId" (silent; real playback with Firestore failing)
tasks.register<JavaExec>("probeFirebaseDown") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeFirebaseDownKt")
    args = listOfNotNull(findProperty("args")?.toString())
}

// Development check: ./gradlew :windows:probeStall -Pargs="vlcDir::videoId" (silent; a stalled stream recovers by itself)
tasks.register<JavaExec>("probeStall") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeStallKt")
    args = listOfNotNull(findProperty("args")?.toString())
}

tasks.register<JavaExec>("probeGuest") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeGuestKt")
}

// Development check: ./gradlew :windows:probeHome (signed-in Home shelves and their covers; read only)
tasks.register<JavaExec>("probeHome") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeHomeKt")
    args = listOfNotNull(findProperty("args")?.toString())
}

tasks.register<JavaExec>("probeAlbum") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeAlbumKt")
    args = listOfNotNull(findProperty("args")?.toString())
}

// Development check: ./gradlew :windows:probeCanvas -Pargs="Title::Artist" (animated covers; no window or sound)
tasks.register<JavaExec>("probeCanvas") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.auralis.music.windows.dev.ProbeCanvasKt")
    args = listOfNotNull(findProperty("args")?.toString())
    findProperty("dataDir")?.let { systemProperty("auralis.dataDir", it.toString()) }
}

// The app builds its class-data archive with java.exe (see the jvmArgs above); jlink strips the
// launcher from the runtime image, so the same JDK's one is put back.
tasks.matching { it.name == "createRuntimeImage" }.configureEach {
    if (osName.contains("mac")) {
        doFirst {
            val jdk = File(compose.desktop.application.javaHome)
            val fontmanager = File(jdk, "lib/libfontmanager.dylib")
            check(!macBinaryHasExternalDeps(fontmanager)) {
                "Refusing to bundle macOS JDK at ${jdk.absolutePath} because libfontmanager.dylib links external libraries " +
                    "(e.g. Homebrew). Install a standalone arm64 JDK 21 (Eclipse Temurin or Microsoft OpenJDK)."
            }
        }
    } else if (osName.contains("win")) {
        doLast {
            val image = layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile
            val jdk = File(compose.desktop.application.javaHome ?: System.getProperty("java.home"))
            fun version(home: File) = File(home, "release").takeIf { it.isFile }?.readLines()
                ?.firstOrNull { it.startsWith("JAVA_VERSION=") }
            check(version(image) != null && version(image) == version(jdk)) {
                "Runtime ${version(image)} and JDK ${version(jdk)} differ; java.exe must match its jvm.dll"
            }
            File(jdk, "bin/java.exe").copyTo(File(image, "bin/java.exe"), overwrite = true)
        }
    }
}
