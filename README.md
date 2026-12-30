# SnapXtoolsApk — Android Photo Cleanup & Smart Albums

Native **Kotlin + Jetpack Compose** Android companion to [SnapXtools](https://github.com/ravikanthv30/SnapXtools) — **100% on-device** duplicate/burst cleanup (**SnapSweep**) and trip/outing/event album organization (**SnapSort**).

- **Zero cloud uploads:** All image analysis, face detection, and clustering run locally via ONNX Runtime.
- **Persistent Room/SQLite cache:** Incremental scans only process new/modified photos; externally deleted photos are pruned automatically.
- **Periodic background scans (`WorkManager`):** Configurable Manual / Daily / Weekly (charging-only default). Never auto-deletes or auto-moves anything.
- **Safe actions only:** Android 11+ **Recycle Bin** (`MediaStore.createTrashRequest()`) and in-place moves inside `DCIM/Camera/<AlbumName>/` (`MediaStore.createWriteRequest()`), plus optional **Copy Separate Albums** (`Pictures/Albums/<AlbumName>/`).

---

## Direct APK Install (No Coding Required)

1. Download **`SnapXtools-v0.1.0.apk`** from the [Releases](https://github.com/ravikanthv30/SnapXtoolsApk/releases) page.
2. On your Android phone (**Android 8.0+ / API 26+**, **Android 11+** recommended for Trash & in-place move, `arm64-v8a` or `x86_64`), open the downloaded APK and allow **Install unknown apps** if prompted.
3. Open **SnapXtools** once so Android creates its app storage folder.
4. Add the **5 open-source ONNX models (~186 MB total)** into:
   ```text
   Internal storage/Android/data/com.snapxtools.apk/files/models/
   ```
   | File | Source |
   | --- | --- |
   | `vision_model_quantized.onnx` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/vision_model_quantized.onnx |
   | `text_model_quantized.onnx` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/text_model_quantized.onnx |
   | `tokenizer.json` | https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/tokenizer.json |
   | `face_detection_yunet_2023mar.onnx` | https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx |
   | `face_recognition_sface_2021dec.onnx` | https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx |

   Or push them quickly over USB with `adb`:
   ```powershell
   adb shell mkdir -p /storage/emulated/0/Android/data/com.snapxtools.apk/files/models
   adb push path\to\models\. /storage/emulated/0/Android/data/com.snapxtools.apk/files/models/
   ```
   *(Tip: if you use the PC tool [SnapXtools](https://github.com/ravikanthv30/SnapXtools), push its `models/` folder directly!)*

5. Reopen **SnapXtools** — confirm the Home screen shows **`Models 5/5`**.
6. Tap **Grant Perms** and allow **Photos and videos** + **Notifications**.
7. *(Samsung / One UI tip)* Set `Settings → Apps → SnapXtools → Battery → Unrestricted` for reliable scheduled weekly scans.

> **Note:** On **v0.1.0**, the attached APK is a **debug-signed installable build** tested on both Android Emulator (`x86_64`) and **Samsung S23 Ultra** (`arm64-v8a`). Always uninstall older builds only if you switch signing keys later.

---

## Features

### SnapSweep (Duplicate, Burst & Blur Cleanup)
- Exact SHA-256 + 3-tier EXIF/Time/GPS + CLIP scene & SFace identity clustering with anti-chaining.
- Portrait-safe **Keeper** ranking (eye-band Tenengrad sharpness, bokeh protection, 5-pt head pose, edge-crop, resolution, centering).
- **Multi-face logic:** Protects 1 keeper per distinct people count unless blurry (`Blurry Alt Count`). On 5+ face photos, distinguishes true **Group Shots** (`Group OK` / `Head Down` across all prominent faces) from candid **Crowd Shots** (`Focused (N)` ignores background strangers).
- **Dynamic Unique Review chips** generated strictly from the tags found in each run, with `Select All` bulk delete.
- **Full-screen compare viewer** — tap any thumbnail to swipe, double-tap/pinch to zoom 4×, inspect badges, and toggle Keep / Trash.
- Compact stats dashboard (`Processed`, `In Groups`, `Can Save`, `Already Saved`).

### SnapSort (Smart Albums)
- Reuses SnapSweep's Room cache instantly (skips face detection).
- Auto-detects Home, skips casual daily home photos, and groups **Trips**, **Local Outings**, and **Events** with tight same-day time gap (`3h`) & GPS centroid drift guards.
- **Min photos per album** sensitivity chips (`2+` to `10+`), **`Skip Album`** button, editable folder names, **`Save Place`** (offline custom spot memory with auto suffix stripping), and **searchable bottom-sheet album picker**.
- **Optional Settings → Online venue / POI lookup (OSM)** (off by default; sends only album centroid lat/lon, zero photo data) for venue names like `Home_Depot_Event_Jan_2025`.
- **Storage mode in Settings:** **Move in Place** (`DCIM/Camera/<AlbumName>/`, zero extra space) or **Copy Separate Albums** (`Pictures/Albums/<AlbumName>/`).
- Persistent post-sort queue + 3-row camera-roll stats (`Camera Roll`, `Pending Queue`, `MOVED TO ALBUMS`, `Albums Done`, `Active Albums`, `Skipped`).

---

## Build From Source
1. Install **Android Studio** (tested with Android Studio 2026.2.3, JDK 25, AGP `9.1.1`, Gradle `9.1.0`, KSP `2.3.6`, SDK API `37`).
2. Clone this repo and open it in Android Studio.
3. Click **Sync Project with Gradle Files** → select your device or emulator → **Run ▶**.

See [docs/SnapXtoolsApk_design.md](docs/SnapXtoolsApk_design.md) for architecture and implementation details.

## License
MIT — see [LICENSE](LICENSE).
