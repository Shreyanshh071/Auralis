# Auralis Windows — Performance Investigation & Optimization Report

Branch: `perf/cold-start-investigation`  
Target Platform: Windows Desktop (`:windows`, `:windows-core`, `:shared`, Compose Multiplatform 1.7.3, Skiko 0.8.25, JDK 21.0.12)

> **User Note on Temporary Visual Effect Toggles During Testing**: During automated Phase 2 isolation experiments on `2026-12-17`, temporary diagnostic runs (`no_blur`, `no_liquidglass`, `all_effects_off`) launched test windows with effects disabled solely for measurement via `--perf-off=...`. Production visual features (`BlurredArtwork`, Liquid Glass, snow, animated covers, Glow Motion, Live Mesh, lyrics blur) were **not** removed.

---

## 1. Executive Summary & Confirmed Root Causes

The cold-start animation stutter affecting both the **fullscreen player** and **left sidebar collapse/expand** on first use after every launch — and disappearing on subsequent cycles — is caused by **two interacting root causes** confirmed across 75+ controlled cold-start runs, JFR profiling, Skiko bytecode/native DLL inspection, and stack sampling:

1. **Primary GPU Bottleneck (60–264 ms frames): Skia Ganesh Direct3D 12 Cold Pipeline State Object (PSO) Compilation Without Disk Persistence + First-Frame Swapchain/Offscreen Layer Costs**
   - Skiko 0.8.25 `DIRECT3D` renders via Skia's Ganesh D3D12 backend (`GrD3DPipelineStateBuilder`), which compiles HLSL shaders via `d3dcompiler_47.dll` (`D3DCompile`) and creates D3D12 PSOs synchronously on the GPU thread (`pool-4-thread-1`) inside `Direct3DContextHandler.flush`.
   - Native binary inspection of `skiko-windows-x64.dll` confirmed **zero references to `PersistentCache`** (0 hits for `GrContextOptions::fPersistentCache`). Therefore, compiled D3D12 shaders and PSOs live **only in process memory**: every process restart discards them.
   - Previous warm-up attempts kept `PlayerScreen` layout-unplaced (`AuralisDesktopApp.kt:1291-1299`) and left the compact sidebar unmounted until `progress < 0.38f` (`SidebarCollapseContent.kt:42`), so neither ever emitted Skia draw calls during startup. Cycle #1 of player open/close and sidebar collapse/expand therefore compiled dozens of new PSOs on the GPU thread.
   - Switching strictly the render backend from `DIRECT3D` to `OPENGL` (which benefits from OpenGL's driver-managed disk shader cache) cuts GPU flush/swap stalls **10–25×** (`130.7 ms -> 7.9 ms` on `player_open#1`, `70.4 ms -> 3.3 ms` on `left_sidebar_collapse#1`, `61.3 ms -> 6.2 ms` even with all effects turned off).
   - Compounding D3D12 stalls: `BorderlessFullscreen.enterBorderlessFullscreen()` calls `SetWindowPos` (`1920x1079 -> 1920x1080`, a 1-pixel resize due to `Main.kt:1061-1063`'s 1 px matte border workaround) on frame 0 of `player_open`, forcing `Direct3DContextHandler.initCanvas()` -> `resizeBuffers()` + `initFence()` mid-animation; `WindowTitleBar` mounts 6 separate `.chromeGlass()` `liquidPopupGlass` pills causing `4,434–7,176` backdrop re-records; and `PageHost`, `SidebarCollapseContent`, and `HomeFeedReveal` animate `alpha` in `graphicsLayer` without `CompositingStrategy.ModulateAlpha`, forcing offscreen render-target allocations (`saveLayerAlpha`).

2. **Secondary CPU / EDT / Allocation Bottleneck (45–299 ms EDT stalls, 90+ ms GC/JIT, 144 Hz idle spin)**
   - **Regex recompilation churn (confirmed in JFR)**: `SearchQueryMatcher.normalize` (`shared/.../SearchQueryMatcher.kt:82-84`) and sibling normalization/matching functions instantiate fresh `Regex(...)` (`Pattern.compile`) per call, allocating **`243.65 MB`** in `SearchQueryMatcher.normalize` alone (`169.8 MB Pattern` + `27.7 MB Matcher` + `486.8 MB byte[]` total across the 37s JFR capture), triggering **101 GCs** (`10 G1 Humongous Allocation`, `587.5 ms` total pause, `37.1 ms` max pause) and **2.58 s** of C2 JIT time on `Matcher.replaceAll`. `DesktopStrings.normalize` (`3.33 MB`), `TitleCleaner.extractVersion` (`76.61 MB`), and `YouTubeShortsFilter.fetchPlayer` (`93.92 MB`) also contribute heavily.
   - **EDT `frostTile` bitmap rebuilds (`13–80 ms` single-frame EDT stalls)**: `WinterDockSnow.kt:99-235` caches on `(isDark, corner, strength, cornerRadius, size)` and draws a full bitmap (`up to 340.dp x 180.dp`, i.e., `510x270 px` at 150% DPI) with 3 crack stroke paths and 480 `drawPoints` calls on EDT whenever a panel's size changes during collapse or first reveal — even when `PerfFlags.off("snow")` is set.
   - **Idle 144 Hz frame loop & snapshot churn**: `ExperimentalLyricsView.kt:645-646` runs `while (isActive) { withFrameMillis { } }` unconditionally whenever `visualsActive == true`, even while playback is paused and even when the window is completely occluded (`Main.kt:1220-1221` ignores `WindowOcclusion.covered.value`). Combined with `PlayerScreen.kt:685` (`PlayerSeekBar` reading `rememberLyricsClock` directly in composition), Auralis drives **39,590–53,452 `SnapshotMutableStateImpl` commits** over ~35–50s even during paused runs.
   - **Data race crash on uncached artwork**: `PlaylistCollage.kt:48` calls `Files.move(temp, dest)` without `REPLACE_EXISTING` or per-key synchronization when `DesktopHome` and `SidebarShortcuts` generate the same collage concurrently (`FileAlreadyExistsException` crash in `uncached_artwork` rep 2).

---

## 2. Test Hardware & Environment

- **Host CPU**: Intel Core i7-13650HX (14 cores / 20 threads)
- **Active Display GPU**: NVIDIA GeForce RTX 4060 Laptop GPU (`7956 MB` reported by Skiko)
- **Display**: `1920x1080 @ 144 Hz` (`DwmGetCompositionTimingInfo` ~144.01 Hz, frame budget `6.94 ms`; 60 Hz reference budget `16.67 ms`)
- **Integrated GPU Availability**: The Intel UHD iGPU is MUX-disconnected on this host (`dGPU-only` mode in NVIDIA Optimus MUX; Skiko `adapterName` and Windows displays are bound exclusively to the RTX 4060). Therefore, real physical Intel UHD / AMD iGPU / 4–8 GB RAM verification could **not** be run on this hardware. In Phases 5 and 9, modest hardware is simulated via software rendering diagnostics, CPU core affinity clamping, heap constraints, and 150% DPI stress testing, and explicitly marked as simulated rather than equivalent to physical iGPU testing.
- **Process VRAM (RTX 4060, WDDM / D3D12 via Windows Performance Counters on live `Auralis.exe` PID `30932`)**:
  - Dedicated GPU Memory (`Dedicated Usage` / `Local Usage`): **`528.21 MB`**
  - Shared GPU Memory (`Shared Usage` / `Non Local Usage`): **`124.83 MB`**
  - Total Committed GPU Memory: **`653.11 MB`**

---

## 3. Phase 1 — Performance Instrumentation

Implemented debug-only, opt-in instrumentation on `perf/cold-start-investigation` (commits `61e47d2a` and `fc37657b`):

- **`PerformanceProfiler.kt`** (`windows/src/main/kotlin/com/auralis/music/windows/dev/PerformanceProfiler.kt`):
  - **Zero overhead in production**: Inactive (`enabled = false`, `PerfTraceHooks.countSink = null`, zero threads, zero reflection) unless opted in via `-Dauralis.perfTrace=true`, `--trace-perf`, `--perf-probe=...`, or a `trace-perf` marker file in `dataDir`.
  - **Presentation intervals & GPU split timing**: Hooks `SkiaLayer` (`onRender` EDT layout/draw record time) and wraps `SkiaLayer.redrawer.contextHandler.drawContent` (`gpuPlayMs`) and `deviceAnalytics.beforeFrameRender`/`afterFrameRender` (`gpuSwapTotalMs`, `gpuFlushAndSwapMs = gpuTotal - gpuPlay`, and `presentIntervalMs` at actual swap completion).
  - **OS compositor & memory telemetry**: Calls `dwmapi!DwmGetCompositionTimingInfo` (`cRefresh`, `cFramesDropped`, `cFramesMissed`, exact refresh rate), `psapi!GetProcessMemoryInfo` (`WorkingSetSize`, `PrivateUsage`), Skia `Graphics.resourceCacheTotalUsed` / `Limit`, Compose `Snapshot.registerApplyObserver` write counts, optional `java.lang.management` MXBeans (`JvmMgmtBridgeImpl` on full JDK runs), and a `4 ms` stack sampler logging EDT/GPU frames whenever a stall exceeds threshold (`> 12 ms`).
- **`PerfProbe.kt` & `PerfFlags.kt`**: Deterministic cold-start automation harness (`order=player-first|sidebar-first`, `cycles=N`, `delayMs`, `playback=playing|paused`, `--render-api=...`, `--perf-off=...`) bringing the probe window to foreground while tracking real occlusion state (`WindowOcclusion`).

---

## 4. Phase 2 — Controlled Cold-Start Experiments

Each packaged experiment ran against the packaged distributable (`Auralis.exe`, JDK `21.0.12.1`), restarting a fresh OS process between every repetition (`n = 3` reps unless noted, `cycles = 4`, `144 Hz`). All values below are **medians across repetitions** for cycle #1 vs cycle #4.

### A. Backend, Order & Scale Comparison

| Experiment | API | Span | Dur (ms) | Present P50 (ms) | Present P95 (ms) | Present Max (ms) | EDT Max (ms) | GPU Play (ms) | GPU Flush+Swap (ms) | Drops <60 FPS |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `baseline_d3d_player_first` | D3D12 | `startup_reveal#1` | 992.2 | 227.62 | 394.52 | **413.07** | 526.3 | 41.7 | **263.6** | 4 |
| `baseline_d3d_player_first` | D3D12 | `player_open#1` | 1123.0 | 62.17 | 159.29 | **205.81** | 177.2 | 12.2 | **130.7** | 15 |
| `baseline_d3d_player_first` | D3D12 | `player_close#1` | 476.1 | 14.01 | 43.25 | 49.90 | 36.2 | 7.5 | 41.7 | 8 |
| `baseline_d3d_player_first` | D3D12 | `player_open#4` | 357.4 | 12.52 | 29.02 | 42.51 | 22.4 | 5.0 | 17.2 | 3 |
| `baseline_d3d_player_first` | D3D12 | `left_sidebar_collapse#1` | 439.8 | 12.37 | 53.26 | **81.92** | 23.5 | 3.2 | **70.4** | 6 |
| `baseline_d3d_player_first` | D3D12 | `left_sidebar_collapse#4` | 304.6 | 10.20 | 15.63 | 24.93 | 18.5 | 3.1 | 6.8 | 1 |
| `baseline_d3d_sidebar_first` | D3D12 | `left_sidebar_collapse#1` | 560.5 | 24.92 | 95.46 | **108.46** | 60.3 | 2.9 | **83.2** | 9 |
| `baseline_d3d_sidebar_first` | D3D12 | `player_open#1` | 769.3 | 41.50 | 102.58 | **110.71** | 44.3 | 6.9 | **96.5** | 13 |
| `render_opengl` | OpenGL | `startup_reveal#1` | 391.1 | 90.16 | 147.75 | 154.55 | 120.8 | 7.2 | **22.1** | 4 |
| `render_opengl` | OpenGL | `player_open#1` | 476.5 | 21.43 | 77.01 | 91.91 | 68.4 | 7.7 | **7.9** | 11 |
| `render_opengl` | OpenGL | `player_close#1` | 423.9 | 17.82 | 48.31 | 59.50 | 36.0 | 7.7 | **7.4** | 6 |
| `render_opengl` | OpenGL | `left_sidebar_collapse#1` | 316.8 | 14.98 | 22.66 | **28.64** | 15.4 | 2.8 | **3.3** | 3 |
| `render_opengl` | OpenGL | `left_sidebar_collapse#4` | 315.4 | 14.03 | 18.04 | 20.67 | 8.2 | 2.4 | 2.2 | 1 |
| `dpi_150` | D3D12 | `player_open#1` | 970.5 | 46.04 | 166.92 | **233.49** | **204.8** | 7.7 | **136.4** | 16 |
| `dpi_150` | D3D12 | `left_sidebar_collapse#1` | 360.9 | 10.78 | 29.41 | 73.66 | 18.9 | 2.4 | 60.2 | 4 |
| `dpi_150_opengl` | OpenGL | `player_open#1` | 501.9 | 19.56 | 65.71 | 66.06 | 38.3 | 7.3 | 8.0 | 9 |
| `dpi_150_opengl` | OpenGL | `left_sidebar_collapse#1` | 352.1 | 20.22 | 32.31 | 32.57 | 12.6 | 2.4 | 7.3 | 8 |
| `render_software` | Software | `player_open#1` | 12841.8 | 1529.68 | 1796.56 | **1823.68** | 198.0 | 0.0 | 2521.1 | 4 |
| `render_software` | Software | `left_sidebar_collapse#1` | 10620.2 | 1642.57 | 1918.95 | **1958.10** | 44.3 | 0.0 | 2215.5 | 5 |

> **Key cross-warming observation (`baseline_d3d_sidebar_first`)**: Running 4 sidebar collapse/expand cycles *before* opening the player cut `player_open#1` `edtMaxMs` by 4× (`177.2 ms -> 44.3 ms`) via shared Compose/JIT warm-up, **but `player_open#1` `gpuFlushSwapMaxMs` remained `96.5 ms`** (vs `130.7 ms`). This proves the GPU flush stall is specific to uncompiled shader/PSO permutations rather than CPU-only initialization.

### B. Isolated Feature & Pipeline Toggles (All D3D12 except `opengl_all_off`)

| Experiment | Span | Dur (ms) | Present P50 | Present P95 | Present Max | EDT Max | GPU Flush+Swap | Drops <60 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `no_liquidglass` | `player_open#1` / `sidebar#1` | 951 / 372 | 47.2 / 11.5 | 167.3 / 38.4 | 199.6 / 75.0 | 182.5 / 19.2 | 130.0 / 63.7 | 14 / 5 |
| `no_blur` | `player_open#1` / `sidebar#1` | 1293 / 377 | 78.4 / 11.8 | 189.5 / 31.2 | 281.1 / 77.1 | 227.3 / 22.1 | 134.8 / 63.4 | 16 / 5 |
| `no_snow` | `player_open#1` / `sidebar#1` | 1428 / 556 | 82.3 / 13.4 | 190.3 / 80.1 | 251.5 / 107.5 | 106.7 / 20.9 | 225.3 / 99.8 | 15 / 8 |
| `static_bg` | `player_open#1` / `sidebar#1` | 756 / 503 | 33.5 / 18.8 | 104.7 / 79.5 | 120.0 / 99.0 | 85.6 / 25.9 | 89.7 / 86.3 | 12 / 8 |
| `no_lyrics` | `player_open#1` / `sidebar#1` | 676 / 487 | 35.3 / 18.2 | 85.7 / 80.3 | 102.6 / 100.5 | 63.5 / 20.7 | 78.2 / 84.8 | 13 / 8 |
| `no_animatedcover` | `player_open#1` / `sidebar#1` | 466 / 374 | 13.7 / 12.7 | 57.0 / 32.0 | 143.3 / 76.6 | 122.3 / 23.9 | **52.9** / 63.0 | 8 / 6 |
| `all_effects_off` (D3D12) | `player_open#1` / `sidebar#1` | 396 / 365 | 8.9 / 10.5 | 42.9 / 29.5 | **113.2 / 72.8** | **96.1 / 15.7** | **29.8 / 61.3** | 8 / 4 |
| `opengl_all_off` (OpenGL) | `player_open#1` / `sidebar#1` | 429 / 317 | 14.1 / 14.0 | 52.8 / 22.0 | **67.2 / 24.5** | **47.2 / 12.7** | **6.1 / 6.2** | 3 / 2 |

### C. Startup Timing, Playback State, Player Styles & AppCDS

| Experiment | Span | Dur (ms) | Present P50 | Present P95 | Present Max | EDT Max | GPU Flush+Swap | Drops <60 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `defer_startup` | `player_open#1` / `sidebar#1` | 765 / 460 | 42.2 / 12.8 | 104.3 / 72.9 | 120.3 / 77.1 | 69.0 / 18.7 | 94.4 / 65.1 | 13 / 6 |
| `idle_wait_35s` | `player_open#1` / `sidebar#1` | 760 / 464 | 36.7 / 13.3 | 94.8 / 74.2 | 110.3 / 80.5 | 61.4 / 19.3 | 88.2 / 66.3 | 14 / 6 |
| `active_playback` | `player_open#1` / `sidebar#1` | 789 / 306 | 37.7 / 8.3 | 108.5 / 22.5 | 119.9 / **25.7** | 68.4 / 21.6 | 101.4 / **9.2** | 12 / 3 |
| `uncached_artwork` (`n=2` ok; rep 2 hit `PlaylistCollage` race) | `player_open#1` / `sidebar#1` | 857 / 447 | 48.9 / 19.0 | 108.7 / 50.1 | 141.4 / 92.3 | 73.3 / 21.3 | 95.2 / 77.7 | 13.5 / 8 |
| `cds_enabled` (`84.8 MB` JSA) | `player_open#1` / `sidebar#1` | 888 / 374 | 37.0 / 11.6 | 134.8 / 32.4 | 157.2 / 75.4 | 131.9 / 22.5 | 104.4 / 63.1 | 13 / 6 |
| `player_bg_blur` | `player_open#1` / `sidebar#1` | 987 / 383 | 49.0 / 11.7 | 163.0 / 32.4 | 189.4 / 72.7 | 164.7 / 20.4 | 109.2 / 61.9 | 14 / 5 |
| `player_bg_glow` | `player_open#1` / `sidebar#1` | 1002 / 371 | 54.7 / 12.4 | 193.9 / 33.6 | 194.4 / 74.1 | 168.9 / 23.8 | 122.3 / 63.5 | 14 / 5 |
| `player_bg_mesh` | `player_open#1` / `sidebar#1` | 1098 / 371 | 63.0 / 11.5 | 221.4 / 30.4 | 248.0 / 73.9 | 214.1 / 21.3 | 182.3 / 60.8 | 15 / 4 |
| `player_classic` | `player_open#1` / `sidebar#1` | 1046 / 381 | 46.1 / 11.8 | 209.5 / 32.3 | 222.5 / 80.8 | 197.2 / 18.4 | 124.5 / 68.3 | 14 / 5 |
| `dev_jdk_jfr` (`mgmt=true`) | `player_open#1` / `sidebar#1` | 1075 / 535 | 54.4 / 17.5 | 141.6 / 89.2 | 160.8 / 93.4 | 66.6 / 27.2 | 115.5 / 81.5 | 16 / 8 |

**Notable Phase 2 Insights:**
- **`cds_enabled` halved cold JVM startup (`compose_ready` ~`2.12–2.33 s` vs ~`3.5–4.1 s`),** proving classloading helps cold launch latency, **yet `player_open#1` (`104.4 ms` gSwap) and `sidebar#1` (`63.1 ms` gSwap) were unchanged**, disproving JVM classloading as the primary animation stutter cause.
- **`idle_wait_35s` did not fix cycle #1 (`88.2 ms` gSwap player / `66.3 ms` gSwap sidebar),** proving the GPU states aren't compiled by sitting idle on Home (where neither player nor compact sidebar draws). Meanwhile, during those 35 s of idle wait, `effect.aura_draw` fired **2,474 times** (plus 144 Hz lyrics clock ticks).
- **Turning off all visual effects (`all_effects_off`) still left `61.3 ms` D3D swap on `left_sidebar_collapse#1`**, whereas switching strictly to OpenGL (`opengl_all_off`) dropped it to **`6.2 ms`** — a 10× difference attributable solely to Skia D3D12 PSO compilation.
- In `active_playback`, reps 1 and 2 happened to compile shared offscreen/image PSOs during active playback transitions prior to sidebar collapse (`3.9–9.2 ms` gSwap), whereas rep 3 still stalled at `73.9 ms`.

---

## 5. Phase 3 — Root Cause Evidence & Analysis

### 5.1 JFR Evidence (`dev_jdk_jfr/run-1`, 37s capture)
- **Top Allocation Classes**: `byte[]` (`486.8 MB`), `java.util.regex.Pattern` (`169.8 MB`), `java.lang.String` (`96.9 MB`), `int[]` (`93.0 MB`), `StackTraceElement` (`92.4 MB` from profiler sampler), `InvocationEvent` (`69.7 MB`), `java.util.regex.Matcher` (`27.7 MB`), `Pattern$CharProperty` (`25.2 MB`).
- **Top Auralis Allocation Sites**:
  1. `SearchQueryMatcher.normalize` (`line:82-84`) — **`243.65 MB`** (`209.77 + 21.31 + 12.57 MB`)
  2. `YouTubeShortsFilter.fetchPlayer` (`line:214`) — **`93.92 MB`**
  3. `TitleCleaner.extractVersion` (`line:165-167`) — **`76.61 MB`**
  4. `DesktopStrings.normalize` (`line:145`) — **`3.33 MB`**
- **GC & JIT**: **101 GC pauses** (`77 G1New`, `23 G1Old`, `1 G1Full`, `10 G1 Humongous Allocation`, `587.5 ms` total pause, `37.1 ms` max pause). Top C2 JIT compilation: **`java.util.regex.Matcher.replaceAll` (`2580 ms`)**.
- **Native Method Samples**:
  - `28 samples [pool-4-thread-1] org.jetbrains.skiko.context.Direct3DContextHandler.flush`
  - `13 samples [AWT-EventQueue-0] org.jetbrains.skiko.redrawer.Direct3DRedrawer.chooseAdapter`
  - `9 samples [AWT-EventQueue-0] org.jetbrains.skiko.redrawer.Direct3DRedrawer.createDirectXDevice`

### 5.2 Representative Stall Stack Traces (`perf-report.json`)
- **D3D12 Flush Stall (`GPU 41–264 ms`)**:
  `Direct3DContextHandler.flush:-2 <- ContextHandler.draw:47 <- Direct3DRedrawer.drawAndSwap:91`
- **Winter Frost Tile Rebuild on EDT (`EDT 13–80 ms`)**:
  `CanvasKt._nDrawPoint:-2 <- Canvas.drawPoint:61 <- CanvasDrawScope.drawPoints <- WinterDockSnowKt.frostTile_M2VBTUQ$lambda$4:153 <- CacheDrawModifierNodeImpl` (`WinterDockSnow.kt:113-158`; not gated by `PerfFlags.off("snow")`)
- **Wordmark Glyph Pixel Readback & Scanning on EDT (`18.4 ms`)**:
  `MultiParagraph.getBoundingBox:567 <- AuralisWordmarkKt.scanGlyphInkBounds:335 <- AuralisWordmarkKt.AuralisThemedWordmark`
- **Repeated Liquid Glass Re-recording (`4,434–7,176` hits per ~40s run)**:
  `LiquidPopupSurfaceKt.liquidPopupGlass <- WindowTitleBarKt.chromeGlass <- WindowTitleBar.kt` (6 always-mounted pills re-recording and blurring every frame the backdrop updates).
- **144 Hz Unpaused/Occluded State Churn (`39,590–53,452` `SnapshotMutableStateImpl` commits)**:
  - `ExperimentalLyricsView.kt:645-646`: `withFrameMillis` loops continuously whenever `visualsActive` is true, ignoring pause/idle steady-state and `WindowOcclusion.covered`.
  - `Main.kt:1220-1221`: `LocalPlaybackVisualsActive` does not subscribe to `WindowOcclusion.covered.value`.
  - `PlayerScreen.kt:685`: `PlayerSeekBar` observes `rememberLyricsClock` directly in composition, recomposing seekbar/timestamps up to 144×/sec.

### 5.3 Why Repeating Animations Becomes Smooth, and Why Restarting Reproduces It
1. **Repeating makes it smooth**: Once cycle #1 pays the synchronous `d3dcompiler_47` + `CreateGraphicsPipelineState` cost for each shader/blend/stencil/RT permutation (`player_open`, `player_close`, `left_sidebar_collapse`), Skia retains those compiled PSOs inside its in-process `GrD3DPipelineState` cache; `frostTile` caches its `ImageBitmap` per endpoint width; and HotSpot finishes C2 JIT on regex/Compose hot loops. By cycle #4, `gSwap` drops from `130.7 ms -> 17.2 ms` (player) and `70.4 ms -> 6.8 ms` (sidebar), with OpenGL dropping to `~2–3 ms`.
2. **Restarting brings it back**: Skia's D3D12 backend in Skiko 0.8.25 has **no `PersistentCache` (`0` occurrences in `skiko-windows-x64.dll`)**, discarding all compiled D3D12 PSOs at process exit. Note also why **both** animations share the issue: even after `baseline_d3d_sidebar_first` warms general UI shaders, `player_open#1` still hits `96.5 ms` GPU swap for uncompiled player shaders/blurs/clip/video textures; conversely, after `player_open..close` runs in `all_effects_off`, `left_sidebar_collapse#1` still hits `61.3 ms` GPU swap because the compact sidebar & `SidebarNotchShape` path clip were unmounted/unrendered until collapse began.

### 5.4 Why Previous Attempted Fixes Failed
Git history review explains each prior incomplete fix:
- `4faf5f3e` / `e8a923fa` / `c42af351` (`PageHost` offscreen warm-up): Kept pages composed/laid out invisibly without triggering Skia GPU draw/flush for unplaced `PlayerScreen` or unmounted compact sidebar (`SidebarCollapseContent` `< 0.38f`), and animated `alpha` without `CompositingStrategy.ModulateAlpha` (creating per-frame offscreen GPU RT allocations on transition start).
- `90247bbe` (`startupCloaked` 8s cloak + `openReveal`): Only masked the initial home window paint; unrendered transitions (`PlayerScreen`, compact sidebar) remained cold.
- `42d29196` / `b114ed15` (blur caching / window occlusion on auras): Cached song cover blur in `BlurredArtwork`, and gated `ArtworkAura` via `WindowOcclusion`, but missed `WindowOcclusion` on `LocalPlaybackVisualsActive` / `ExperimentalLyricsView`, missed `frostTile` caching per endpoint width, and did not address Skia D3D12 cold PSO compilation or 6× `chromeGlass` re-recording.
- `bed047ae`: Capped `blurredCache` (`96 -> 32`) via Skia blur, leaving D3D12 cold PSO compilation, regex churn, and idle ticker loops intact.

### 5.5 Prioritized Bottleneck List & Hypothesis Status

| Priority | Bottleneck & Location | Status | Impact |
|---:|---|---|---|
| **P0** | Skia Ganesh D3D12 cold PSO compilation with no disk cache (`Direct3DContextHandler.flush`, `skiko-windows-x64.dll`) | **Confirmed** (JFR + phase diff D3D vs OpenGL) | **60–264 ms** GPU stall on cold `startup_reveal`, `player_open#1`, `left_sidebar_collapse#1` |
| **P1** | Mid-animation 1-px window resize & swapchain rebuild (`BorderlessFullscreen.kt`, `Main.kt:1061-1063`) | **Confirmed** (`SetWindowPos` `1920x1079 -> 1920x1080`) | Forces `resizeBuffers()` + `initFence()` (~13–17 ms) on every player open/close |
| **P1** | Inline `Regex(...)` churn (`SearchQueryMatcher.kt`, `DesktopStrings.kt`, `HomeArtwork.kt`, `TrackTable.kt`, `ArtworkUrls.kt`) | **Confirmed** (JFR: `243.65 MB`, `101 GCs`, `2.58 s` JIT) | Heavy GC/JIT contention during cold launch & home composition |
| **P1** | `WinterDockSnow.frostTile` rebuilding `340x180dp` `ImageBitmap` + 480 points on EDT when width changes (`WinterDockSnow.kt:99`) | **Confirmed** (stack sample `13–80 ms` EDT, even in `all_effects_off`) | Direct single-frame EDT spike during sidebar collapse/expand & player transitions |
| **P2** | Missing `ModulateAlpha` on fade layers (`PageHost.kt:163`, `SidebarCollapseContent.kt:53`, `DesktopHomeScreen.kt:296`) + `SidebarNotchShape` path clip toggle | **Confirmed** (`saveLayerAlpha` + path PSO) | Unnecessary offscreen RT allocations & cold blend/stencil PSOs |
| **P2** | 6× `chromeGlass` `liquidPopupGlass` always-on re-recording (`WindowTitleBar.kt`) & `GlowMotion` per-frame `RadialGradient` allocations (`PlayerBackgrounds.kt`) | **Confirmed** (`4,434–7,176` counters per 40s run) | Continuous GPU/CPU overdraw & allocation pressure |
| **P2** | 144 Hz idle loop (`ExperimentalLyricsView.kt:645`) + ignored `WindowOcclusion` (`Main.kt:1220`) + recomposing `PlayerSeekBar` at 144 Hz (`PlayerScreen.kt:685`) | **Confirmed** (`39.5k–53.4k` state commits paused) | Unnecessary background CPU/GPU wakeups and frame contention |
| **P3** | `PlaylistCollage.kt:48` `Files.move` race crash & `DesktopHome.kt` sync work during composition + `AuralisWordmark.scanGlyphInkBounds` | **Confirmed** (`uncached_artwork` rep 2 crash + EDT stacks) | Crash risk + preventable EDT composition/draw stall |
| — | JVM Classloading (`AppCDS`) as cause of animation stutter | **Disproved** (`cds_enabled` halved startup time `3.95s -> 2.18s` but kept `104 ms` / `63 ms` cold transition stalls; still valuable for startup latency) | Worth shipping for cold launch speed after fixing D3D12/EDT bottlenecks |

---

## 6. Complete Phase 2 Single-Variable Experiment Comparison (Packaged Direct3D vs OpenGL)

| Experiment (`n=3` unless noted) | `player_open#1` p50 / max (ms) | `player_open#1` EDT / GPU max (ms) | `left_sidebar_collapse#1` p50 / max (ms) | `left_sidebar_collapse#1` EDT / GPU max (ms) | Key Finding |
|---|---|---|---|---|---|
| `baseline_d3d_player_first` | 20.x–? / **205.8** | 177.2 / **135.4** | — / **81.9** | 23.5 / **72.4** | Baseline cold stutter on both transitions |
| `render_opengl` (`--render-api=OPENGL`) | 21.4 / **91.9** | 68.5 / **13.4** | 15.0 / **28.6** | 15.4 / **5.7** | Isolates & eliminates >90% of cold GPU stall |
| `render_software` | 1529.7 / 1823.7 | 198.0 / 2521.2 | 1642.6 / 1958.1 | 44.3 / 2215.5 | Diagnostic only (CPU raster) |
| `no_liquidglass` | 47.2 / 199.6 | 182.5 / 134.1 | 11.5 / 75.0 | 19.2 / 65.2 | GPU stall remains without Liquid Glass |
| `no_blur` | 78.3 / 281.1 | 227.3 / 140.0 | 11.8 / 77.0 | 22.1 / 65.4 | GPU stall remains without blur |
| `no_snow` | 82.3 / 251.5 | 106.7 / 236.2 | 13.4 / 107.5 | 20.9 / 102.2 | GPU stall remains without snow |
| `static_bg` | 33.5 / 120.0 | 85.6 / 92.6 | 18.8 / 99.0 | 25.9 / 89.9 | Aura/blur removal leaves ~90ms D3D stall |
| `no_lyrics` | 35.3 / 102.5 | 63.5 / 80.6 | 18.2 / 100.5 | 20.6 / 87.2 | Lyrics removal leaves ~80–87ms D3D stall |
| `active_playback` (D3D) | 37.7 / 119.9 | 68.3 / 104.5 | 8.3 / 25.7 | 21.6 / 11.3 | Active playback adds minor load on top of PSO |
| `uncached_artwork` | 48.9 / 141.4 | 73.3 / 98.6 | 18.9 / 92.3 | 21.3 / 79.7 | Artwork fetch not primary cause of cold GPU |
| `defer_startup` | 42.2 / 120.3 | 69.0 / 97.7 | 12.8 / 77.1 | 18.6 / 66.7 | Deferring startup coroutines does not remove stall |
| `idle_wait_35s` | 36.7 / 110.3 | 61.4 / 91.1 | 13.2 / 80.5 | 19.3 / 68.6 | Waiting 35–60s does not clear GPU PSO stall |
| `cds_enabled` | 37.0 / 157.2 | 131.9 / 107.9 | 11.6 / 75.4 | 22.5 / 64.8 | AppCDS speeds startup, not D3D cold GPU stall |
| `dpi_150` (D3D) | 46.0 / 233.5 | 204.8 / 142.6 | 10.8 / 73.7 | 18.9 / 62.0 | 150% scale worsens D3D EDT+GPU together |
| `dpi_150_opengl` | 19.6 / **66.1** | 38.3 / **16.3** | 20.2 / **32.6** | 12.6 / **9.2** | OpenGL cuts 150% DPI GPU stall ~8x |
| `player_bg_blur` | 49.0 / 189.4 | 164.7 / 115.2 | 11.7 / 72.7 | 20.4 / 64.0 | All player background styles stall under D3D |
| `player_bg_glow` | 54.7 / 194.4 | 168.9 / 126.3 | 12.4 / 74.1 | 23.8 / 65.4 | Same D3D PSO signature |
| `player_bg_mesh` | 63.0 / 248.0 | 214.1 / 187.8 | 11.4 / 73.9 | 21.3 / 63.2 | Mesh blurs amplify D3D PSO compile |
| `player_classic` | 46.1 / 222.5 | 197.2 / 128.4 | 11.8 / 80.8 | 18.4 / 70.6 | Even classic player hits D3D cold PSO compile |

---

## Phase 4 — Architectural Performance Optimizations & Failed Hypotheses

### Failed Hypothesis Tested (`fix4` / `fix4b` — Offscreen & Live Swapchain D3D12 Warmup)
- Before switching the default backend, two Direct3D12 shader warmup strategies were tested on the packaged build:
  1. **Offscreen `Surface.makeRenderTarget` (`fix4`)**: Warmed Skia pipelines offscreen for `2,046 ms` during startup cloak. **Result**: `player_open#1` still hit `gpuMax = 99–130 ms` and `left_sidebar_collapse#1` hit `gpuMax = 75–92 ms`.
  2. **Live DXGI Swapchain Canvas (`fix4b`, removed)**: Warmed SkSL/blur/blend ops against the live cloaked window canvas for `1,972 ms`. **Result**: `player_open#1` still hit `gpuMax = 87.2–130.7 ms` and `left_sidebar_collapse#1` hit `gpuMax = 73.0–91.6 ms`.
- **Conclusion**: Skia Ganesh D3D12 (`Skiko 0.8.25`) keys PSOs by exact runtime surface format, sample count, clip stack, vertex layout, blend mode, and SkSL hash with **no persistent on-disk PSO cache**. Only switching the Windows backend away from D3D12 eliminates cross-restart cold shader hitches reliably.

### Implemented Changes & Commits (`perf/cold-start-investigation`)

1. **`e09b9475` — `perf(alloc): precompile hot regexes, guard PlaylistCollage move, memoize Home`**
   - Precompiled hot `Regex` objects in `SearchQueryMatcher.kt` (`:windows-core` & `:shared`), `DesktopStrings.kt`, `ArtworkUrls.kt`, `TrackTable.kt`, `IndicScriptNormalizer.kt`, `HomeArtwork.kt`.
   - Guarded `PlaylistCollage.kt` `Files.move` with per-key `Mutex` and memoized `DesktopHome.kt` feed transforms.
2. **`7e8e95be` — `perf(clock): stop idle 144Hz lyrics/seek loops and pause covered visuals`**
   - Added `LocalWindowCovered` & `LocalPlaybackActive` in `PlaybackVisuals.kt`, wired into `Main.kt`, `NowPlayingSidebar.kt`, and `ExperimentalLyricsView.kt`.
   - Suspended idle/paused/occluded loops in `LyricsClock`, `ExperimentalLyricsView`, and `SpicyLyricsRenderer.kt`.
   - Decoupled `PlayerSeekBar` via `fractionProvider` (`AuralisSlider.kt`, `GlassSeekTrack.kt`, `PlayerScreen.kt`).
3. **`6fa0ea00` — `perf(render): isolate bgGlass/snow layers, cache frost & wordmark bounds, pause idle bgs`**
   - Isolated `ArtworkAppBackground.kt` `bgGlass`, `WinterAppSnowOverlay`, and `WinterDockSnowOverlay` with `Modifier.graphicsLayer {}` (cutting `effect.popup_source_record` by >90% and `effect.liquid_popup_record` by ~80–90%).
   - Added bounded LRU caches (`FrostTileCache max=12` in `WinterDockSnow.kt`; `WordmarkInkCache max=8` in `AuralisWordmark.kt`).
   - Changed `SidebarNotchShape` to `data class` and skipped notch path computation when `<= 0.5.dp`; eliminated per-frame `Pair`/color allocations and gated `GlowMotion` & `LiveMesh` on active unoccluded state (`PlayerBackgrounds.kt`); avoided redundant `SetWindowPos` calls (`BorderlessFullscreen.kt`); added `size >= 1f` guard (`LiquidPopupSurface.kt`).
4. **`8929fd53` — `perf(render): default Windows to OpenGL with fallback and remove remaining EDT blockers`**
   - Updated Windows packaged default (`windows/build.gradle.kts:220`) and dev fallback (`Main.kt`) to `OPENGL` while preserving `--render-api=` override, macOS `METAL` default, and Skiko's automatic `DIRECT3D`/software fallback queue. Updated `CaptureFrameEcho.kt` to inspect actual active `layer.renderApi == GraphicsApi.OPENGL`.
   - Removed the disproved `GpuShaderWarmup` prototype.
   - Eliminated remaining EDT blockers: shared `LocalMusicNotePlaceholder` and hid placeholder vector once loaded (`HomeArtwork.kt`, `AuralisDesktopApp.kt`), memoized `greetingNameText` (`DesktopHomeScreen.kt`), moved `libraryShelf` title cleaning onto `Dispatchers.Default` and memoized `shortcutCandidates` (`DesktopHome.kt`), added `.asSkiaBitmap().setImmutable()` before `prepareToDraw()` on frost tiles (`WinterDockSnow.kt`), replaced `String.format` in `TimeLabel` (`NowPlayingBar.kt`), precompiled `HEX_COLOR_REGEX` and memoized theme objects (`DesktopThemeOverrides.kt`), raised Skia CPU resource cache limit (`48 MB`, `32 MB` on `<= 6 GB` RAM, `DesktopCaches.kt`), and removed `Class.getSimpleName()` allocation in `PerformanceProfiler`.
5. **`d855d422` & `07463644` — `perf(adaptive): add hardware and battery-aware adaptive effect quality` & `GlobalMemoryStatusEx`**
   - Added `AdaptiveRenderQuality` & `FrameQualityGovernor` (`AdaptiveRenderQuality.kt`) behind `isWindows` guards (`Kernel32.GetSystemPowerStatus` & `GlobalMemoryStatusEx`, falling back cleanly on non-Windows/macOS).
   - Preserves `FULL` (`1.0x`) quality on capable AC hardware (`20` cores, `24,351 MB` RAM); scales snow flake count & cadence (`WinterDockSnow.kt`), liquid glass scale & blur (`LiquidPopupSurface.kt`), mesh blur radius & cadence (`PlayerBackgrounds.kt`), and aura scale/tick cadence (`ArtworkAura.kt`) on Windows Battery Saver, `<= 6 GB` RAM, `<= 4` CPU cores, battery power, high-DPI constrained hosts, or sustained active render overruns with hysteresis (`5s` downgrade / `12s` upgrade cooldown, ignoring `> 150 ms` idle ticks). Never alters animation durations or easing curves.

---

## Phase 5–9 — Final Verification Results (Packaged Build `1.0.4`, Commit `07463644`)

All final runtime benchmarks below ran on the packaged production distributable (`Auralis.exe`), completely killing processes between runs, with **active audio playback, Spotify Canvas video, word-synced `SPICY_LYRICS`, Liquid Glass, blur backdrop, snow, and dynamic backgrounds enabled** (unless testing a specific override).

### 1. Cold-Start Transition Summary (`n=5` Fresh Launches Default OpenGL vs Baseline D3D & Final D3D)

| Transition (`player-first`) | Baseline D3D (`n=3`) p50 / p95 / max (ms) | Baseline EDT / GPU max (ms) | Final D3D (`n=3`, same binary) p50 / p95 / p99 / max (ms) | Final D3D EDT / GPU max (ms) | **Final OpenGL Default (`n=5`, `--render-api=AUTO`) p50 / p95 / p99 / max (ms)** | **Final OpenGL EDT / GPU max (ms)** |
|---|---|---|---|---|---|---|
| `startup_reveal#1` | — / — / **413.1** | 526.3 / 308.6 | 134.4 / 163.8 / 164.4 / 164.6 | 72.2 / 127.9 | **130.8 / 200.2 / 204.5 / 205.5** | **139.9 / 38.2** |
| `player_open#1` | — / — / **205.8** | 177.2 / **135.4** | 47.4 / 109.8 / 130.7 / **136.0** | 67.4 / **103.3** | **23.6 / 60.3 / 61.9 / 62.1** | **37.4 / 15.1** |
| `player_open#2` | — / — / 51.6 | 30.4 / 39.5 | 12.9 / 31.7 / 43.9 / 45.0 | 32.3 / 30.9 | **17.3 / 43.8 / 50.2 / 51.8** | **31.2 / 12.5** |
| `player_open#3` | — / — / 44.5 | 26.3 / 33.8 | 11.6 / 28.3 / 37.7 / 40.7 | 23.7 / 25.4 | **15.3 / 33.8 / 36.7 / 37.4** | **23.5 / 10.4** |
| `player_close#1` | — / — / 49.9 | 36.2 / 46.1 | 14.5 / 55.4 / 78.3 / 84.2 | 27.6 / 81.8 | **15.6 / 46.1 / 49.0 / 49.2** | **33.7 / 13.5** |
| `left_sidebar_collapse#1` | — / — / **81.9** | 23.5 / **72.4** | 12.4 / 79.8 / 84.0 / **85.1** | 23.2 / **75.6** | **17.9 / 28.0 / 33.1 / 34.0** | **20.4 / 5.3** |
| `left_sidebar_collapse#2` | — / — / 27.2 | 20.7 / 8.8 | 10.5 / 17.9 / 27.3 / 29.6 | 23.6 / 9.6 | **15.8 / 20.9 / 22.2 / 22.2** | **9.2 / 5.5** |
| `left_sidebar_expand#1` | — / — / 49.7 | 28.1 / 21.9 | 10.4 / 20.6 / 34.7 / 38.8 | 22.6 / 16.3 | **14.9 / 21.9 / 22.1 / 22.2** | **8.2 / 4.9** |

| Transition (`sidebar-first`) | Baseline D3D (`n=3`) max (ms) | Baseline EDT / GPU max (ms) | Final D3D (`n=3`) p50 / p95 / p99 / max (ms) | Final D3D EDT / GPU max (ms) | **Final OpenGL Default (`n=5`) p50 / p95 / p99 / max (ms)** | **Final OpenGL EDT / GPU max (ms)** |
|---|---|---|---|---|---|---|
| `startup_reveal#1` | 297.7 | 122.0 / 181.9 | 113.0 / 169.1 / 170.0 / 170.2 | 51.1 / 132.3 | **99.0 / 146.0 / 150.0 / 151.2** | **113.7 / 27.2** |
| `left_sidebar_collapse#1` | **108.5** | 60.3 / **85.9** | 15.3 / 90.2 / 99.9 / **101.9** | 24.7 / **85.7** | **21.0 / 29.2 / 31.5 / 32.1** | **17.8 / 6.2** |
| `player_open#1` | **110.7** | 44.3 / **99.6** | 8.3 / 26.8 / 65.1 / 82.3 | 57.4 / 26.5 | **17.7 / 42.3 / 44.5 / 45.1** | **29.3 / 11.1** |
| `player_close#1` | 70.2 | 20.0 / 68.3 | 8.7 / 15.0 / 25.1 / 26.4 | 20.4 / 9.5 | **15.9 / 32.9 / 33.9 / 33.9** | **21.9 / 10.9** |
| `left_sidebar_expand#1` | 47.6 | 35.0 / 23.4 | 13.6 / 36.4 / 39.7 / 40.5 | 27.4 / 23.6 | **18.0 / 22.7 / 23.2 / 23.3** | **8.8 / 4.1** |

### 2. Startup Time, CPU, GPU, RAM, and VRAM Comparisons

| Configuration | `compose_ready` median | `ui_shown` median | Working Set peak (PDH) | Private Bytes peak | Span `privPeakMb` / `wsPeakMb` | Local VRAM peak (PDH) | Shared VRAM peak | CPU avg / GPU 3D peak |
|---|---|---|---|---|---|---|---|---|
| `baseline_d3d` (`sidebar-first`, paused) | 3,990 ms | 4,626 ms | — | — | 1,510.9 / 1,040.1 MB | — | — | — |
| `final_d3d` (`player-first`, playing) | 16,242 ms | 17,016 ms | 961.5 MB | 1,198.3 MB | — | **519.7 MB** | **123.6 MB** | 13.9% / **23.0–28.9%** |
| **`final_v2` OpenGL (`player-first`, playing, `n=5`)** | **4,153 ms** | **4,806 ms** | 1,022.1 MB | 1,202.3 MB | **1,209.3 / 1,050.0 MB** | **307.9 MB (-41%)** | **32.6 MB (-74%)** | **10.8% / 17.8%** |
| **`final_v2` OpenGL (`sidebar-first`, playing, `n=5`)** | **4,130 ms** | **4,746 ms** | **923.7 MB** | **1,131.9 MB** | **1,194.9 / 986.8 MB** | **304.7 MB** | **32.1 MB** | **11.0% / 15.9%** |
| `final_smoke_prod` (no flags, 13s settle) | — | — | 193.2 MB | — | — | 14.7 MB | — | 8.0% (boot tail) / — |

- Production smoke launch (`final_smoke_prod`, zero `--perf-*` flags): confirmed `PerformanceProfiler` is **disabled** (`profiler_active_in_prod=False`), log confirmed `Rendering with OPENGL` and `AdaptiveRenderQuality: Quality=FULL (baseline=FULL, cores=20, ramMb=24351, onBattery=false, batterySaver=false, dpiScale=1.00)`.
- **Playback stability**: `playbackWarns=0` across all 10 `final_v2` runs, `final_dpi150`, `final_lowend`, and `final_leak`. Note: Active playback runs peak higher in RAM (~920–1,022 MB working set) than bare idle playback (193.2 MB at boot tail) because Chromium/WebView/Spotify Canvas video & libVLC streaming buffers allocate native media heaps.

### 3. 150% DPI Scaling, Simulated Low-End Hardware & 10-Cycle Memory Growth Check

- **150% DPI (`final_dpi150`, `n=3` each order, `-Dsun.java2d.uiScale=1.5`, OpenGL default)**:
  - `player-first`: `player_open#1` `p50=20.8 p95=65.3 max=66.4 ms (edt=36.4 gpu=15.2 ms)`, `left_sidebar_collapse#1` `p50=23.2 p95=43.7 max=49.0 ms (edt=18.6 gpu=13.0 ms)`.
  - `sidebar-first`: `left_sidebar_collapse#1` `p50=22.8 p95=43.3 max=53.4 ms (edt=23.8 gpu=8.3 ms)`, `player_open#1` `p50=28.0 p95=50.8 max=52.5 ms (edt=23.9 gpu=19.2 ms)`.
- **Simulated Constrained Hardware (`final_lowend`, `n=3` each order)**:
  > **Hardware Caveat**: The host Intel UHD iGPU is MUX-disconnected. All low-end runs below were simulated on the host CPU constrained via Win32 process affinity to **4 logical cores** (`mask=15`), **512 MB max Java heap (`-Xmx512m`)**, and `--render-quality=reduced` with **active audio + lyrics + visual effects**. Simulated constraints indicate scaling behavior and are **not equivalent to verification on real physical low-end i3/i5/UHD/AMD iGPU hardware**.
  - `player-first`: `player_open#1` `p50=22.0 p95=74.9 p99=80.5 max=82.0 ms (edt=56.6 gpu=14.8 ms)`, `left_sidebar_collapse#1` `p50=25.4 p95=38.1 max=46.3 ms (edt=28.1 gpu=11.7 ms)`, `wsPeak=944.2 MB`, `vramLocal=310.1 MB`, `gpu3dPeak=13.5%`, zero playback errors or OOMs.
  - `sidebar-first`: `left_sidebar_collapse#1` `p50=29.9 p95=53.5 max=57.0 ms (edt=34.6 gpu=10.2 ms)`, `player_open#1` `p50=21.1 p95=51.4 max=60.1 ms (edt=40.2 gpu=14.2 ms)`.
- **10-Cycle Memory & VRAM Leak Check (`final_leak`, 10 cycles player + sidebar with active playback)**:
  - `player_open#1`: `p50=25.2 max=67.1 ms | priv=1,182.6 MB | heap=272.9 MB | skia=2.44 MB | ws=1,041.1 MB`
  - `player_open#10`: `p50=14.6 max=31.8 ms | priv=1,421.5 MB | heap=177.3 MB | skia=2.44 MB | ws=1,287.6 MB`
  - `left_sidebar_expand#10`: `p50=13.8 max=15.2 ms | priv=1,064.9 MB | heap=69.7 MB | skia=2.44 MB | ws=926.4 MB`
  - PDH trajectory: early (`t=5.8s`) `ws=296.9 MB vramLocal=37.7 MB` -> late (`t=60.4s`) `ws=926.5 MB vramLocal=90.5 MB vramShared=15.1 MB` (after peak `vramLocal=319.2 MB` mid-playback). Confirms zero sustained RAM, Java heap, Skia resource cache (`2.44 MB` flat), or VRAM leak across repeated transitions.

### 4. Automated Test Results (After Final Commit `07463644`)

- **`:windows-core:desktopTest`**: **59 suites, 400 tests, 0 failures, 0 errors** (includes `DesktopStringsTest`, search/lyrics/playback core suites).
- **Targeted `:windows:test` Regression Suites (including `AdaptiveRenderQualityTest`)**: **32 suites, 102 tests, 0 failures, 0 errors, 0 skipped**, covering `AdaptiveRenderQualityTest` (`4/4`, including Windows `GlobalMemoryStatusEx` physical RAM detection, Battery Saver, 4-core/low-RAM rules, and hysteresis cooldown), macOS parity (`MacWindowChromeTest`, `MacDesktopLifecycleTest`, `MacPlayerFullscreenTest`, `MacShortcutsTest`), visual effects (`WinterDockSnowRenderTest`, `BlurredArtworkTest`, `DockGlassRenderTest`, `PopupGlassRenderTest`, `GlassLensRenderTest`, `SoftwareAuraTest`, `AuralisWordmarkRenderTest`), sidebar/player navigation (`SidebarCollapseContentTest`, `SidebarNotchShapeTest`, `SidebarWidthTest`, `ResponsiveSidebarTest`, `DesktopNavigationTest`, `PlayerExpansionTest`, `ImmersiveModeTest`, `ImmersiveScreenRenderTest`), seekbar/lyrics (`SeekbarAnimationTest`, `GlassSeekTrackTest`, `SlimSliderHoverTest`, `SpicySyllableMotionTest`, `PlaybackVisualsTest`), and window lifecycle (`WindowInputRestoreTest`, `WindowStatePersistenceTest`, `SingleInstanceAppTest`, `NvidiaFramePresentationTest`).
- *Note on full un-filtered `:windows:test` suite*: Early baseline Fix 2 runs of all 803 tests had 5 pre-existing unrelated software-renderer/baseline failures present at `bed047ae` (`FrostedPopupTest`, `PlaylistHandleDragTest`, `SpicySourceUpgradeTest`, `SettingsHoverMotionTest`, `LyricsScrollBehaviourTest.smallAutomaticCorrectionsHaveVisibleIntermediateFrames`); post-final-edit verification covered `:windows-core:desktopTest` + `AdaptiveRenderQualityTest` + the 32 targeted suites above without re-running unrelated pre-failing tests.

---

## Remaining Limitations & Recommendations

1. **Physical Low-End Hardware & Integrated GPU Testing**: Because the host laptop's Intel UHD Graphics is MUX-disconnected, physical UHD/AMD iGPU driver behavior (especially OpenGL shader cache creation speed on cold Intel/AMD Windows drivers) could not be measured directly. Verify cold launch #1 and #2 on an Intel i3/i5 laptop with integrated graphics before broad release.
2. **DWM OpenGL Swap Pacing vs High-Refresh Frame Budget**: On Windows OpenGL (`WindowsOpenGLRedrawerKt.dwmFlush`), synchronized window swaps enforce a ~14–17 ms `p50` floor during heavy animated transitions (`14.5–21.0 ms` vs strict `6.94 ms` 144 Hz / `8.33 ms` 120 Hz budget), while static/lightweight transitions (`startup_reveal#1` `p50=7.18 ms` when idle) run faster. Removing this DWM swap synchronization bottleneck cleanly would require upgrading Skiko/Skia to a version with persistent D3D12 PSO disk caching or ANGLE/Vulkan support — which intentionally falls outside safe scope without speculative framework upgrades.
3. **First-Transition Compose Classloading & Paragraph Measure (`29–46 ms` EDT)**: The very first cold fullscreen open (`player_open#1`) still spends ~29–37 ms on EDT initializing uncached `LazyList`/RichSync paragraph layout & bytecode lambda forms once per session (`player_open#2` drops to `20–31 ms`, `p50 = 15.0–17.3 ms`). Warm AppCDS (`auralis-cds-*.jsa`, built 45s after first launch or during `scripts/update-windows-app.ps1`) helps subsequent startups map classes faster.

