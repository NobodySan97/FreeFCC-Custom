# Changelog

## 1.6.4 - 2026-12-30

- **Updates Screen Changelog Accuracy & Refresh (`UpdateScreen`):**
  - Displays the release version directly in the changelog header (`Release Notes (v...)`) so it is always clear which release notes are shown.
  - Automatically refreshes the GitHub release check when opening the Updates tab if the cached release version still trails the installed app version.
- **Compiler Warning Cleanup (`ClipboardHelper`, `DroneSerialCard`, `DiagnosticsScreen`, `FccViewModel`):**
  - Replaced deprecated Compose `LocalClipboardManager` calls with a shared `rememberCopyToClipboard()` helper using Compose 1.10's `LocalClipboard` and `ClipEntry`.
  - Added explicit `@OptIn(DelicateCoroutinesApi::class)` on `runOnIO()` where `CoroutineStart.ATOMIC` is intentionally required to guarantee lock cleanup.

## 1.6.3 - 2026-12-30

- **Floating Overlay FCC Status Accuracy (`FloatingButtonService`, `FloatingButtonStatePolicy`):**
  - Observed `FccRuntime.tracker.state` and `freefcc` preferences live so the floating badge no longer shows green (`FCC ⚡`) right after reboot merely because Auto FCC is armed in preferences.
  - Displays amber/orange (`FCC` — `Auto FCC: ARMED`) while waiting for a Home Point trigger or periodic apply, switching to green (`FCC ⚡`) only once FCC write evidence (`lastSuccessfulWriteAtMs != null`) or an `AU` radio readback is recorded in the current session, and reverting to amber when write evidence is cleared or CE mode is restored.
  - Added unit tests in `FloatingButtonStatePolicyTest` covering armed, applied, `AU` readback, standard region, `4G`, and idle states.

## 1.6.2 - 2026-12-30

- **UI Smoothness & Compose Optimizations (`MainActivity`, `AppState`, `PowerGauge`, `StatusBadge`):**
  - Upgraded `androidx.compose:compose-bom` to `2025.12.00` (Compose 1.10 with `RectManager`) to cut semantics and coordinate recomputation overhead during scrolling and tab switches while accessibility services are enabled.
  - Pre-composed all 4 tabs in `HorizontalPager` (`beyondViewportPageCount = 3`) while pruning semantics on offscreen pages (`clearAndSetSemantics`) and on the log console in `DiagnosticsScreen`, using direct `scrollToPage` jumps for non-adjacent tabs.
  - Collected only `updateAvailable` in `AppRoot`, annotated `AppState` and `UpdateInfo` with `@Immutable`, removed the full-screen initial alpha fade and continuous 60 FPS canvas/pulse tickers on `FccPowerRingGauge` and `PulsingStatusDot`, and memoized `Brush` allocations and `LazyColumn` item keys.
- **Auto FCC & `dji.go.v6` Compatibility (`AutoFccPackagePolicy`, `DjiFlyAccessibilityService`):**
  - Extended `syncAutoFccOwner` with `shouldPauseRunningStandalone()` so `FccKeepaliveService` also pauses on direct re-entry into `dji.go.v6` after manually re-arming Auto FCC in the app without switching through `dji.go.v5` first.

## 1.6.1 - 2026-12-29

- **Secondary Screens & Component Layout Polish:**
  - `ModemScreen`: promoted `4G Link Mode` and `WA341 4G Session` / `4G Activation`, hid the 4G message box when empty, and made `DroneSerialCard` (when a valid serial is present) and `4G Socket Probe` (`/duss/mb/0x205`) collapsible.
  - `DiagnosticsScreen`: moved `FCC Diagnostic` and `Process Logs` to the top, compacted the LED card on `rm700`, and placed `Identity` / `RC Version` side by side in `System Technical Details`.
  - `UpdateScreen`: handled the pre-check state (`info == null && !updateChecked`) with a `CHECK FOR UPDATES` button while keeping the channel selector and Ko-fi card visible.
  - `SideNavigationRail` & `GlowCard`: added `verticalScroll` support to the navigation rail and fixed ripple clipping on `GlowCard` via shared `shape` in `glassmorphism`.
- **Gradle / AGP Toolchain & Test Stability (`build.gradle.kts`, `gradle-wrapper`, `BatchRoutingTest`):**
  - Updated Gradle Wrapper to `9.9.4` (official checksum verified for CI `validate-wrappers`), **Android Gradle Plugin** to `9.5.3` with built-in Kotlin support (`JvmTarget.JVM_21`), and Compose Compiler plugin to `2.2.10`.
  - Fixed `APP_HOME` / `JAVA_HOME` quoting in `gradlew.bat` for Windows paths containing `&`.
  - Made `BatchRoutingTest.routedBatchIsFixedAtBuildTimeEvenIfRoutesChangeBetweenRounds` deterministic by awaiting the first received frame instead of sleeping `20 ms`.

## 1.6.0 - 2026-12-29

- **Architectural Refactor & Home UI (`FccScreen`, `FccViewModel`, `DumlTransport`):**
  - Extracted dedicated modules from `DumlTransport.kt` and `FccViewModel.kt`: [DumlCodec.kt](app/src/main/java/com/freefcc/app/DumlCodec.kt), [SerialParser.kt](app/src/main/java/com/freefcc/app/SerialParser.kt), [AppState.kt](app/src/main/java/com/freefcc/app/AppState.kt), [LanCommandRouter.kt](app/src/main/java/com/freefcc/app/LanCommandRouter.kt), and [FccControlFormatters.kt](app/src/main/java/com/freefcc/app/FccControlFormatters.kt).
  - Redesigned the home screen (`FccScreen`) for 5.5" landscape DJI controller displays: side-by-side `FccPowerRingGauge` and `ModeBadge`, `OPEN DJI FLY` directly below `ENABLE FCC MODE`, manual serial section collapsed by default, and permissions card auto-collapsed once both permissions are granted.
- **FCC Status UX & Startup Permissions (`MainActivity`, `FccScreen`):**
  - Replaced repetitive `"RF mode unverified; firmware 01.00.0900 may ignore it"` / `"FCC?"` text with a clean classic state (`FCC ENABLED` / `FCC ON` / `check DJI Fly`), preserving `VERIFIED` readback and `MISMATCH`/`FAILED` reporting.
  - Fixed the `FccScreen` header badge to display **`STABLE`** (green) for stable releases instead of hardcoded **`BETA`**.
  - Added a sequential startup prompt in `MainActivity` for the **Accessibility** permission (after Notifications and Battery Optimization) with automatic activation of `Auto FCC - Home Point` upon returning from Settings.

## 1.5.92 - 2026-12-29

- **Transport & Upstream Parity (`DumlTransport`, `FccCountryRegion`, `FccKeepaliveService`):**
  - Shared per-port locks across all `DumlTransport` instances (`proxyLocks`, `discoveryLock`), guarded full `captureFrames` / `exchangeWire` / `listenForSerial` / `sendAndReadRaw` / `listenTcpPassive` / `writeTcpOnce` lifecycles, and removed redundant port re-resolution inside `sendFramesDetailedLocked`.
  - Fixed `sendFramesUnixAwaitResponse` (`pending.copyInto` offset, `SocketTimeoutException` vs `IOException` handling, inter-frame delay), removed early serial-parse exit in `listenForSerial`, and enabled `routeFrames = true` in `sendAndReceive`, `FccCountryRegion`, and the bootstrap/country path of `FccKeepaliveService`.
  - Fixed `ACTION_START` (`cancelWorkers()`), `cellular_aircraft` guards in `FccKeepaliveService.start()`, `AppForegroundService`, and `FloatingButtonService`, and avoided holding `HardwareLock` across offline `transport.connect()` in `startRadioHoldLoop`.
- **Activity, Overlay & ViewModel (`MainActivity`, `FloatingButtonService`, `FccViewModel`):**
  - Serialized notification and battery exemption prompts in `MainActivity.onCreate()`, restored `HOME_POINT_TEXT` upon returning from Accessibility settings, and enforced the `cellular_aircraft` guard.
  - Fixed `toggleAutoFccHomePoint()` in the floating overlay to also stop `PERIODIC_10S` and call `clearWriteEvidence()` on `"DE"` restore (re-checking `cellular_aircraft` after acquiring `HardwareLock`).
  - Kept FCC verification enabled in `enableFcc()`, acquired lock before `stopKeepalive()` in `disableFcc()`, checked `report.allWritesOk` in `runFccDiagnostic()`, tracked `fccOutcome != "mismatch"` in runtime state, updated `aircraftFirmware` from `queryDeviceInfo()`, moved `change4g` off the main thread with consistent `holdFcc(false)` release, persisted `AutoFccSelection` only after a successful start, removed UI flicker on `setGps()`, and prevented `!canRequestPackageInstalls()` from blocking fallback APK installs.
- **Compose UI, Config & Tests:**
  - Added `"WIRELESS"` badge in `ConnectionStateHeader`; distinguished FCC/CE verdicts, `isConnected` state, and verified readback in `FccScreen` / `PowerGauge`; fixed `conflict`, monitor switch, and 4G guards in `ModemScreen`; added `Query Controller Version`, `horizontalScroll`, `try/catch` around Share, `rm700` LED guard, and chronological log header in `DiagnosticsScreen`; kept update channel selector always visible in `UpdateScreen`; added busy guards in `DroneSerialCard` and ellipsis / indeterminate progress bar in `StatusBadge` and `LoadingIndicator`.
  - Expanded `configChanges` in `AndroidManifest.xml`, added enum ProGuard rules in `proguard-rules.pro`, fixed `gradlew.bat` for paths with `&` and `JAVA_HOME`, and aligned `--prerelease` in `.github/workflows/build.yml`.
  - Restored `keepaliveProfile_isRadioOnly` in `RegionParseTest` and added `LanControlTest` and `DumlTransportLoopbackTest` coverage (`52` suites, `403` tests passing).

## 1.5.91 - 2026-12-29

- **Full Alignment with Upstream v1.7.5:** Merged all updates from `upstream/main` (`v1.7.0` → `v1.7.5`) while preserving `FreeFCC-Custom` features and split UI (`Auto FCC` Home Point / 10 s, floating overlay, LAN API, GPS/LED, targeted 4G).
- **New Firmware Routing & FCC Modes (`FccRouting`, `fcc_compact.json`):** Discovery of `0xB8` routing tables over WLM and TCP, continuous passive route learning from telemetry (`routeLearner`), per-round application with one routed batch per attempt, shared sequence counter (`0x1000`), TCP fallback for relay streams on `/duss/mb/0x205` (`isRouterReachable`), `Auto` / `New FW` / `Compact` selector in `FccScreen`, and controller service preparation (`ControllerServices`: `switch_abc` / `blackbox_service`).
- **Experimental WA341 4G Session (`CellularSession`):** Added WA341 On/Off controls with confirmation dialog in `ModemScreen`, periodic foreground monitoring (`check4gLink(monitor)`), SIM/APN guide, 600 ms `WlmProbe` window, and CE restore on stop; updated `is4gEndpointReachable` and `sendFramesUnixAwaitResponse` to `SOCK_STREAM` on `/duss/mb/0x205`.
- **Audit Fixes & Optimizations:**
  - `FccRuntimeTracker.beginHardwareSession(Int?)` supports `wirelessOnly` connections without a TCP port; `clearWriteEvidence()` on CE restore and 4G pause prevents stale `isFccEnabled` restoration.
  - Blocked Auto FCC startup from `AppForegroundService`, `FloatingButtonService`, and `FccKeepaliveService` while a 4G session (`cellular_aircraft`) is active.
  - On the legacy path, `enableFcc()` still runs post-profile readback when `FccCountryRegion.ensure` received no reply.
  - Replaced `SimpleDateFormat` with thread-safe `DateTimeFormatter` in logs, dropped the post-entrance `graphicsLayer` offscreen layer in `MainActivity`, disabled the idle infinite animation on `FccPowerRingGauge`, fixed the log `LazyColumn` key in `DiagnosticsScreen`, displayed `updateError` even with cached metadata in `UpdateScreen`, reset download state on channel switch, and delegated `performClick()` in `FloatingButtonService`.
  - Exposed `fcc_path`, `fcc_mode`, `applied_via`, `wireless_only`, and `cellular_session` in LAN `/api/status`.
- **Tests:** Integrated upstream test suites (`BatchRoutingTest`, `CellularSessionTest`, `ControllerServicesTest`, `DiscoveryLoopbackTest`, `FccRoutingTest`, `ReferenceParityTest`) and regression tests (`52` suites, `401` tests passing).

## 1.5.90-beta - 2026-12-17

- **2 s Radio Keepalive (`fcc_keepalive.json`):** Added the upstream radio-only profile (4 frames: enter service mode, set region FCC, commit, exit service mode; `rounds=1`, `inter_frame_delay_ms=30`, `read_window_ms=50`, sender `130`, cmd type `32`) re-sent every 2 seconds in both Auto FCC modes. Fail-closed loading (`FCC keepalive profile unavailable`) and silent hardware/port leases so skipped ticks on busy ports do not interrupt user actions.
- **Honest FCC Outcome:** Removed "FCC applied" / "ready for flight" / "FCC mode active" toasts and claims. UI, logs, and messages report `FCC FRAMES SENT` / `RF MODE UNKNOWN` with the warning `RF mode unverified; firmware 01.00.0900 may ignore it - verify in DJI Fly`; `VERIFIED` is shown only after matching region readback. The gauge no longer implies "CE / standard" without readback evidence.
- **Firmware 01.00.0900/01.00.1000 Notice:** Documented that the aircraft may ignore region changes even when frames and ACKs succeed; no app update or downgrade promise is implied. Updated documentation regarding the `06:72` conflict (`docs/RC331_MCU_FIRMWARE.md` vs upstream hold profile).
- **LAN API:** `/api/status` exposes `diagnostic_report` (last masked FCC report) and `aircraft_firmware`; updated `docs/LAN_CONTROL_API.md` with the new fields, write-evidence `fcc_*` semantics, correction of legacy `periodic_5s` (10 s), and 2 s radio hold details.
- **Tests:** Added tests for the `fcc_keepalive.json` asset, 2 s hold cadence, LAN JSON, and honest UI presentation (full `testDebugUnitTest` passing).

## 1.5.89-beta - 2026-12-17

- **Selective Alignment with Upstream v1.6.3:** Merged applicable improvements while preserving all fork features and split UI (LAN API, overlay, Auto FCC Home Point/10 s, GPS/LED, targeted 4G, `minSdk 29`).
- **Honest FCC/CE Verdict (`ApplyPolicy`):** Reads the region code after frame writes; `VERIFIED` only when readback confirms an FCC-style region (`AU`/`NZ`/`US`/`USA`/`CA`) or CE (including `GB`/`UK`), otherwise `SENT`/`MISMATCH`/`FAILED`. Removed unverifiable dBm / max-power claims.
- **CE Region Restore:** Added `ce_restore.json` profile (single reset frame) and button; stops Auto FCC first and clears selection so background ticks do not reapply FCC.
- **UI & Diagnostics:** FCC diagnostic runs a single round with a 400 ms ACK window, logs per-frame verdicts and firmware versions (DJI `AA.BB.CCDD` format), and builds a copyable masked report. Added read-only 4G link check (`WlmProbe`: SDR/Transitional/HYBRID).
- **More Resilient Keepalive:** Silent hardware leases for background ticks (no UI busy flicker), short waits for user actions, renewed partial wake lock, stop via `stopService()`, fail-closed foreground promotion; a successful manual FCC write starts the selected Auto FCC mode (defaulting to periodic 10 s if none is selected).
- **Hardened Updater:** Size/SHA-256/ZIP signature checks, detailed error messages (rate limit, network, TLS, timeout), preference for `app-release.apk`, download before package-install permission prompt, downgrade guard, and version parsing with uppercase `V` / suffixes; preserved fork endpoints and channels.
- **Transport & Parsing:** `sendFramesDetailed` with per-frame ACK classification, response scanning across mixed telemetry (`findResponse`), `readRegion`, checksum-safe `SerialParser`, and handling of non-`IOException` transport/connect failures.
- **Stability & CI:** `runOnIO` uses `CoroutineStart.ATOMIC` so lock release is never dropped on cancellation; CI uses minimal permissions and verifies that `v*` tags match `versionName`/`APP_VERSION` and signing secrets are present.

## 1.5.88 - 2026-10-04

- **Vibration Permission Fix & SDK Cleanup:** Added `<uses-permission android:name="android.permission.VIBRATE" />` to fix a fatal lint error and removed obsolete SDK checks (< API 23/26) for Android 10+ controllers (DJI RC 2 / RC Pro).
- **Semantic Update Check & UI Badge:** Update checks now use strict semantic comparison (`isNewerThan`) without false downgrade prompts on local builds or stable channels; fixed the status badge color in `UpdateScreen`.
- **SHA-256 Integrity & Resilient APK Download:** Automatic SHA-256 checksum extraction from GitHub release notes and reliable download progress calculation even with `Transfer-Encoding: chunked` responses.
- **Resilient Home Point Detection:** Added a static multilingual fallback catalog (`STATIC_FALLBACK_PHRASES`) so Auto FCC Home Point stays armed even if DJI Fly resource loading fails.
- **Anti-Noise Aircraft Recognition Filter:** Introduced `isModelWord` and `CATALOG_NAMES` validation in `AircraftModelCatalog` so unrelated on-screen text (e.g., terms or DJI dialogs) is not mistaken for a drone model.
- **4G Serial Detection with Active Fallback:** In `getOrProbeSerial()`, if passive telemetry does not supply a serial within 2 seconds, `probeSerialActive` runs immediately for reliable 4G payload serial resolution.
- **Vitya Mod Launch Compatibility:** Added detection and direct launch support for modded DJI Fly (`dji.go.v6`).

## 1.5.87 — 2026-09-11

- **Vitya Mod Compatibility (`dji.go.v6`):** Added the `AutoFccPackagePolicy` mutual-exclusion rule to detect modded DJI Fly (`dji.go.v6`) and automatically pause Auto FCC to prevent serial/port contention on the controller, resuming when stock DJI Fly (`dji.go.v5`) opens.
- **Dynamic Parameter Resolution (GPS & LED):** Introduced `ParameterAddress` and `ParameterHash` to dynamically resolve firmware parameter names (including short names `forearm_led_ctrl` and `gps_enable` on newer series such as Lito X1) with CRC recalculation and LED profile hashing via `LedProfileHash`.
- **Immediate Reset on Model Swap:** Cleared cached parameter addresses and verified states as soon as a different aircraft model is detected on screen (`confirmedModelSwap`), preventing stale addresses from being sent to a new drone.
- **Strict Fail-Closed 4G Validation:** Added strict integrity checks in `Profiles.kt` to guarantee exclusive use of the targeted `0x51:0x1A` frame, rejecting any legacy 128-frame sweep.

## 1.5.71-beta — 2026-08-10

- **Aircraft Catalog & Identification Upgrades:** Added support for product code WA151 (DJI Lito X1), passive DUML model code resolution, serial length normalization, and HardwareLock socket contention protection.
- **Performance Optimization:** Eliminated heavy string allocations in the passive telemetry listener, reducing CPU load and memory usage during background DUML monitoring.

## 1.5.69-beta — 2026-08-05

- **Experimental UI & Aircraft Identification:** Complete redesign of app dashboard layout with 0% CPU re-composition rendering, telemetry status top header with beta tag, update channel switcher (🟢 Stable vs 🧪 Beta), WA530 (DJI Avata 360) aircraft model support, corporate service word filtering, and native memory leak protections.

## 1.5.66 — 2026-08-03

- **UI Restyling, Update Channel Switcher & Memory Safety:** Added FCC Power Ring Gauge with sweep gradient rotation, bobbing drone flight animation in aircraft identity card, pulsing halo ring on floating overlay button, Update Channel Switcher (🟢 Stable vs 🧪 Beta) with rollback support, native AccessibilityNodeInfo memory leak resolution, ToneGenerator audio beep feedback for DJI RC/RC2 controllers, and total download count badge in README.

## 1.5.65 — 2026-08-03

- **Audio Feedback & Quick CE/FCC Switch:** Added system audio tone beep feedback (`ToneGenerator`) upon FCC verification for speaker-only DJI RC / RC2 controllers, quick CE (Standard) vs FCC (AU) mode switch in the overlay mini menu, and dynamic country targeting.

## 1.5.64 — 2026-08-02

- **Performance & Graphics Refactor:** Zero-allocation fast hex stringifier for high-throughput LAN control and DUML packet logging (20x faster, 90% less RAM). Added ambient pulsing status dots and glassmorphic UI card gradients.

## 1.5.63 — 2026-08-01

- **Interactive Update Banner:** Fixed update notification card on home screen to be fully clickable, adding a direct AGGIORNA / INSTALLA action button and real-time download progress bar.

## 1.5.62 — 2026-08-01

- **Dynamic RF Status Indicator:** Added visual color indicators (🟢 Green for active `AU`/FCC mode, 🟠 Orange for CE, ⚪ Gray when inactive) to the Floating Overlay button.
- **System Permissions Status Card:** Added a live "Stato Sistema & Permessi" card on the home screen to monitor and grant Accessibility (Home Point) and Overlay permissions with one tap.
- **Documentation & Localization:** Completed English translations of all 27 technical documentation files in `docs/` and updated upstream repository attributions.

## 1.5.61 — 2026-07-31

- **FreeFCC Custom (NobodySan97):** New customized release with upgraded architecture and fully localized interface.
- **Floating Overlay Menu:** Added floating mini menu overlay to control FCC functions directly over the DJI Fly app.
- **Live Radio Status:** Dynamic monitoring of drone radio state (`AU` vs `CE` / `FCC`) with in-flight Toast notifications.
- **Updates & Links:** Configured app update links and issue reporting endpoints pointing to `NobodySan97/FreeFCC-Custom`.
- **Test Suite:** Integrated over 25 unit test suites to validate `DumlTransport`, `HomePointMonitor`, `AircraftModelCatalog`, and runtime services.

## 1.5.56 — 2026-07-28

- Model code no longer survives aircraft swap. On live RC2 under Info, `DJI Avata 360` + `WM169` was displayed: the name was read correctly, but the code remained from a previous session and belonged to another Avata. Now name and code form a single pair: cached code is cleared if it contradicts current name or if the name changes and no new code is supplied.
- Aircraft name recognized inside phrases, not just when it occupies the entire UI element: `Connected: DJI Avata 360` is read in full.
- Known table name no longer truncates screen name: `DJI Avata` is not substituted for `DJI Avata 360`.
- `Refresh aircraft identity` button no longer reports "model not found" when name is already read from screen and controller simply does not publish code.

## 1.5.55 — 2026-07-27

- Aircraft name taken verbatim from DJI app screen and no longer checked against known model table. On Avata 360 the name was right on screen but discarded because `WA530` code was missing in table—only S/N was identified. Now any name matching `DJI …` up to three words is recognized, even if app doesn't know the model.
- To avoid misidentifying unrelated text as model, name accepted either when it occupies entire UI element or when product code is on the same line. Non-aircraft DJI products filtered out by first word: `Fly`, `Care`, `Store`, `Goggles`, `RC`, `Osmo`, etc.
- Code table remains fallback: supplies name when only code is visible on screen, and restores code for unambiguous name.

## 1.5.54 — 2026-07-26

- Drone model read from DJI app screen: prints both product code and name, avoiding opening DUML ports altogether.
- App no longer probes ports blindly. Previously for unknown models, background service probed six ports every 5 seconds including `40007` under shared lock with LED/GPS/FCC—continuing as long as DJI app was open with drone off. Now passive reading `00:82`/`03:34` triggers only when screen names drone without code, exactly once per model.
- Local code catalog added: `WA233/WA234/WA341/WA140/WA150/WA141/WA520/WA521`, `WM162/WM169/WM260/WM2605/WM261/WM265E/M/T` and platform `WM240/245/246/247`.
- Name matching doesn't trigger inside longer strings and selects longest name: `DJI Air 3S` no longer matches as `DJI Air 3`. Generic name `DJI Mavic 2` intentionally not mapped back to code (there are four variants).
- Pilot 2 screen read alongside DJI Fly. For `WM265T` on RM510, docs note `03:34` doesn't arrive without active Pilot 2, so name is taken from screen or code table.

## 1.5.53 — 2026-07-26

- Model identification no longer restricted to `WA/WM` codes: `00:82` response accepts any safe alphanumeric product code except controller codes starting with `RC/RM/GL`.
- If DJI Fly does not supply commercial name, Info tab displays exact product code instead of `Not detected`.

## 1.5.52 — 2026-07-26

- Info tab obtains drone model via short passive DUML read: verified `DJI Air 3S / WA234` on RC Pro 2 and `DJI Mavic 3T / WM265T` on RM510.
- On RC Pro 2, manual refresh opens DJI Fly if needed; on RM510 model is available directly without launching Pilot 2.
- 4G parser handles enterprise codes with suffixes without truncating `WM265T` to `WM265`.

## 1.5.51 — 2026-07-26

- On first launch, app requests battery optimization exemption once. Auto FCC and LAN bridge live in app process, so Doze mode previously stopped them silently. Rejection is recorded; subsequent grants only manual via Android settings.
- LAN Control Bridge no longer turns on automatically. Default `lan_log_enabled` changed to off; toggle in Log tab is sole way to bring up bridge. Saved values for existing users preserved.
- Live parameter manager verification on Air 3S + RC Pro 2: `03:E0` responds `entries_num=1513`, `03:E1` returns name pair (short/full), `03:F7` lamp hash yields `def=0xEF, min=0, max=255`. Indexed path `03:E1/E2/E3` works without hash; 2015 format (`03:F0`) ignored by aircraft. Details in [`docs/FLYC_PARAM_TABLE.md`](docs/FLYC_PARAM_TABLE.md).

## 1.5.50 — 2026-07-25

- FCC core reduced from 17 to 14 frames: removed two `06:72` frames (identified in RC2 firmware as `set stick value lock`) and extraneous `max_height=500` write. Country read-first flow, two rounds, and remaining frames unchanged.
- Removed unconfirmed `ce_restore` from LAN API and dangerous/dead runtime assets `ce_restore.json` and `fcc_keepalive.json`.
- Added regression test for FCC asset composition: exactly 14 frames, no `06:72`, no `max_height`, no deleted legacy profiles.
- DUML reference docs re-verified against original ELF/MCU sources: corrected overbroad `10:58` absence claims, relocation method boundaries, RC2 command count, and ACK assertions.

## 1.5.49 — 2026-07-24

- README and manual FCC comments aligned with read-first country flow: `07:30=AU` sent only after mismatched `07:19`, and `fcc_keepalive.json` explicitly flagged as reference-only profile.
- Deduplication of periodic country logs now accounts for write/read completion and matching ACK, preventing transport state changes from being hidden behind matching country readback.

## 1.5.48 — 2026-07-24

- Country region read first and written only on mismatch. General flow for all paths: `07:19` returns current region; if equal to target `AU`, `07:30` write skipped entirely; if mismatched (or unreadable), write executed followed by readback.
- If `07:19` still doesn't return `AU` after write, write retried up to 3 times. Unconfirmed results logged without blocking remaining sequence.
- `Auto FCC — every 5 seconds` mode refactored: tick consists of single read-only `07:19`. While region matches target, nothing sent. Upon mismatch, region write executed followed by full `fcc.json` (14 frames × 2 rounds). In steady state, load drops from 72 exchanges/min to 12.
- `fcc_keepalive.json` no longer sent at runtime, retained only as reverse-engineering reference.
- Log format updated: `initial=` region before intervention, `writes=` count of writes required (`0` means write not needed).

## 1.5.47 — 2026-07-24

- `Auto FCC — every 5 seconds` mode resets region every tick. Country write `07:30=AU` executed per tick alongside read-only `07:19` and legacy frames.
- Log noise eliminated: country tick line written only on result change (ACK, readback, or confirmation status).

## 1.5.46 — 2026-07-24

- Country/region setup no longer repeated within each round of FCC profile. Before FCC core, app sends exactly one `07:30=AU`, then one read-only `07:19`, reporting whether `AU` readback is confirmed.
- After successful live test on RC2 `rc331`, duplicate `07:30`, separate `07:18`, and blind `07:19` removed from `fcc.json`. Core profile reduced from `21 × 2` to `14 × 2`.
- On live `rc331`, single `07:30=AU` via port `8901` received ACK `00 01`, subsequent `07:19` returned `00 41 55 00`.

## 1.5.45 — 2026-07-23

- Resolved duplicate foreground notification on Auto FCC launch. App status and active mode share single channel and notification ID; stopping keepalive does not remove primary notification.

## 1.5.44 — 2026-07-23

- Repository renamed to `NobodySan97/FreeFCC-Custom` (previously `danusha2345/SkylabFCCfree`); updater, README, release links, and Gradle project updated.
- Installation on RC2 no longer requires `04_Edge Gestures`. After first launch, app opens from persistent notification and restores background service on controller boot.
- Persistent notification status bar displays selected mode: `Auto FCC: Home Point`, `Auto FCC: every 5 seconds`, or `Auto FCC: Off`, with 3 actions to switch modes.
- Auto FCC screen uses compact `2×2` grid: left side Auto FCC switches, right side manual `Send FCC Request` and highlighted `Open DJI Fly`.
- `Auto FCC — Home Point` remains active after first application, waiting for next flight session Home Point (e.g. after battery swap without restarting controller).

## 1.5.43 — 2026-07-22

- Added dedicated persistent foreground service displaying app status in notification shade.
- Service starts automatically on `BOOT_COMPLETED` and APK update (`MY_PACKAGE_REPLACED`) without opening DJI Fly or sending commands.
- On Android 13+, app automatically requests `POST_NOTIFICATIONS` on first launch.

## 1.5.42 — 2026-07-22

- Added asynchronous LAN command `logcat_capture` for bounded read-only capture of `DUSS73`, `OpenFCC.*`/`OpenFCC-LinkState` tags, and `AndroidRuntime` errors (default 60s, max 160 lines).
- Command executes fixed `/system/bin/logcat` binary only; LAN clients cannot pass arbitrary tags or shell commands.

## 1.5.41 — 2026-07-21

- Replaced active localhost connect-scan with passive `/proc/net/tcp*` parsing. `local_socket_inventory` returns passive socket listener state without zero-payload socket probing.
- Confirmed TCP listener ports `5744`, `8901`, `40007`, `40008`, `40009`, `8902` on RC2.

## 1.5.40 — 2026-07-21

- Added manual LAN command `local_socket_inventory` for bounded scan of localhost ports and socket tables.
- Discovered active high-rate stream `8902` with length-delimited framing.

## 1.5.39 — 2026-07-21

- Moved 4G controls to dedicated tab next to FCC (identity, probe, 128-frame profile).
- Model allowlist removed from 4G flow: accepts valid 1581 S/N or `WAxxx`/`WMxxx` product code.
- Device Info simplified: app version, controller code, aircraft code, full S/N, LAN bridge.

## 1.5.38 — 2026-07-21

- Enhanced GPS ON/OFF control: five fast idempotent `03:F9` writes 100 ms apart, releasing port `40007`, followed by 3-attempt status Refresh.

## 1.5.37 — 2026-07-21

- Addressed asynchronous GPS state change delay: GPS ON/OFF performs 3 bounded writes (150 ms interval), releases `40007`, then triggers automatic Refresh on a new lease.

## 1.5.36 — 2026-07-21

- GPS writes include 1.5s delay before readback and 1s before retry (max 3 attempts).
- Removed confusing `Offline/Session ready` header badge.

## 1.5.35 — 2026-07-21

- GPS/LED manual refresh retries up to 3 times, stopping on first valid readback.
- Last verified GPS/LED states saved with timestamp across app restarts.

## 1.5.34 — 2026-07-21

- GPS/LED refresh and post-command verification perform up to 2 readback attempts.

## 1.5.33 — 2026-07-21

- GPS and LED panels execute actions directly via proxy `40007` without requiring prior Auto FCC launch.

## 1.5.31 — 2026-07-21

- Accessibility Home Point matcher inspects both event payload and active window text for "Home Point updated" in all DJI Fly locales.
- Added explicit Auto FCC modes: **Auto FCC — Home Point** and **Auto FCC — every 5 sec**.

## 1.5.30 — 2026-07-21

- Added Home Point event test for RC2 with DJI Fly 1.21.4 via Android Accessibility service.

## 1.5.29 — 2026-07-21

- Increased Home Point stream reconnect interval from 5s to 10s.
- Added **Cancel Auto FCC** button and notification action.
- Renamed **Connect** button to **Auto FCC**.

## 1.5.28 — 2026-07-20

- Serialized long-running DUML operations per localhost port to prevent session conflicts.
- App reads initial LED state after Connect.
- Compacted UI layout for small controller screens.

## 1.5.27 — 2026-07-20

- RC Pro 2 (`rc520`) Home Point listener uses telemetry stream on port `40009`.
- Listener waits for `home_state=true` or explicit cancellation across temporary stream drops.

## 1.5.26 — 2026-07-20

- Manual FCC recovery clears stale `monitor_failed` UI status.
- Documented SDR config `09:21` byte shape change (29 → 31 bytes) after FCC apply.

## 1.5.25 — 2026-07-20

- Auto FCC after `Home Point=true` waits 2s for regional init, re-reads profile, and sends to DUML port identified during Connect.
- Back button minimizes app instead of finishing Activity, preserving ViewModel and LAN state.

## 1.5.24 — 2026-07-20

- Home Point parser handles both direct DUML streams and `55 cc 30 75` envelope framing.
- Preserved Connect state across Activity recreation while process is alive.

## 1.5.23 — 2026-07-20

- Home Point listener made purely passive on socket `40007` without primer/query writes.

## 1.5.22 — 2026-07-20

- Simplified user flow: tap `Connect` → app waits for `Home Point=true` → sends full FCC profile once → stops listener.

## 1.5.21 — 2026-07-20

- Version in UI, LAN status, and update check read directly from `BuildConfig.VERSION_NAME`.
