# Auralis Windows — Performance Investigation & Cold-Start Stutter Analysis

**Branch:** `perf/cold-start-investigation`  
**Baseline commit:** `bed047ae` (`chore(perf): snapshot pre-investigation desktop baseline`, matching the 17:10 installed desktop tree on `main` `d5c4219e`)

---

## 1. Environment & Hardware Baseline

### Development / Measurement Host
- **OS:** Windows 11 Build 26100 (`win32`, 64-bit)
- **CPU:** 13th Gen Intel Core i7-13650HX (20 logical processors)
- **RAM:** 24 GB
- **Primary Display:** `1920x1080` @ `144.00 Hz` (`DwmGetCompositionTimingInfo` `qpcRefreshPeriod = 69443 / 10,000,000 s`), Windows scaling 100% (`96 DPI`, `contentScale = 1.0f`)
- **GPUs detected:**
  - `NVIDIA GeForce RTX 4060 Laptop GPU` (Active, Driver `32.0.16.1771`)
  - `Intel(R) UHD Graphics` (`Status = Unknown` at OS level; check adapter availability during GPU experiment)
- **JVM / Framework:** Temurin JDK `21.0.12.1`, Kotlin `2.1.10`, Compose Multiplatform `1.7.3`, Skiko `0.8.25` (default backend: `DIRECT3D`), libVLC (`vlcj 4.8.3`).
- **Low-end compatibility requirement:** The i7-13650HX + RTX 4060 host is strictly a measurement machine; all architectural fixes must target older Core i3/i5 + integrated graphics (Intel UHD / AMD Radeon) + 4–8 GB RAM at stable 60 FPS from the very first cold interaction.

### Installed App Runtime Inspection (Pre-Investigation Process `PID 30932`, `jpackage 1.0.4`)
Observed before modifying any code:
- `auralis-cds-mxrhixcm.jsa` (96 MB AppCDS archive) IS mapped in `Auralis.cfg`.
- JVM options in `Auralis.cfg`: `-XX:InitialHeapSize=64m -Xmx2g -XX:MaxNewSize=96m -XX:G1PeriodicGCInterval=60000 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -Dskiko.renderApi=DIRECT3D -Dsun.java2d.d3d=false`.
- `trace-frames` was already enabled in `%APPDATA%\Auralis\auralis.log`, showing:
  - Cold startup first window frames had `C774 L431 D66`, `C501 D6`, and `G276` (276 ms gap on uncloak).
  - Window covered/idle logging showed **836–4073 frames/30s (`focused=false`)** while `Window covered: auras paused` was logged.
  - `jcmd 30932 Thread.print` after ~970s uptime showed cumulative CPU time of **294.6s + 368.3s = 662.9s** across Skiko's `pool-4-thread-1` / `pool-4-thread-2` (`Direct3DRedrawer` threads) vs `59.6s` on `AWT-EventQueue-0` and `33.8s` on `C2 CompilerThread0`.

---

## 2. Why Previous Timing Logs Missed Part of the Pipeline

Bytecode inspection of Skiko `0.8.25` (`SkiaLayer`, `AWTRedrawer`, `Direct3DRedrawer`, `Direct3DContextHandler`, `ContextHandler`, `FrameDispatcher`) confirmed how rendering executes on Windows:
1. `AWT-EventQueue-0` (EDT) runs Compose measurement/layout/draw via `SkikoRenderDelegate.onRender`, which **only records a Skia `Picture`** (`edtRecordMs`).
2. `Direct3DRedrawer` dispatches `drawAndSwap` asynchronously onto a Skiko worker pool (`pool-4-thread-*` / `DispatcherToBlockOn`), where `Direct3DContextHandler.draw()` replays the `Picture` onto D3D12 (`gpuPlayMs`), followed by `DirectContext.flush()` + `IDXGISwapChain::Present` (`gpuFlushSwapMs`), wrapped between `DeviceAnalytics.beforeFrameRender()` and `afterFrameRender()`.
3. Previous `FrameLog` only timed step 1 (`onRender` on EDT) and lumped worker replay + D3D flush + swap + idle gaps into an ambiguous `G` number.

---

## 3. Phase 1 Instrumentation Architecture (Opt-in Only)

Added opt-in debug instrumentation with zero activity (volatile null/false check only) in normal production runs unless activated via `--trace-perf`, `--perf-probe=...`, `-Dauralis.perfTrace=true`, or `trace-perf` file:
- `windows/core/src/commonMain/kotlin/com/auralis/music/util/PerfTraceHooks.kt`: lightweight volatile sink/flag bridge for `:windows-core`.
- `windows/src/main/kotlin/com/auralis/music/windows/dev/PerformanceProfiler.kt`:
  - True per-frame pipeline breakdown: `edtMs`, `edtAllocBytes`, `gpuPlayMs`, `gpuFlushSwapMs`, `gpuTotalMs`, `presentIntervalMs` (`afterFrameRender` delta — actual presented frame interval), `dropped` vs DWM `1000 / refreshHz` deadline.
  - Windows OS integration: `DwmGetCompositionTimingInfo` (real `cRefresh`, `cFramesDropped`, `cFramesLate`, `cFramesDisplayed`), `GetProcessMemoryInfo` (`WorkingSetSize`, `PagefileUsage`), `host` `typeperf` GPU Engine 3D% & GPU Dedicated VRAM MB per PID.
  - Skia telemetry: active `renderApi`, D3D/GPU adapter name & VRAM, `Graphics.resourceCacheTotalUsed` / limit, `fontCacheUsed`, SkSL `RuntimeEffect` compilation & `makeShader()` counts, offscreen layer record counts.
  - JVM telemetry: `GarbageCollectorMXBean` pause events/durations/heap before-after, `CompilationMXBean` JIT time delta, `ClassLoadingMXBean` loaded class delta, `ThreadMXBean` per-thread allocation bytes (`EDT`, `SkikoWorker`, `Coroutines`, `Other`), `Snapshot.registerApplyObserver` state commit counts, 4 ms polling stack sampler for EDT & Skiko GPU threads during active transition spans.
- `windows/src/main/kotlin/com/auralis/music/windows/dev/PerfProbe.kt`: reproducible fresh-process driver running `player-first` and `sidebar-first` cold sequences without user timing bias.
- Feature isolation toggles via `PerfFlags` (`--perf-off=...` / `-Dauralis.perfOff=...`): `liquidglass`, `dockglass`, `blur`, `snow`, `staticbg`, `aura`, `lyrics`, `deferstartup`.

### External Profiler Commands (Windows Host)
For external kernel ETW verification (requires an elevated / Administrator terminal because standard shell runs at Medium Integrity and returns `0x80070005` on ETW kernel tracing):
```powershell
# PresentMon (installed at winget Intel.PresentMon.Console 2.6.1.0):
PresentMon.exe --process_name Auralis.exe --output_file presentmon.csv --timed 45
# Windows Performance Recorder (Desktop Composition + CPU + GPU):
wpr -start GeneralProfile -start DesktopComposition -filemode
# ... reproduce launch + player + sidebar animations ...
wpr -stop auralis_cold.etl
```
For dev-JDK JFR recording (because the `jpackage` minimal JRE does not bundle `jdk.jfr`):
```powershell
./gradlew :windows:run -DmainJvmArgs="-XX:StartFlightRecording=filename=cold.jfr,settings=profile"
```

---

## 4. Unverified Hypotheses (To Test in Phase 2/3)

1. **Deferred first-draw GPU/SkSL warmup in fullscreen player:** `preparedFirstPlayer` (`AuralisDesktopApp.kt`) composes an offscreen `PlayerScreen` before placement, but `!drawPlayer` skips `place(0, 0)`, so D3D12 shader compilation, SkSL `RuntimeEffect`, `BlurEffect`, glyph blooms, and `layer.record` captures may execute for the first time during the opening `player_open` animation.
2. **Popup/TitleBar backdrop over-recording:** `WindowTitleBar` attaches 5 `liquidPopupGlass` pills to `LocalPopupGlassSource` (`ArtworkAppBackground`), causing full-window `layer.record` copies whenever background/aura redraws.
3. **Skia GPU resource cache cap (16 MiB):** `DesktopCaches.kt` clamps `Graphics.resourceCacheTotalLimit` to `16 MiB`, which may cause glyph/texture/surface eviction and recreation during 1080p transitions and scaled animations.
4. **Dynamic layout mount during left sidebar transition:** `SidebarCollapseContent` mounts the second layout (`compact != collapsed`) mid-transition while resizing clips/re-measures adjacent panels (`PageHost`, `NowPlayingSidebar`, `UpNextPeek`, `SidebarShortcuts` `ArtworkAura` instances).
5. **Continuous idle rendering while occluded / lyrics active:** `LyricsClock`, `SpicyLyricsLine`, and `AnimatedCover` do not check `WindowOcclusion.covered`, driving continuous Skiko D3D redraws even when hidden behind fullscreen windows.
6. **Young-gen GC / JIT / Startup background contention:** `MaxNewSize=96m`, initial TieredCompilation JIT, and concurrent `PlaylistSync`/`AccountSync`/`TasteReleases`/`FamiliarArtistLookup` tasks at startup may contend during the first second of interaction.

---

## 5. Experiments Log

*Pending Phase 1 build verification and Phase 2 isolated single-variable runs.*

---

## 6. Confirmed Findings & Root Causes

*Pending runtime evidence.*

---

## 7. Previous Attempted Fixes & Why They Were Insufficient

*Pending root cause analysis.*
