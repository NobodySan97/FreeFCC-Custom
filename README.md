<div align="center">

# FreeFCC Custom

### Open-source FCC mode utility for DJI smart controllers with a screen

[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue?style=flat-square)](LICENSE)
[![GitHub release](https://img.shields.io/github/v/release/NobodySan97/FreeFCC-Custom?style=flat-square)](https://github.com/NobodySan97/FreeFCC-Custom/releases)
[![Downloads](https://img.shields.io/github/downloads/NobodySan97/FreeFCC-Custom/total?style=flat-square&color=brightgreen)](https://github.com/NobodySan97/FreeFCC-Custom/releases)
[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-ff5e5b?style=flat-square&logo=ko-fi&logoColor=white)](https://ko-fi.com/nobodysan)

</div>

FreeFCC Custom is a fork combining the work of [doesthings/FreeFCC](https://github.com/doesthings/FreeFCC) and [danusha2345/SkylabFCCfree](https://github.com/danusha2345/SkylabFCCfree). It provides FCC/CE region switching, Auto FCC keepalives, diagnostics, experimental 4G activation, GPS/LED controls, and an overlay for DJI RC 2, RC Pro, RC Pro 2, and RC Plus controllers.

> **Disclaimer**
>
> This software is provided for educational and research purposes only. Modifying radio parameters may violate local laws and regulations, and may void your warranty or DJI Care coverage. You are solely responsible for ensuring that your use complies with applicable regulations.
>
> This project is not affiliated with, endorsed by, or sponsored by DJI.

## Features

| Feature | Description |
|---|---|
| **FCC Unlock (`Auto` / `New FW` / `Compact`)** | Discovers firmware component routes (`0xB8` / passive telemetry) over wireless link or TCP and applies the full 21-frame or 5-frame compact FCC profile with automatic TCP fallback. |
| **Restore CE Region** | Stops Auto FCC, clears the active selection, and sends the factory CE reset frame (legacy/compact TCP links). |
| **Auto FCC - Home Point** | Applies the full FCC profile when DJI Fly announces a new Home Point via Android Accessibility, plus a four-frame radio hold every 2 seconds (legacy TCP links). |
| **Auto FCC - Periodic (10 s)** | Send-only keepalive: full FCC profile every 10 seconds plus the four-frame radio hold every 2 seconds; no readback (legacy TCP links). |
| **Honest Verdicts** | Reports `VERIFIED` only when the radio readback confirms an FCC-style region; otherwise reports `SENT` (frames sent, RF mode unverified), `MISMATCH`, or `FAILED`. |
| **FCC Diagnostic** | Queries firmware versions, sends one diagnostic round with per-frame ACK results and active FCC path, and generates a masked, copyable report (also exposed as `diagnostic_report`/`aircraft_firmware` on LAN `/api/status`). |
| **4G Activation & WA341 Session** | Sends the targeted experimental 4G service-mode frame (`0x51:0x1A`) over the `/duss/mb/0x205` stream relay, plus experimental WA341 4G session on/off with CE restore. |
| **4G Link Mode Check** | Read-only probe reporting SDR, transitional, or HYBRID link mode without writing to the radio, with optional live monitoring while open. |
| **GPS & LED Control** | Toggle and verify aircraft auxiliary LEDs and master GPS parameters. |
| **Device Info** | Shows detected aircraft model, controller code, and serial number. |
| **Floating Overlay** | Draggable always-on-top status pill over DJI Fly with quick re-apply controls. |
| **LAN Diagnostic API** | Optional local Wi-Fi HTTP bridge for live diagnostics, DUML inspection, and the last diagnostic report. |
| **In-App Updater** | Stable and Beta update channels with size, SHA-256, and APK ZIP integrity checks. |
| **No Ads or Tracking** | No analytics, ads, or paid activations; fully open source. |

> **Note:** The 120 m CE altitude limit and NFZ restrictions are enforced by DJI Fly and cannot be bypassed with DUML commands alone. They require modifying the app or flashing patched firmware.

> **Firmware warning:** On aircraft firmware **01.00.0900** (Mini 5 Pro, Avata 360) and **01.00.1000** (Mavic 4 Pro) the aircraft can ignore the FCC switch even though every frame is sent and acknowledged. The app then reports frames sent / RF mode unverified. This is an aircraft-side change; an app update alone cannot undo it, and no downgrade is provided. Check **Settings &rarr; Transmission** in DJI Fly and run **FCC Diagnostic** if the graph stays CE.

## Download

| Download | Link |
|---|---|
| **Releases (Stable & Beta APK)** | [GitHub Releases](https://github.com/NobodySan97/FreeFCC-Custom/releases) |
| **Helper Apps Pack (zip)** | [freefcc.pages.dev/downloads/freefcc-helpers.zip](https://freefcc.pages.dev/downloads/freefcc-helpers.zip) |

Beta builds are published as GitHub pre-releases and can be selected from the in-app **Beta** update channel.

## Installation

> **Switching from upstream FreeFCC, another fork, or a pre-v1.5.4 build?** Uninstall the previous app first. Android refuses an in-place update when the signing key differs.

### DJI RC 2 (microSD Card — No PC Required for Sideload)

On the DJI RC 2, the APK **cannot** be installed from internal storage and the microSD card must be formatted in the controller first so Android allows browsing it.

1. Insert the microSD card into the RC 2 and format it in **Settings → Storage**.
2. On a PC/phone, download the latest `FreeFCC-Custom-*.apk` and the Helper Apps pack (`freefcc-helpers.zip`). Extract the zip, copy the FreeFCC Custom APK into the extracted folder, and move that folder onto the microSD card.
3. Put the microSD card back into the RC 2, swipe down from the top of the screen, tap the SD card notification, select **EXPLORE**, and open your folder.
4. Install `01_PackageInstaller` and `02_FileManager` (**Continue → Install → Done**; do not open them yet).
5. **Reboot the controller** so Android registers `01_PackageInstaller`.
6. Open the SD card folder again (**top notification → EXPLORE**) and install `03_ATVLauncher` (tap **Done** for now so you don't lose your place before gestures are set up).
7. Install `04_Edge Gestures` and tap **OPEN**. Grant **all** required permissions and configure it carefully:
   - Grant **Accessibility Service** permission when prompted (**Settings → Accessibility → Edge Gestures → On**).
   - Grant **Display over other apps (Overlay)** permission (**Settings → Apps → Edge Gestures → Display over other apps**) — without Overlay permission the edge trigger bar cannot detect swipes.
   - Set **Battery Optimization** to **Don't optimize / Unrestricted** so the controller does not kill Edge Gestures in the background.
   - Disable the left edge gesture (so it won't interfere with DJI Fly controls), keep only the right edge gesture active, tap **Swipe to the left**, select **Application**, and choose **ATV Launcher**. (Optionally assign a second gesture such as **Swipe up** → **Back** for easier navigation.)
8. **Initialize `ATV Launcher` once before using the swipe:** on DJI RC 2, Android keeps a newly installed app in a stopped/uninitialized state until it is launched directly at least once—if you never open it, the Edge Gestures swipe will not open it. Pull down the notification shade → **Settings → Apps → ATV Launcher → Open** (or reopen `03_ATVLauncher` / **Files** from the SD card notification and tap **Open**), accept any initial prompt, then you can return or swipe from the right edge anytime.
9. Swipe right-to-left from the right edge of the screen to bring up **ATV Launcher**, open **Files**, browse to the folder on your microSD card, and install the **FreeFCC Custom** APK.
10. Launch **FreeFCC Custom** once and grant the requested **Accessibility**, **Overlay**, **Notification**, and **Battery Optimization** exemptions so Auto FCC and the LAN bridge stay alive.

### DJI RC Pro / RC Pro 2 / RC Plus (and Note on DJI RC RM330)

- **DJI RC Pro / RC Pro 2 / RC Plus:** Controllers without the RC 2 microSD flow can install the APK directly via a built-in installer/file manager where firmware allows, or from a PC over USB Debugging (`adb install FreeFCC-Custom-vX.Y.Z.apk`).
- **DJI RC (1st-gen `RM330`):** Not officially supported by FreeFCC or this microSD helper workflow.

> **Troubleshooting install errors:** Errors such as *"This user is not allowed to install apps"* or *"Settings will not open to grant Install unknown apps"* come from controller firmware/device policy rather than the APK itself. Make sure you install via a controller-formatted microSD card with `01_PackageInstaller` + reboot, or use USB/ADB where supported; some controller firmware builds block third-party installers entirely.

## Usage

1. Power on the drone and link it to the controller.
2. Open **FreeFCC Custom** and choose an action:
   - **Enable FCC Mode (`Auto` / `New FW` / `Compact`):** Discovers firmware routes or falls back to the legacy TCP sequence. On legacy links, the selected Auto FCC mode starts automatically (default: periodic 10 s, including the 2 s radio hold); verify in DJI Fly whether the region changed.
   - **Auto FCC - Home Point (recommended):** Applies the full FCC profile whenever DJI Fly sets a new Home Point, and re-sends the radio hold every 2 s. Enable the FreeFCC accessibility service when prompted.
   - **Auto FCC - Periodic 10 s:** Sends the full FCC profile every 10 seconds and the radio hold every 2 s in the background without continuous polling.
   - **Restore CE Region:** Stops Auto FCC first, then sends the factory-default CE frame. Restart the aircraft and controller if DJI Fly still shows FCC.
   - **FCC Diagnostic:** Queries firmware versions and runs one diagnostic round of FCC frames. It does not change the FCC switch, but the frames can change the radio region; paste the masked report into an issue if the region stays CE.
   - **Floating Overlay:** Optional always-on-top pill for live status and quick re-applies over DJI Fly.
3. Tap **Open DJI Fly** to launch the flight app and verify the result.

> **Reading verdicts:** `VERIFIED` means a region readback actually confirmed an FCC-style region (AU, NZ, US, USA, or CA). `SENT` means the frames were written but the region could not be confirmed; it is not proof that FCC mode is active, especially on aircraft firmware `01.00.0900`/`01.00.1000`. `MISMATCH` means a different region was read back. On the localhost proxy `fcc_enabled` is always `null`; verify the result in DJI Fly's transmission graph. The app cannot measure RF power in dBm.

## Checking the Result in DJI Fly

Open **Settings → Transmission** and compare the signal graph:

<table>
<tr>
<td align="center"><b>FCC Mode</b></td>
<td align="center"><b>CE Mode (Stock)</b></td>
</tr>
<tr>
<td><img src=".github/fcc.webp" alt="FCC mode"></td>
<td><img src=".github/ce.webp" alt="CE mode"></td>
</tr>
<tr>
<td align="center">Signal line extends beyond the 1 km mark</td>
<td align="center">Signal line stops around the 1 km mark</td>
</tr>
</table>

## Compatibility

FCC / LED / 4G status below reflects `upstream/main` (`v1.7.5`) reports and fork hardware capabilities. "Not tested" means no report on file, not that it is known to fail.

| Drone | Controller | FCC (2.4/5.8 GHz) | LED | 4G Modem | Notes |
|---|---|---|---|---|---|
| DJI Mini 5 Pro | RC 2 | Not effective on aircraft firmware `01.00.0900` (frames sent, RF mode unverified) | Yes | No cellular option reported | Aircraft-side change on `01.00.0900` |
| DJI Mini 4 Pro | RC 2 | Reported working on older firmware; verify in DJI Fly | Not tested | Cellular Dongle 2 (with mounting kit) | Newer firmware warning may apply |
| DJI Air 3 | RC 2 | Reported working on older firmware; verify in DJI Fly | Not tested | Cellular Dongle 2 (per DJI specs) | Newer firmware warning may apply |
| DJI Air 3S | RC 2 | Reported working on older firmware; verify in DJI Fly | Not tested | Cellular Dongle 2 (per DJI specs) | Newer firmware warning may apply |
| DJI Mavic 4 Pro (`WA341`) | RC 2 / RC Pro 2 | Reported working; warning on `01.00.1000` | Not tested | Cellular Dongle 2 · WA341 experimental session | WA341 on/off switches radio region to CN (`dbg.wlm_link_ctrl`) |
| DJI Mavic 3 Series | RC / RC Pro | Reported working upstream | Not tested | Not tested | Verify in DJI Fly |
| DJI Avata 2 | RC 2 | Reported working; verify in DJI Fly | Not tested | Experimental (`0x51:0x1A` hybrid frames) | Hybrid 4G frames remain experimental |
| DJI Avata 360 | RC 2 | Reported working; warning on `01.00.0900` | Not tested | No cellular option reported | Aircraft-side change on `01.00.0900` |
| DJI Neo / Neo 2 | RC 2 | Reported working; verify in DJI Fly | Not tested | No cellular option reported | Firmware warning may apply |
| DJI Flip | RC 2 | Reported working upstream; verify in DJI Fly | Not tested | No cellular option reported | Verify in DJI Fly |
| DJI Lito X1 | RC 2 | Reported working upstream; verify in DJI Fly | Not tested | No cellular option reported | Verify in DJI Fly |
| DJI Inspire 3 | RC Plus | Reported working upstream | N/A (RM700) | Cellular Dongle 2 | LED control disabled on `rm700` (RC Plus) |
| DJI Matrice 4T | RC Plus 2 | Reported working upstream | Not tested | Cellular Dongle 2 (per DJI specs) | Verify in DJI Fly |
| DJI M30T / Matrice 350 | RC Plus | Reported working upstream; not re-tested by fork | N/A (RM700) | Experimental | LED control disabled on `rm700` (RC Plus) |

"Reported working" reflects upstream or user reports on older aircraft firmware, not a guarantee for every firmware version. The 4G column above distinguishes DJI dongle support from FreeFCC actions: the **WA341 4G Session** controls apply to `WA341` (Mavic 4 Pro) only, while generic `0x51:0x1A` activation and LED controls remain experimental (and LED is unavailable on `rm700` / RC Plus). Requires Android 10+ (`minSdk = 29`; tested upstream on DJI RC 2 `v10.00.0700` and DJI RC Pro 2). Check the transmission graph in DJI Fly after every attempt.

## Support

If FreeFCC Custom is useful to you, you can support ongoing development and hardware testing on Ko-fi:

[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/nobodysan)

## Credits & License

- **Fork maintained by:** [NobodySan97](https://github.com/NobodySan97)
- **Upstream projects:** [doesthings/FreeFCC](https://github.com/doesthings/FreeFCC) (DUML framing, socket routing, Home Point Auto FCC, GPS/LED, LAN API) and [danusha2345/SkylabFCCfree](https://github.com/danusha2345/SkylabFCCfree) (radio region/Wi-Fi band switching, targeted 4G frame, periodic keepalive).
- **DUML protocol reference:** [dji-firmware-tools](https://github.com/o-gs/dji-firmware-tools)
- **License:** [AGPL-3.0](LICENSE)
