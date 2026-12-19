# AgenticCamera — Product Requirements Document (PRD v5)

## 1. Vision & Scope
**AgenticCamera** is a 100% free, offline, on-device computational photography app for Android (**still photography only**). No network access or cloud calls.

* **Primary Test Device:** OnePlus Nord CE 2 Lite 5G (Snapdragon 695 / Adreno 619, `arm64-v8a`)
* **Verified Camera2 Profile (`id=0`):** `LEVEL_3` | `RAW_SENSOR=true` (`4624x3468`, 16 MP) | `JPEG/YUV=3840x2160` (4K) | `ISO=100-1594`

## 2. Implemented Pipeline Modules
1. **Step 1 — Live AI Agent:**
   * `AgentPerf` (`AgenticPerf` logcat tag: timing, RAM, thermal status)
   * `SceneProfile` (`NIGHT_LIGHTS`, `BACKLIT`, `DAYLIGHT`, `INDOOR`, `TEXT_MACRO`)
   * `AgentSettings` (A/B feature toggles for every stage)
   * `AiAgentAnalyzer` (global + center-weighted clipping, shadow mean, scene classification, 5ms tick log)
   * `ProCameraController` (deadband `85..165`, 3-tick hysteresis, night-lights rule, `CaptureResult` readback, handheld shutter limits `1/30s` / `1/60s > 2x`, ISO cap `1200`, `resetToAuto()`)
2. **Step 2 — Post-Processing:**
   * `LocalToneMapper` (separable box-blur gain-map local tone mapping + clipping verification)
   * `NoiseAwareFilter` (ISO-scaled edge-preserving denoise + thresholded unsharp mask)
   * `MultiFrameMerger` + `YuvRingBuffer`
3. **Step 3 — Clean Zoom:**
   * `ZoomSuperResEngine` (post-merge full-res crop, filtered upscale fallback, `60/40` blend for optional LiteRT SR model, digital zoom label)
4. **Step 4 — Neural Enhancement & Thermal Guard:**
   * `EnhancerEngine` (auto-loads `assets/enhancer.tflite` on Adreno 619 GPU delegate; ISP fallback when absent)
   * `ThermalGuard` (bypasses neural preview & caps burst count under `MODERATE` / `SEVERE+`)
5. **Step 5 — UX & LightCraft Workflow:**
   * `LightCraftAutoGrader`, `RawDngCaptureHelper` (16 MP DNG), `BurstProcessWorker`, `BeforeAfterOverlay`, quick zoom chips (`1x/2x/4x/6x`), one-tap `Edit` share intent.

## 3. Third-Party Libraries & Licenses
| Library | Purpose | License |
| :--- | :--- | :--- |
| AndroidX Core / Activity / Compose / Material 3 | UI & lifecycle | Apache-2.0 |
| AndroidX CameraX (`1.4.2`) | Camera2/CameraX pipeline | Apache-2.0 |
| AndroidX WorkManager (`2.10.0`) | Background processing queue | Apache-2.0 |
| Google LiteRT (`1.1.2` + `litert-gpu`) | On-device inference + Adreno 619 GPU | Apache-2.0 |

*(No external `.tflite` weights are bundled yet; any added model must be verified Apache-2.0/MIT/BSD.)*

## 4. Known Hardware Limitations
* Rear camera has **no optical telephoto lens** (`64 MP` binned main + `2 MP` depth + `2 MP` macro). At `6x` digital zoom, the raw crop is only `~0.44 MP` before upscaling.
* Snapdragon 695 hits `THERMAL_STATUS_SEVERE` under charging + continuous camera preview + CPU merges; neural preview and burst counts must respect `ThermalGuard`.
* Camera2 `SENSOR_INFO_SENSITIVITY_RANGE` caps at `ISO 1594` on `id=0`.

## 5. Still Open (Next Verification)
* Drop a licensed FP16 `enhancer.tflite` model (e.g., Zero-DCE++ / SCI) into `app/src/main/assets/`.
* Run and record the 6 acceptance tests (20 fixed scenes A/B under `/docs/benchmarks/`) on OnePlus Nord CE 2 Lite 5G off-charger.
* Integrate ML Kit on-device face/subject detector (optional dependency) for subject-priority metering.
