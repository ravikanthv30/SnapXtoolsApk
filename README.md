# SnapXtoolsApk — Android Photo Cleanup & Smart Albums

Native **Kotlin + Jetpack Compose** Android companion to [SnapXtools](https://github.com/ravikanthv30/SnapXtools).

**SnapXtools** helps clean up and organize your camera roll **100% on-device** — no cloud uploads, no account, and no PC needed:

- **SnapSweep:** Finds duplicate, burst, and blurry photos, highlights the best **Keeper** per group, lets you zoom/swipe compare shots, and safely sends unwanted photos to the Android **Recycle Bin**.
- **SnapSort:** Groups **Trips**, **Local Outings**, and **Events** (skipping everyday home photos) right inside `DCIM/Camera/<AlbumName>/` or as separate copies in `Pictures/Albums/`.
- **Private & Incremental:** Uses local ONNX models and a persistent Room/SQLite cache so future scans only process newly added photos. Scheduled weekly/daily scans never auto-delete or auto-move anything.

---

## Install on Your Android Phone (v0.2.0)

**Requirements:** Android 8.0+ (API 26+) · Android 11+ recommended for OS Recycle Bin & Move in Place · `arm64-v8a` or `x86_64` · ~250 MB free space (app + models).

### Step 1 — Download the APK
Download **`SnapXtools-v0.2.0.apk`** directly on your phone from the latest release:
- **Latest Release:** https://github.com/ravikanthv30/SnapXtoolsApk/releases/tag/v0.2.0
- **Direct APK Link:** https://github.com/ravikanthv30/SnapXtoolsApk/releases/download/v0.2.0/SnapXtools-v0.2.0.apk

### Step 2 — Allow "Install Unknown Apps" & Install
1. Open the downloaded **`SnapXtools-v0.2.0.apk`** from your browser notification or **Files / My Files → Downloads**.
2. When Android prompts *"For your security, your phone isn't allowed to install unknown apps from this source"*, tap **Settings** → turn **Allow from this source** **ON**.
3. Go back and tap **Install**.
4. *(Samsung / One UI tip:)* If installation is blocked, check `Settings → Security and privacy → Auto Blocker` and temporarily toggle it **OFF** while installing.

### Step 3 — Download On-Device AI Models (One-Time, ~186 MB)
1. Open **SnapXtools**.
2. On the Home screen, tap **`Download Models`**. Wait for the progress bar to finish downloading all 5 open-source models into app-private storage.
3. Confirm the Home screen badge shows **`Models 5/5`**.

*(Offline / manual alternative: download the 5 files below to your phone's `Downloads/` folder, then tap **`Import Files`** inside SnapXtools.)*

| File | Source |
| --- | --- |
| `vision_model_quantized.onnx` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/vision_model_quantized.onnx |
| `text_model_quantized.onnx` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/text_model_quantized.onnx |
| `tokenizer.json` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/tokenizer.json |
| `face_detection_yunet_2023mar.onnx` | https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx |
| `face_recognition_sface_2021dec.onnx` | https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx |

### Step 4 — Grant Permissions & Run First Scan
1. Tap **`Grant Perms`** on the Home screen → allow **Photos and videos** and **Notifications**.
2. Confirm the Home screen shows **`Photos OK`** and **`Models 5/5`**.
3. *(Recommended on Samsung / One UI:)* Set `Settings → Apps → SnapXtools → Battery → Unrestricted` so weekly background scans are not paused by battery optimization.
4. Keep your phone plugged in for the first full **SnapSweep → Scan Now** run (progress is saved incrementally in the local cache). After that, **SnapSort** reuses the cache instantly!

> **Upgrading from v0.1.0:** Just download and install `SnapXtools-v0.2.0.apk` right over the existing app — your cached scan results, saved places, and settings are preserved.

---

## Features

### SnapSweep (Duplicate, Burst & Blur Cleanup)
- Exact SHA-256 + 3-tier EXIF/Time/GPS + CLIP scene & SFace face-identity clustering with anti-chaining.
- Portrait-safe **Keeper** ranking (eye-band Tenengrad sharpness, bokeh protection, 5-point head pose, edge-crop, resolution, and centering).
- **Multi-face handling:** Keeps 1 photo per distinct people count unless blurry (`Blurry Alt Count`). For 5+ face photos, distinguishes true **Group Shots** (checks all prominent faces) from candid **Crowd Shots** (focuses on foreground subjects only).
- **Dynamic Unique Review chips** built automatically from the actual tags in each run, with `Select All` bulk delete.
- **Full-screen compare viewer:** Tap any thumbnail to swipe, double-tap/pinch to zoom up to 4×, check badges, and toggle Keep / Trash.
- Compact stats dashboard (`Processed`, `In Groups`, `Can Save`, `Already Saved`).

### SnapSort (Smart Albums)
- Reuses SnapSweep's cached embeddings (skips face detection for speed).
- Auto-detects Home, skips casual daily home photos, and groups **Trips**, **Local Outings**, and **Events** with tight same-day time gap (`3h`) and GPS drift checks.
- **Min photos per album** chips (`2+` to `10+`), **`Skip Album`** button, editable folder names, **`Save Place`** (remembers custom spot names offline), and a **searchable bottom-sheet album picker**.
- **Optional Settings → Online venue / POI lookup (OSM)** (off by default; sends only album centroid lat/lon, zero photo data) for venue names such as `Home_Depot_Event_Jan_2025`.
- **Storage mode in Settings:** **Move in Place** (`DCIM/Camera/<AlbumName>/`, zero extra storage) or **Copy Separate Albums** (`Pictures/Albums/<AlbumName>/`).
- Persistent post-sort queue with 3-row camera-roll stats (`Camera Roll`, `Pending Queue`, `MOVED TO ALBUMS`, `Albums Done`, `Active Albums`, `Skipped`).

---

## Build From Source
1. Install **Android Studio** (tested with Android Studio 2026.2.3, JDK 25, AGP `9.1.1`, Gradle `9.3.1`, KSP `2.3.6`, SDK API `37`).
2. Clone this repo and open it in Android Studio.
3. Click **Sync Project with Gradle Files** → select your phone or emulator → **Run ▶**.

*(To build an installable non-`testOnly` APK from the command line, run `:app:assembleDebug` and use `app/build/outputs/apk/debug/app-debug.apk`.)*

See [docs/SnapXtoolsApk_design.md](docs/SnapXtoolsApk_design.md) for architecture details.

## License
MIT — see [LICENSE](LICENSE).
