package com.jishnupg.agenticcamera.ui

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.jishnupg.agenticcamera.agent.AgentSettings
import com.jishnupg.agenticcamera.agent.AiAgentAnalyzer
import com.jishnupg.agenticcamera.camera.CameraCapabilityProbe
import com.jishnupg.agenticcamera.camera.ProCameraController
import com.jishnupg.agenticcamera.processing.BurstProcessWorker
import com.jishnupg.agenticcamera.processing.EnhancerEngine
import com.jishnupg.agenticcamera.processing.LightCraftAutoGrader
import com.jishnupg.agenticcamera.processing.LiteRtBenchmark
import com.jishnupg.agenticcamera.processing.LocalToneMapper
import com.jishnupg.agenticcamera.processing.ZoomSuperResEngine
import com.jishnupg.agenticcamera.util.AgentPerf
import com.jishnupg.agenticcamera.util.ThermalGuard
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var activeController by remember { mutableStateOf<ProCameraController?>(null) }
    var currentZoom by remember { mutableStateOf(1f) }
    var lastSavedUri by remember { mutableStateOf<Uri?>(null) }
    var agentEnabled by remember { mutableStateOf(true) }
    var settings by remember { mutableStateOf(AgentSettings()) }
    var showSettings by remember { mutableStateOf(false) }

    var telemetryText by remember { mutableStateOf("AI Agent: Initializing...") }
    var statusText by remember { mutableStateOf("Ready • Step 6 End-to-End Pipeline") }
    var beforeBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var afterBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showPreview by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdown() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    var controllerRef: ProCameraController? = null

                    val previewBuilder = Preview.Builder()
                    Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(
                        object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(
                                session: android.hardware.camera2.CameraCaptureSession,
                                request: android.hardware.camera2.CaptureRequest,
                                result: android.hardware.camera2.TotalCaptureResult
                            ) {
                                controllerRef?.updateFromCaptureResult(result)
                            }
                        }
                    )
                    val preview = previewBuilder.build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(96)
                        .build()
                    imageCapture = capture

                    val analysisRes = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisRes)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    cameraProvider.unbindAll()
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture,
                        analysis
                    )
                    activeCamera = camera

                    val controller = ProCameraController(camera)
                    controllerRef = controller
                    activeController = controller

                    analysis.setAnalyzer(
                        analysisExecutor,
                        AiAgentAnalyzer(180L) { m ->
                            val ev = if (agentEnabled) {
                                controller.stepAgent(m, useNewRules = settings.useNewAgent)
                            } else {
                                controller.actualEvIndex
                            }
                            val action = if (agentEnabled) controller.lastAction else "OFF"
                            val iso = controller.actualIso
                            val text = String.format(
                                Locale.US,
                                "%s | ISO:%d | Luma:%.0f | Clip:%.1f%% | EV:%+d | %s",
                                m.scene.label,
                                iso,
                                m.meanBrightness,
                                m.clippedWhitesPct,
                                ev,
                                action
                            )
                            mainExecutor.execute { telemetryText = text }
                        }
                    )

                    val scaleDetector = ScaleGestureDetector(
                        ctx,
                        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(detector: ScaleGestureDetector): Boolean {
                                val zoomState = camera.cameraInfo.zoomState.value ?: return false
                                val nextRatio = (zoomState.zoomRatio * detector.scaleFactor)
                                    .coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
                                camera.cameraControl.setZoomRatio(nextRatio)
                                currentZoom = nextRatio
                                return true
                            }
                        }
                    )

                    previewView.setOnTouchListener { _, event ->
                        scaleDetector.onTouchEvent(event)
                        if (event.action == MotionEvent.ACTION_UP && !scaleDetector.isInProgress) {
                            controller.pauseForUserAction(2000L)
                            val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                            val action = FocusMeteringAction.Builder(point).build()
                            camera.cameraControl.startFocusAndMetering(action)
                        }
                        true
                    }
                }, mainExecutor)

                previewView
            }
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = telemetryText,
                color = Color.Green,
                fontSize = 11.sp,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { agentEnabled = !agentEnabled }) {
                    Text(if (agentEnabled) "AI: ON" else "AI: OFF", fontSize = 12.sp)
                }
                Button(onClick = {
                    statusText = "Probing Camera2 + LiteRT GPU..."
                    analysisExecutor.execute {
                        val cap = CameraCapabilityProbe.probeBackCamera(context)
                        val res = LiteRtBenchmark.run(context)
                        mainExecutor.execute {
                            statusText = "${cap.summary}\n${res.message}"
                        }
                    }
                }) {
                    Text("Probe", fontSize = 12.sp)
                }
                Button(onClick = { showSettings = !showSettings }) {
                    Text("Toggles", fontSize = 12.sp)
                }
            }
        }

        if (showSettings) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 126.dp, start = 20.dp, end = 20.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ToggleRow("New Agent Rules", settings.useNewAgent) {
                    settings = settings.copy(useNewAgent = it)
                }
                ToggleRow("Local Tone Map", settings.useLocalToneMap) {
                    settings = settings.copy(useLocalToneMap = it)
                }
                ToggleRow("Zoom Super-Res", settings.useZoomSuperRes) {
                    settings = settings.copy(useZoomSuperRes = it)
                }
                ToggleRow("Keep Original", settings.keepOriginal) {
                    settings = settings.copy(keepOriginal = it)
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 212.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(1f, 2f, 4f, 6f).forEach { z ->
                val selected = kotlin.math.abs(currentZoom - z) < 0.2f
                Text(
                    text = "${z.toInt()}x",
                    color = if (selected) Color.Black else Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) Color.Yellow else Color.Black.copy(alpha = 0.65f))
                        .clickable {
                            val cam = activeCamera ?: return@clickable
                            val state = cam.cameraInfo.zoomState.value ?: return@clickable
                            val clamped = z.coerceIn(state.minZoomRatio, state.maxZoomRatio)
                            cam.cameraControl.setZoomRatio(clamped)
                            currentZoom = clamped
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Text(
            text = statusText,
            color = Color.Yellow,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 148.dp, start = 16.dp, end = 16.dp)
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )

        if (lastSavedUri != null) {
            Button(
                onClick = {
                    val uri = lastSavedUri ?: return@Button
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(share, "Open / Edit in LightCraft"))
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 60.dp)
            ) {
                Text("Edit")
            }
        }

        if (afterBitmap != null) {
            Button(
                onClick = { showPreview = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 60.dp)
            ) {
                Text("Compare")
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 48.dp)
                .size(76.dp)
                .clip(CircleShape)
                .border(4.dp, Color.White, CircleShape)
                .padding(6.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable {
                    val capture = imageCapture ?: return@clickable
                    val thermalPolicy = ThermalGuard.currentPolicy(context, 4)
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                        .format(System.currentTimeMillis())
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "ORIG_$stamp")
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AgenticCamera")
                    }
                    val options = ImageCapture.OutputFileOptions.Builder(
                        context.contentResolver,
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                    ).build()

                    val tCaptureStart = System.currentTimeMillis()
                    statusText = "Capturing (${thermalPolicy.statusLabel})..."
                    capture.takePicture(
                        options,
                        mainExecutor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                val captureMs = System.currentTimeMillis() - tCaptureStart
                                AgentPerf.logStage(context, "Capture", captureMs, "zoom=${currentZoom}x")
                                val uri = output.savedUri ?: return

                                analysisExecutor.execute {
                                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                                    val originalBmp = context.contentResolver.openInputStream(uri)?.use {
                                        BitmapFactory.decodeStream(it, null, opts)
                                    } ?: return@execute

                                    var workBmp = originalBmp
                                    var toneMs = 0L
                                    if (settings.useLocalToneMap) {
                                        val t0 = System.currentTimeMillis()
                                        workBmp = LocalToneMapper.applyToBitmap(workBmp, settings.shadowLiftStrength)
                                        toneMs = System.currentTimeMillis() - t0
                                        AgentPerf.logStage(context, "LocalToneMap", toneMs)
                                    }

                                    var zoomLabel = "1x"
                                    var zoomMs = 0L
                                    if (settings.useZoomSuperRes && currentZoom > 1.05f) {
                                        val t0 = System.currentTimeMillis()
                                        val zr = ZoomSuperResEngine.cropAndEnhance(workBmp, currentZoom)
                                        if (workBmp !== originalBmp && zr.bitmap !== workBmp) workBmp.recycle()
                                        workBmp = zr.bitmap
                                        zoomLabel = zr.label
                                        zoomMs = System.currentTimeMillis() - t0
                                        AgentPerf.logStage(context, "ZoomSR", zoomMs, zoomLabel)
                                    }

                                    val tGrade = System.currentTimeMillis()
                                    val recipe = LightCraftAutoGrader.analyze(workBmp, currentZoom)
                                    val gradeMs = System.currentTimeMillis() - tGrade
                                    AgentPerf.logStage(context, "AutoGrade", gradeMs)

                                    val enhanced = EnhancerEngine.enhanceIfModelPresent(context, workBmp)
                                    val finalBmp = enhanced.bitmap

                                    // Archive processed output via WorkManager
                                    val cacheFile = File(context.cacheDir, "proc_$stamp.jpg")
                                    FileOutputStream(cacheFile).use { out ->
                                        finalBmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                    }
                                    BurstProcessWorker.enqueue(context, cacheFile)

                                    val totalMs = captureMs + toneMs + zoomMs + gradeMs
                                    val isoRead = activeController?.actualIso ?: 0
                                    mainExecutor.execute {
                                        lastSavedUri = uri
                                        beforeBitmap = originalBmp
                                        afterBitmap = finalBmp
                                        statusText = "${finalBmp.width}x${finalBmp.height} | cap=${captureMs}ms tone=${toneMs}ms zoom=${zoomMs}ms | ISO=$isoRead | $zoomLabel\n${recipe.toSummary()}"
                                    }
                                }
                            }

                            override fun onError(exc: ImageCaptureException) {
                                statusText = "Capture error: ${exc.message}"
                            }
                        }
                    )
                }
        )

        if (showPreview) {
            BeforeAfterOverlay(
                beforeBitmap = beforeBitmap,
                afterBitmap = afterBitmap,
                onDismiss = { showPreview = false }
            )
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = Color.White, fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
