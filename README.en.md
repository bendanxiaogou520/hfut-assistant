<div align="center">

<img src="./assets/logo.svg" alt="HFUT Assistant Logo" width="96" height="96" />

# HFUT Assistant

**Lightweight Read-Only Campus Companion Android App for Hefei University of Technology**

Apple iOS HIG Aesthetic · ~552 KB R8-Shrunk APK · Direct Local Connection

<p>
  <a href="./README.md">简体中文</a> · <strong>English</strong>
</p>

<p>
  <a href="https://github.com/bendanxiaogou520/hfut-assistant/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bendanxiaogou520/hfut-assistant/ci.yml?branch=main&style=flat-square&label=CI" alt="CI" /></a>
  <a href="https://github.com/bendanxiaogou520/hfut-assistant/releases/latest"><img src="https://img.shields.io/github/v/release/bendanxiaogou520/hfut-assistant?style=flat-square&color=007AFF&label=Release" alt="Release" /></a>
  <a href="./LICENSE"><img src="https://img.shields.io/github/license/bendanxiaogou520/hfut-assistant?style=flat-square&color=34C759" alt="License" /></a>
  <img src="https://img.shields.io/badge/APK-~552%20KB-5856D6?style=flat-square" alt="APK Size" />
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
</p>

</div>

---

## Key Features

| Module | Highlights |
| :--- | :--- |
| **Timetable, Widget & Calendar** | Auto-detects current semester & week with swipe navigation and custom schedule editing; includes a **4×2 "Today's Schedule" home widget**, one-tap Android Calendar sync with deduplication & reminders, and a read-only `HubContentProvider` |
| **Real-Time Empty Classrooms** | Connects directly to HFUT mobile academic endpoints (`jwglapp.hfut.edu.cn`) by reusing the authenticated session; supports 7-day queries across Feicuihu, Tunxilu, and Xuancheng campuses with free-only filtering and daily occupancy breakdowns |
| **Grades, GPA Simulator & Exams** | Calculates weighted GPA and earned credits with per-semester breakdown; interactive **GPA Simulator** previews live GPA changes when adding or adjusting courses; exam countdown cards |
| **Campus Card & Dorm Electricity** | Supports secure keypad login, light/dark metallic card view, transaction search, monthly bar charts, Apple Health-style spending insights, and dorm electricity tracking with estimated days remaining & low-balance alerts |
| **Profile & On-Device Vault** | View academic profile details and store campus credentials locally (masked by default, tap to copy, never leaves the device) |
| **Appearance & Dual-Track Updates** | Default light Apple iOS HIG interface with explicit Light/Dark toggle (independent of system theme); supports instant web hot-updates and signed APK upgrades |

---

## Architecture

```mermaid
flowchart LR
  UI["web/index.html<br/>Single-File Apple HIG UI"] <--> Bridge["MainActivity.java<br/>Zero-Dependency WebView Shell"]
  Bridge --> Local["SharedPreferences<br/>Local Cache & Vault"]
  Bridge --> Widget["TodayScheduleWidget<br/>4x2 Widget & Calendar Sync"]
  Bridge -. "Direct HTTPS Only (Strictly Read-Only)" .-> Campus["HFUT Official Services<br/>Academic / Mobile / CAS / Portal / Card"]
```

---

## Privacy & Security

- **Strictly Read-Only**: No course enrollment/dropping, teaching evaluation submission, top-up, or card-loss write operations.
- **Direct Local Connections**: All network requests go directly from your device to official HFUT endpoints (`jxglstu.hfut.edu.cn`, `jwglapp.hfut.edu.cn`, `cas.hfut.edu.cn`, `one.hfut.edu.cn`). Credentials and caches stay strictly in local `SharedPreferences` with zero third-party relay servers.

---

## Download & Install

Grab the latest signed `.apk` from the **[Releases](https://github.com/bendanxiaogou520/hfut-assistant/releases)** page (requires Android 8.0 / API 26 or higher).

---

## Build Locally

Built as a lean single-WebView Android shell (`MainActivity.java` with zero third-party networking libraries) plus a single-file frontend (`web/index.html`). Requires JDK 17 and Gradle 8.7+:

```bash
git clone https://github.com/bendanxiaogou520/hfut-assistant.git
cd hfut-assistant

# Build Release APK (automatically falls back to debug signing when keystore.properties is absent)
gradle assembleRelease --no-daemon
```

The output APK is located at `app/build/outputs/apk/release/app-release.apk`. See [CONTRIBUTING.md](./CONTRIBUTING.md) for contribution guidelines.

---

## Acknowledgements & License

- Thanks to **[Chiu-xaH/HFUT-Schedule](https://github.com/Chiu-xaH/HFUT-Schedule)** for the public `HfutApi.md` documentation and read-only endpoint references.
- Licensed under the **[Apache License 2.0](./LICENSE)** for educational and non-commercial read-only campus use.
