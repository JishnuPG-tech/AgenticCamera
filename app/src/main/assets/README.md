# On-Device LiteRT Model Assets

Place your quantized FP16/INT8 enhancement model here as:

```
enhancer.tflite
```

Recommended lightweight models for **Snapdragon 695 / Adreno 619**:
* **Denoise:** NAFNet-tiny / DnCNN-light (`256x256x3` or `512x512x3` NHWC RGB, float32/float16)
* **Low-Light Enhance:** Zero-DCE++ (`256x256x3` NHWC RGB, ~75KB)
* **Super-Res:** ESPCN / MobileSR-2x

`EnhancerEngine` automatically detects `enhancer.tflite` and runs it on the **LiteRT GPU Delegate** (with CPU fallback).
