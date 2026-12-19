# AgenticCamera — Product Requirements Document (PRD v4)

## 1. Vision & Scope
**AgenticCamera** is a 100% free, offline, on-device computational photography app for Android (**still photography only**). It combines an autonomous closed-loop AI Agent with dual-stream high-resolution capture, LiteRT GPU neural enhancement, and non-destructive LightCraft/Lightroom-compatible auto-grading.

* **Primary Target Device:** OnePlus Nord CE 2 Lite 5G (Snapdragon 695 / Adreno 619, `arm64-v8a`)
* **Verified Camera2 Profile (`id=0`):** `LEVEL_3` | `RAW_SENSOR=true` (`4624x3468`, 16 MP) | `JPEG/YUV=3840x2160` (4K) | `ISO=100-1594`

## 2. Core Requirements
1. **Dual-Stream Camera Pipeline:**
   * Lightweight `ImageAnalysis` (`640x480`) strictly for live AI Agent metering.
   * High-resolution `ImageCapture` (`CAPTURE_MODE_MAXIMIZE_QUALITY`, `jpegQuality=96`) for crisp `2448x3264` (8 MP) captures with zero zoom pixelation.
   * `16 MP RAW_SENSOR` (`4624x3468`) DNG capture path via `DngCreator` for LightCraft/Lightroom development.
2. **Closed-Loop Real-Time AI Agent:**
   * Highlight-protecting EV metering clamped to `[-4, +4]`.
   * Live HUD state labels: `BOOST`, `PROTECT`, `DIM`, `HOLD`, `PAUSED` (2s pause on tap-to-focus).
   * Quick zoom controls (`1x / 2x / 4x / 6x`) with zoom-aware sharpening & noise reduction.
3. **On-Device AI Enhancement (LiteRT GPU Delegate):**
   * Auto-detects `app/src/main/assets/enhancer.tflite` on Adreno 619 (`GPU=true`, `init=20-30ms`).
   * Thermal-aware gating via `PowerManager.currentThermalStatus`.
4. **LightCraft Auto-Grader & Non-Destructive Workflow:**
   * Predicts full LightCraft slider recipe (`exposure`, `contrast`, `highlights`, `shadows`, `whites`, `blacks`, `temperature`, `tint`, `vibrance`, `saturation`, `texture`, `clarity`, `dehaze`, `sharpening`, `noiseReduction`) in `<5ms`.
   * One-tap `Edit` handoff (`ACTION_SEND`) to LightCraft or any external RAW/photo editor.
5. **Background Processing & Verification:**
   * WorkManager (`BurstProcessWorker`) for off-main-thread MediaStore archiving.
   * Fullscreen `BeforeAfterOverlay` comparison viewer.
