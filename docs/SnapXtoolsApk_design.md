# SnapXtoolsApk — Android Design Document

> **Version:** v0.1.0 (Initial Public Release — tested on Emulator `x86_64` & Samsung S23 Ultra `arm64-v8a`)
> **Stack:** Kotlin · Jetpack Compose (Material 3) · Room/SQLite `2.8.5` · DataStore · WorkManager `2.10.0` · ONNX Runtime Android `1.20.0` · Coil `2.7.0`
> **Build Toolchain:** AGP `9.1.1` · Gradle `9.1.0` · KSP `2.3.6` · `minSdk 26` · `compileSdk / targetSdk 37`

---

## 1. Architecture Goals

1. **100% On-Device & Offline by Default** — No photos, faces, or GPS coordinates leave the device. (Optional OSM venue POI lookup is off by default and sends only album centroid coordinates.)
2. **Persistent Room/SQLite Cache** — Stores raw little-endian `float32` BLOB embeddings matching the PC tool (`SnapXtools`), keyed by `(uri, size, date_modified_sec)`. Photos deleted externally in Gallery are pruned automatically.
3. **Incremental Background Scans (`WorkManager`)** — Manual / Daily / Weekly (default Weekly while charging & battery not low). Commits incrementally per photo; saves `RunSnapshotEntity` so opening the app displays the last run instantly.
4. **Memory-Safe High-Res Decoding** — Reads original MediaStore/EXIF `(width, height)` for resolution ranking while decoding pixels at working resolution (`<= 1600 px`) via `ImageDecoder` to prevent OOMs on 12/50/200 MP phone cameras.
5. **Mobile ONNX Runtime Tuning** — Sets `interOpNumThreads = 1`, `OptLevel.ALL_OPT`, `session.intra_op.allow_spinning = "0"`, and `session.inter_op.allow_spinning = "0"` to avoid big.LITTLE busy-wait drain and thermal throttling.
6. **Safe Actions Only** — Android 11+ `MediaStore.createTrashRequest()` for OS Recycle Bin + `MediaStore.createWriteRequest()` for in-place `DCIM/Camera/<AlbumName>/` moves (plus optional copy mode to `Pictures/Albums/<AlbumName>/`).

---

## 2. Package Layout

```text
app/src/main/java/com/snapxtools/apk/
├── SnapXtoolsApp.kt              # Room DB, DataStore prefs, notification channel, WorkManager sync
├── MainActivity.kt               # Edge-to-edge dark Compose host
├── data/
│   ├── config/AppConfig.kt       # Loads assets/config.json (shared schema with PC SnapXtools)
│   ├── cache/PhotoCacheDb.kt     # Room entities: photos, faces, run_snapshots
│   ├── metadata/
│   │   ├── MediaScanner.kt       # MediaStore discovery (topLevelOnly option), EXIF, ImageDecoder
│   │   └── ImageOps.kt           # Filename dates, SHA-256, Laplacian/Tenengrad, 5-pt Umeyama align
│   └── prefs/AppPrefs.kt         # Schedule, AlbumActionMode, minAlbumPhotos, OSM toggle, savedPlaces, stats
├── ml/
│   ├── OnnxModelManager.kt       # Checks filesDir/models & externalFilesDir/models; ORT spin=0 options
│   ├── OnnxPipeline.kt           # CLIP Vision, YuNet (+2x2 tile rescue + NMS), SFace 128-d embeddings
│   └── ClipTextEncoder.kt        # Offline tokenizer.json + CLIP Text ONNX encoder
├── domain/
│   ├── Models.kt                 # Domain & Serializable plan models
│   ├── VectorMath.kt             # Little-endian float32 pack/unpack & cosine similarity
│   ├── ClusteringEngine.kt       # Exact SHA-256 + 3-tier EXIF/Time/GPS + anti-chaining + crowd floor
│   ├── RankingEngine.kt          # Bokeh protection, 5-pt head pose, group vs crowd, blurry alt-count
│   ├── AlbumsEngine.kt           # Home exclusion, tight 3h/3km splits, centroid drift, smart venue naming
│   └── SafeActions.kt            # createTrashRequest(), createWriteRequest(), move/copy helpers
├── worker/
│   ├── PeriodicScanWorker.kt     # Incremental SnapSweep worker with live WorkInfo progress
│   └── SnapSortWorker.kt         # Standalone cache-reusing SnapSort worker
└── ui/
    ├── theme/Theme.kt            # Dark Material 3 theme (#0F1115 palette)
    ├── PhotoViewerDialog.kt      # Full-screen swipeable pinch/double-tap zoom compare viewer
    └── SnapXtoolsNavHost.kt      # Home, SnapSweep, SnapSort (bottom-sheet picker), Settings
```

---

## 3. Adaptive Icon & Splash Screen
- Custom **Optical X** multi-layer gunmetal aperture icon across `mipmap-mdpi` → `mipmap-xxxhdpi` (`ic_launcher.png` & circular `ic_launcher_round.png`).
- Adaptive `drawable-nodpi/ic_launcher_bg_img.png` + safe-zone-padded `ic_launcher_fg_img.png` + monochrome vector `res/drawable/ic_launcher_monochrome.xml` for Android 13+ / Samsung One UI themed icons.
- Dark Android 12+ splash screen (`res/values-v31/themes.xml`, `#090D14`).

---

## 4. Roadmap
- [x] **v0.1.0:** Complete working SnapSweep + SnapSort, Room incremental cache, `WorkManager` scheduler, Optical X icon, full-screen zoom compare viewer, dynamic unique review chips, smart venue naming, Move in Place inside `DCIM/Camera/`.
- [x] **v0.2.0:** Added in-app one-tap **Download Models (~186 MB)** with live progress bar + atomic `.part` writes + **Import Files** picker (`OpenMultipleDocuments`) straight into `filesDir/models/` — zero PC/`adb`/`Android/data/` needed.
- [ ] Optional bundled offline GeoNames SQLite database for zero-network city names.
- [ ] Optional NNAPI / QNN execution provider toggle benchmarked on Snapdragon 8 Gen 2.
- [ ] Signed release APK build & ProGuard tuning.
