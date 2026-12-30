# Changelog

## 1.6.2 - 2026-12-30

- **Fluidità UI & Ottimizzazioni Compose (`MainActivity`, `AppState`, `PowerGauge`, `StatusBadge`):**
  - Aggiornato `androidx.compose:compose-bom` a `2025.12.00` (Compose 1.10 con `RectManager`) per abbattere il costo del ricalcolo di semantica e coordinate durante scorrimenti e cambi scheda con servizi di accessibilità attivi.
  - Pre-composte tutte e 4 le schede in `HorizontalPager` (`beyondViewportPageCount = 3`) rimuovendo la semantica dalle pagine fuori schermo (`clearAndSetSemantics`) e dalla console log in `DiagnosticsScreen`, con salto diretto (`scrollToPage`) su schede non adiacenti.
  - Raccolto solo `updateAvailable` in `AppRoot`, annotati `AppState` e `UpdateInfo` con `@Immutable`, rimossi il fade-in iniziale a schermo intero e i ticker continui a 60 FPS su `FccPowerRingGauge` e `PulsingStatusDot`, e memoizzati i `Brush` e le chiavi `LazyColumn`.
- **Auto FCC & Compatibilità `dji.go.v6` (`AutoFccPackagePolicy`, `DjiFlyAccessibilityService`):**
  - Esteso `syncAutoFccOwner` con `shouldPauseRunningStandalone()` per mettere in pausa `FccKeepaliveService` anche al rientro diretto su `dji.go.v6` dopo riattivazione manuale di Auto FCC in app, senza passare prima da `dji.go.v5`.

## 1.6.1 - 2026-12-29

- **Riordino UI Schermate Secondarie & Componenti:**
  - `ModemScreen`: portato in evidenza `4G Link Mode` e `WA341 4G Session` / `4G Activation`, nascosto il box messaggio 4G quando vuoto, rese richiudibili `DroneSerialCard` (quando seriale valido) e `4G Socket Probe` (`/duss/mb/0x205`).
  - `DiagnosticsScreen`: portati in alto `FCC Diagnostic` e `Process Logs`, compattata la card LED su `RM700` e affiancati i pulsanti `Identity` / `RC Version` in `System Technical Details`.
  - `UpdateScreen`: gestito lo stato pre-check (`info == null && !updateChecked`) con pulsante `CHECK FOR UPDATES`, selettore canale e card Ko-fi sempre visibili.
  - `SideNavigationRail` & `GlowCard`: aggiunto supporto `verticalScroll` nella barra laterale e clipping corretto del ripple su `GlowCard` tramite `shape` condivisa in `glassmorphism`.
- **Toolchain Gradle / AGP & Stabilità Test (`build.gradle.kts`, `gradle-wrapper`, `BatchRoutingTest`):**
  - Aggiornato Gradle Wrapper a `9.9.4` (checksum ufficiale verificato per CI `validate-wrappers`), **Android Gradle Plugin** a `9.5.3` con supporto Kotlin built-in (`JvmTarget.JVM_21`), e Compose Compiler plugin a `2.2.10`.
  - Corretto il quoting di `APP_HOME` / `JAVA_HOME` in `gradlew.bat` per i percorsi Windows contenenti `&`.
  - Reso deterministico `BatchRoutingTest.routedBatchIsFixedAtBuildTimeEvenIfRoutesChangeBetweenRounds` attendendo la ricezione del primo frame invece del `Thread.sleep(20)` fisso.

## 1.6.0 - 2026-12-29

- **Riorganizzazione Architetturale & UI Home (`FccScreen`, `FccViewModel`, `DumlTransport`):**
  - Estratti da `DumlTransport.kt` e `FccViewModel.kt` i moduli dedicati [DumlCodec.kt](app/src/main/java/com/freefcc/app/DumlCodec.kt), [SerialParser.kt](app/src/main/java/com/freefcc/app/SerialParser.kt), [AppState.kt](app/src/main/java/com/freefcc/app/AppState.kt), [LanCommandRouter.kt](app/src/main/java/com/freefcc/app/LanCommandRouter.kt) e [FccControlFormatters.kt](app/src/main/java/com/freefcc/app/FccControlFormatters.kt).
  - Ridisegnata la home (`FccScreen`) per schermi orizzontali da 5.5" dei radiocomandi DJI: `FccPowerRingGauge` e `ModeBadge` affiancati, pulsante `OPEN DJI FLY` integrato subito sotto `ENABLE FCC MODE`, sezione seriale manuale richiudibile di default e card permessi auto-compatta quando entrambi i permessi sono attivi.
- **UX Stato FCC & Permessi Iniziali (`MainActivity`, `FccScreen`):**
  - Rimossi i testi ripetitivi `"RF mode unverified; firmware 01.00.0900 may ignore it"` e `"FCC?"` in favore di uno stato classico pulito (`FCC ENABLED` / `FCC ON` / `check DJI Fly`), mantenendo la verifica `VERIFIED` e le segnalazioni `MISMATCH`/`FAILED`.
  - Corretto il badge dell'header in `FccScreen`: mostra **`STABLE`** (verde) per le release stabili anziché **`BETA`** hardcoded.
  - Aggiunto il prompt iniziale sequenziale in `MainActivity` per il permesso **Accessibilità** (dopo Notifiche ed Esclusione Batteria) con attivazione automatica di `Auto FCC - Home Point` al rientro dalle Impostazioni.

## 1.5.92 - 2026-12-29

- **Trasporto & Parità Upstream (`DumlTransport`, `FccCountryRegion`, `FccKeepaliveService`):**
  - Lock per porta condiviso tra tutte le istanze in `DumlTransport` (`proxyLocks`, `discoveryLock`), protezione dell'intero ciclo `captureFrames` / `exchangeWire` / `listenForSerial` / `sendAndReadRaw` / `listenTcpPassive` / `writeTcpOnce`, e rimozione della ri-risoluzione porta dentro `sendFramesDetailedLocked`.
  - Corretto `sendFramesUnixAwaitResponse` (`pending.copyInto` offset, distinzione `SocketTimeoutException` / `IOException`, attesa inter-frame), rimosso l'early-exit di serial parsing in `listenForSerial` e attivato `routeFrames = true` in `sendAndReceive`, `FccCountryRegion` e nel percorso bootstrap/country di `FccKeepaliveService`.
  - Corretti `ACTION_START` (chiamata `cancelWorkers()`), controllo `cellular_aircraft` in `FccKeepaliveService.start()`, `AppForegroundService` e `FloatingButtonService`, ed evitato l'hold di `HardwareLock` durante `transport.connect()` offline in `startRadioHoldLoop`.
- **Activity, Overlay & ViewModel (`MainActivity`, `FloatingButtonService`, `FccViewModel`):**
  - Serializzati i prompt di notifica ed esclusione batteria in `MainActivity.onCreate()`, aggiunto ripristino automatico di `HOME_POINT_TEXT` al rientro dalle impostazioni di Accessibilità e guardia `cellular_aircraft`.
  - Corretto `toggleAutoFccHomePoint()` nel servizio flottante per gestire anche lo stop di `PERIODIC_10S` e `clearWriteEvidence()` su ripristino `"DE"` (ri-controllando `cellular_aircraft` dopo `HardwareLock`).
  - Verifica FCC sempre abilitata in `enableFcc()`, acquisizione lock prima di `stopKeepalive()` in `disableFcc()`, `report.allWritesOk` in `runFccDiagnostic()`, gestione `fccOutcome != "mismatch"` nel tracker runtime, aggiornamento `aircraftFirmware` da `queryDeviceInfo()`, `change4g` off-main-thread con sblocco `holdFcc(false)` coerente, fissaggio `AutoFccSelection` solo ad avvio riuscito, rimozione sfarfallio UI su `setGps()` e fallback installer non bloccato su `!canRequestPackageInstalls()`.
- **UI Compose, Config & Test:**
  - Badge `"WIRELESS"` in `ConnectionStateHeader`; distinzione accurata tra esiti FCC/CE, vincolo `isConnected` e stato verificato in `FccScreen` / `PowerGauge`; fix `conflict`, switch monitoraggio e vincoli 4G in `ModemScreen`; `Query Controller Version`, `horizontalScroll`, Share con `try/catch`, protezione LED su `rm700` e intestazione log cronologica in `DiagnosticsScreen`; selettore canale sempre visibile in `UpdateScreen`; guardie busy in `DroneSerialCard` ed ellissi / barra indeterminata in `StatusBadge` e `LoadingIndicator`.
  - Esteso `configChanges` in `AndroidManifest.xml`, aggiunte regole enum ProGuard in `proguard-rules.pro`, corretto `gradlew.bat` per path con `&` e `JAVA_HOME`, e allineato `--prerelease` in `.github/workflows/build.yml`.
  - Ripristinato `keepaliveProfile_isRadioOnly` in `RegionParseTest` e aggiunti test su `LanControlTest` e `DumlTransportLoopbackTest` (`52` suite, `403` test verdi).

## 1.5.91 - 2026-12-29

- **Allineamento completo a Upstream v1.7.5:** Integrati tutti gli aggiornamenti da `upstream/main` (`v1.7.0` → `v1.7.5`) preservando le funzionalità e la UI split di `FreeFCC-Custom` (`Auto FCC` Home Point / 10 s, overlay flottante, LAN API, GPS/LED, 4G mirato).
- **Routing Nuovo Firmware & Modalità FCC (`FccRouting`, `fcc_compact.json`):** Discovery delle tabelle rotte `0xB8` su WLM e TCP, apprendimento passivo continuo delle rotte dalle telemetrie (`routeLearner`), applicazione per-round con batch instradato una volta per tentativo, contatore sequenza condiviso (`0x1000`), fallback TCP per relay stream su `/duss/mb/0x205` (`isRouterReachable`), selettore `Auto` / `New FW` / `Compact` in `FccScreen` e preparazione servizi controller (`ControllerServices`: `switch_abc` / `blackbox_service`).
- **Sessione 4G Sperimentale WA341 (`CellularSession`):** Aggiunti controlli On/Off WA341 con dialogo di conferma in `ModemScreen`, monitoraggio periodico a schermo aperto (`check4gLink(monitor)`), guida SIM/APN, finestra `WlmProbe` da 600 ms e ripristino CE allo stop; `is4gEndpointReachable` e `sendFramesUnixAwaitResponse` aggiornati a `SOCK_STREAM` su `/duss/mb/0x205`.
- **Bugfix & Ottimizzazioni da Audit:**
  - `FccRuntimeTracker.beginHardwareSession(Int?)` supporta connessioni `wirelessOnly` senza porta TCP; `clearWriteEvidence()` su ripristino CE e pausa 4G impedisce il ripristino spurio di `isFccEnabled`.
  - Bloccato l'avvio di Auto-FCC da `AppForegroundService`, `FloatingButtonService` e `FccKeepaliveService` mentre è attiva una sessione 4G (`cellular_aircraft`).
  - Su path legacy, `enableFcc()` esegue comunque il readback post-profilo se `FccCountryRegion.ensure` non aveva ricevuto risposta.
  - Sostituito `SimpleDateFormat` con `DateTimeFormatter` thread-safe nei log, rimosso il layer offscreen `graphicsLayer` a fine animazione in `MainActivity`, disattivata l'animazione infinita di `FccPowerRingGauge` a riposo, corretta la chiave `LazyColumn` dei log in `DiagnosticsScreen`, reso visibile `updateError` anche con metadati in cache in `UpdateScreen`, azzerato stato download al cambio canale e delegato `performClick()` su `FloatingButtonService`.
  - Esposti in LAN `/api/status` i campi `fcc_path`, `fcc_mode`, `applied_via`, `wireless_only` e `cellular_session`.
- **Test:** Integrati i test upstream (`BatchRoutingTest`, `CellularSessionTest`, `ControllerServicesTest`, `DiscoveryLoopbackTest`, `FccRoutingTest`, `ReferenceParityTest`) e aggiunti test di regressione (`52` suite, `401` test verdi).

## 1.5.90-beta - 2026-12-17

- **Keepalive Radio ogni 2 s (`fcc_keepalive.json`):** Aggiunto il profilo radio-only upstream (4 frame: ingresso service mode, set region FCC, commit, uscita service mode; `rounds=1`, `inter_frame_delay_ms=30`, `read_window_ms=50`, sender `130`, cmd type `32`) reinviato ogni 2 secondi in entrambe le modalità Auto FCC. Caricamento fail-closed (`FCC keepalive profile unavailable`) e lease hardware/porta silenziosi: i tick saltati per lock o porta occupata non disturbano le azioni utente.
- **Esito FCC Onesto:** Rimossi toast e claim "FCC applied"/"ready for flight"/"FCC mode active". UI, log e messaggi riportano `FCC FRAMES SENT` / `RF MODE UNKNOWN` con l'avviso `RF mode unverified; firmware 01.00.0900 may ignore it - verify in DJI Fly`; `VERIFIED` resta possibile solo con readback di regione coerente. Il gauge non mostra più "CE / standard" senza evidenza.
- **Avviso Firmware 01.00.0900/01.00.1000:** Documentato che il velivolo può ignorare il cambio regione anche con frame inviati e ACK; nessun aggiornamento app o downgrade è promesso. Aggiornata la nota sul conflitto documentale per `06:72` (`docs/RC331_MCU_FIRMWARE.md` vs profilo hold upstream).
- **LAN API:** `/api/status` espone `diagnostic_report` (ultimo report FCC mascherato) e `aircraft_firmware`; aggiornata `docs/LAN_CONTROL_API.md` con i nuovi campi, la semantica di `fcc_*` come sola evidenza di scrittura, la correzione del valore legacy `periodic_5s` (10 s) e l'hold radio da 2 s.
- **Test:** Nuovi test per asset `fcc_keepalive.json`, cadenza hold 2 s, JSON LAN e presentazione UI onesta (`testDebugUnitTest` completo).

## 1.5.89-beta - 2026-12-17

- **Allineamento Selettivo a Upstream v1.6.3:** Integrati i miglioramenti applicabili preservando tutte le funzionalità e la UI split della fork (LAN API, overlay, Auto FCC Home Point/10 s, GPS/LED, 4G mirato, `minSdk 29`).
- **Verdetto FCC/CE Onesto (`ApplyPolicy`):** Dopo l'invio dei frame viene letto il codice regione; `VERIFIED` solo se il readback conferma una regione FCC-style (AU/NZ/US/USA/CA) o CE (inclusi GB/UK), altrimenti `SENT`/`MISMATCH`/`FAILED`. Rimossi i claim non verificabili su dBm/potenza massima.
- **Ripristino Regione CE:** Nuovo pulsante e profilo `ce_restore.json` (singolo frame di reset); ferma prima Auto FCC e azzera la selezione, così un tick in background non riapplica FCC.
- **Grafica e Diagnostica:** La diagnostica FCC esegue un round con finestra ACK da 400 ms, registra l'esito per frame, le versioni firmware (formato DJI `AA.BB.CCDD`) e genera un report mascherato copiabile. Aggiunto controllo read-only del link 4G (`WlmProbe`: SDR/transitorio/HYBRID).
- **Keepalive Più Robusto:** Lease hardware silenziosi per i tick in background (la UI non lampeggia "busy"), attesa breve per le azioni utente, wake lock parziale rinnovato, stop tramite `stopService()`, avvio foreground fail-closed; un cambio FCC manuale riuscito avvia la modalità Auto FCC selezionata (default periodico 10 s se nessuna è selezionata).
- **Updater Rafforzato:** Controllo dimensione/checksum SHA-256/firma ZIP, messaggi d'errore dettagliati (rate limit, rete, TLS, timeout), preferenza per `app-release.apk`, download prima del permesso di installazione, guardia contro APK obsoleti e parsing versioni con `V` maiuscola/suffissi; mantenuti endpoint e canali custom della fork.
- **Trasporto e Parsing:** `sendFramesDetailed` con classificazione ACK per frame, scansione delle risposte tra telemetria mista (`findResponse`), `readRegion`, `SerialParser` robusto contro byte di checksum, gestione errori di trasporto/connect non-`IOException`.
- **Stabilità e CI:** `runOnIO` con `CoroutineStart.ATOMIC` per non perdere il rilascio del lock in caso di cancellazione; CI con permessi minimi e controllo che il tag `v*` corrisponda a `versionName`/`APP_VERSION` e che i secret di firma siano presenti.

## 1.5.88 - 2026-10-04

- **Fix Permesso Vibrazione & Pulizia SDK:** Aggiunto il permesso `<uses-permission android:name="android.permission.VIBRATE" />` per correggere il lint error fatale ed eliminati i controlli di versione SDK obsoleti (< API 23/26) per target nativo Android 10+ (DJI RC 2 / RC Pro).
- **Verifica Aggiornamenti Semantica & UI Badge:** La verifica aggiornamenti utilizza ora un confronto semantico rigoroso (`isNewerThan`) senza falsi avvisi di downgrade in caso di build locali o canali stabili; corretto il colore del badge di stato in `UpdateScreen`.
- **Integrità SHA-256 e Download APK Resiliente:** Estrazione automatica del checksum SHA-256 dalle note di rilascio GitHub e calcolo affidabile della percentuale di download anche con risposte HTTP chunked (`Transfer-Encoding: chunked`).
- **Resilienza Rilevamento Home Point:** Inclusione di un catalogo multilingua statico di fallback (`STATIC_FALLBACK_PHRASES`) per garantire l'armamento dell'Auto FCC anche se la lettura delle risorse di DJI Fly fallisce.
- **Filtro Anti-Frammenti Riconoscimento Drone:** Introdotto il filtro di validazione `isModelWord` e `CATALOG_NAMES` in `AircraftModelCatalog` per impedire che testi a schermo (es. termini d'uso o dialoghi DJI) vengano scambiati per modelli di drone.
- **Rilevamento Seriale 4G con Fallback Attivo:** In `getOrProbeSerial()`, qualora la telemetria passiva non fornisca il seriale entro 2 secondi, viene eseguita immediatamente la query attiva (`probeSerialActive`), garantendo la risoluzione affidabile del seriale per il payload 4G.
- **Compatibilità Avvio Vitya Mod:** Integrato il rilevamento e l'avvio diretto di varianti moddate di DJI Fly (`dji.go.v6`).

## 1.5.87 — 2026-09-11

- **Compatibilità Mod Vitya (`dji.go.v6`):** Aggiunta la policy di mutua esclusione `AutoFccPackagePolicy` che rileva l'esecuzione di DJI Fly moddata (Vitya, `dji.go.v6`) e mette automaticamente in pausa l'Auto FCC per prevenire conflitti seriali sul radiocomando, riattivandosi all'apertura di DJI Fly stock (`dji.go.v5`).
- **Risoluzione Dinamica Parametri (GPS & LED):** Introdotti `ParameterAddress` e `ParameterHash` per risolvere dinamicamente i nomi dei parametri firmware (inclusi i nomi abbreviati `forearm_led_ctrl` e `gps_enable` delle serie più recenti come Lito X1) con ricalcolo e riscrittura CRC del profilo LED tramite `LedProfileHash`.
- **Reset Immediato al Cambio Modello:** Reset immediato della cache parametri e dello stato verificato appena viene rilevato il cambio di modello drone sullo schermo (`confirmedModelSwap`), prevenendo l'invio di indirizzi obsoleti al nuovo velivolo.
- **Validazione Rigorosa 4G Fail-Closed:** Aggiunti controlli di integrità strict in `Profiles.kt` per garantire l'invio esclusivo del frame mirato `0x51:0x1A`, bloccando categoricamente qualsiasi vecchio sweep a 128 frame.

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
