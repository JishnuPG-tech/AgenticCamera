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
import androidx.compose.material3.Button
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
import com.jishnupg.agenticcamera.agent.AiAgentAnalyzer
import com.jishnupg.agenticcamera.camera.CameraCapabilityProbe
import com.jishnupg.agenticcamera.camera.ProCameraController
import com.jishnupg.agenticcamera.processing.EnhancerEngine
import com.jishnupg.agenticcamera.processing.LightCraftAutoGrader
import com.jishnupg.agenticcamera.processing.LiteRtBenchmark
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var currentZoom by remember { mutableStateOf(1f) }
    var lastSavedUri by remember { mutableStateOf<Uri?>(null) }
    var agentEnabled by remember { mutableStateOf(true) }
    var telemetryText by remember { mutableStateOf("AI Agent: Initializing...") }
    var statusText by remember { mutableStateOf("Ready • Full-Res Quality Mode") }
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
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    // Full-resolution sensor capture (12-16 MP native, zero zoom pixelation).
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(96)
                        .build()
                    imageCapture = capture

                    // Lightweight 640x480 analysis stream strictly for the live AI Agent HUD.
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
                    analysis.setAnalyzer(
                        analysisExecutor,
                        AiAgentAnalyzer(180L) { m ->
                            val ev = if (agentEnabled) controller.stepAgent(m) else 0
                            val action = if (agentEnabled) controller.lastAction else "OFF"
                            val text = String.format(
                                Locale.US,
                                "Luma: %.0f | Clip: %.1f%% | EV: %+d | %s",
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
                .padding(top = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = telemetryText,
                color = Color.Green,
                fontSize = 12.sp,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { agentEnabled = !agentEnabled }) {
                    Text(if (agentEnabled) "AI Agent: ON" else "AI Agent: OFF")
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
                    Text("Probe")
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 205.dp),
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
                .background(Color.Black.copy(alpha = 0.7f))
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
                    val thermal = LiteRtBenchmark.thermalStatusLabel(context)
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                        .format(System.currentTimeMillis())
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "PRO_$stamp")
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AgenticCamera")
                    }
                    val options = ImageCapture.OutputFileOptions.Builder(
                        context.contentResolver,
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                    ).build()

                    val startMs = System.currentTimeMillis()
                    statusText = "Capturing full-res • Thermal: $thermal..."
                    capture.takePicture(
                        options,
                        mainExecutor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                val elapsedMs = System.currentTimeMillis() - startMs
                                val uri = output.savedUri
                                if (uri != null) {
                                    analysisExecutor.execute {
                                        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                        val previewBmp = context.contentResolver.openInputStream(uri)?.use {
                                            BitmapFactory.decodeStream(it, null, opts)
                                        }
                                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                        context.contentResolver.openInputStream(uri)?.use {
                                            BitmapFactory.decodeStream(it, null, bounds)
                                        }
                                        val recipe = previewBmp?.let {
                                            LightCraftAutoGrader.analyze(it, currentZoom)
                                        }
                                        val enhanced = previewBmp?.let {
                                            EnhancerEngine.enhanceIfModelPresent(context, it)
                                        }
                                        mainExecutor.execute {
                                            lastSavedUri = uri
                                            beforeBitmap = previewBmp
                                            afterBitmap = enhanced?.bitmap ?: previewBmp
                                            val recipeText = recipe?.toSummary() ?: ""
                                            statusText = "Saved ${bounds.outWidth}x${bounds.outHeight} in ${elapsedMs}ms | Thermal: $thermal\n$recipeText"
                                        }
                                    }
                                } else {
                                    statusText = "Saved in ${elapsedMs}ms | Thermal: $thermal"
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
