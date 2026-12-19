# Project Progress & Real-Device Benchmarks

## Completed
### 1. Milestone 1 — Clean CameraX 1.4.2 Base (Verified on Device)
* Scaffolded a lean, images-only CameraX  + Jetpack Compose app ( debug APK).
* Implemented runtime camera permission, live , tap-to-focus, pinch-to-zoom, and MediaStore saving to .
* **Status:** Built in usage: agy-cloud [-h] {status,exec,ls,push,pull,clone,sync,snapshot} ...

Antigravity Cloud Bridge (16 vCPU & Google Drive)

positional arguments:
  {status,exec,ls,push,pull,clone,sync,snapshot}
    status              Check cloud status and Google Drive health
    exec                Run command on 16 vCPU cloud
    ls                  List cloud workspace / Google Drive files
    push                Push local file to cloud workspace
    pull                Pull cloud file to local device
    clone               Clone git repo directly into cloud Google Drive
    sync                Force immediate bidirectional Google Drive sync
    snapshot            Create an automated safety snapshot in Google Drive

options:
  -h, --help            show this help message and exit and verified running on **OnePlus Nord CE 2 Lite 5G**.

### 2. Milestone 2 — Live AI Agent Closed-Loop (Verified on Device)
* Built  ( Y-plane sampling every ) computing:
  * Mean brightness ()
  * Clipped whites  ()
  * Crushed blacks  ()
  * Laplacian sharpness score
* Built  using  with highlight-protecting metering, smoothing/hysteresis, and 2-second user-override pause on tap-to-focus.
* **Status:** Verified on **OnePlus Nord CE 2 Lite 5G** (e.g.,  in dark room).

### 3. Phase 0 Spike 1 — 4-Frame Burst Benchmark (Measured on Device)
* Built  using sequential  (in-memory ).
* **Measured Result on Snapdragon 695:**
  * 
* **Decision Gate Outcome:** Sequential  (~550ms/frame) is too slow for handheld multi-frame alignment. Switching burst capture to a fast **YUV ring-buffer /  ** ( target).

---

## Next Steps
1. **Phase 0 Spike 2:** Add LiteRT GPU Delegate ( / ) + thermal status () benchmark on Adreno 619.
2. **Fast Burst Capture:** Implement  YUV ring-buffer /   ( for 4 frames).
3. **Multi-Frame Merge & Tone Mapping:** Tile-based alignment with motion/ghosting rejection + local tone mapping.
4. **Background Queue:** WorkManager pipeline + Before/After gallery toggle.
