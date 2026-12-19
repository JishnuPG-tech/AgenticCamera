package com.jishnupg.agenticcamera.ui

import android.content.ContentValues
import android.provider.MediaStore
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Toast
import androidx.camera.core.*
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
import com.jishnupg.agenticcamera.camera.ProCameraController
import com.jishnupg.agenticcamera.processing.BurstSpike
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var proController by remember { mutableStateOf<ProCameraController?>(null) }
    var agentEnabled by remember { mutableStateOf(true) }
    var telemetryText by remember { mutableStateOf("AI Agent: Initializing...") }
    var statusText by remember { mutableStateOf("Tap shutter for 4-frame Burst Spike") }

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
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    imageCapture = capture

                    val analysis = ImageAnalysis.Builder()
                        .setTargetResolution(Size(160, 120))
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

                    val controller = ProCameraController(camera)
                    proController = controller

                    analysis.setAnalyzer(
                        analysisExecutor,
                        AiAgentAnalyzer(150L) { m ->
                            val ev = if (agentEnabled) controller.stepAgent(m) else 0
                            telemetryText = String.format(
                                Locale.US,
                                "Luma: %.0f | Clip: %.1f%% | Sharp: %.0f | EV: %d",
                                m.meanBrightness,
                                m.clippedWhitesPct,
                                m.sharpnessScore,
                                ev
                            )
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
                }, ContextCompat.getMainExecutor(ctx))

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
            Button(onClick = { agentEnabled = !agentEnabled }) {
                Text(if (agentEnabled) "AI Agent: ON" else "AI Agent: OFF")
            }
        }

        Text(
            text = statusText,
            color = Color.Yellow,
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 140.dp)
                .background(Color.Black.copy(alpha = 0.7f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )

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
                    val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                        .format(System.currentTimeMillis())
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_$name")
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AgenticCamera")
                    }
                    val options = ImageCapture.OutputFileOptions.Builder(
                        context.contentResolver,
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                    ).build()

                    statusText = "Capturing..."
                    capture.takePicture(
                        options,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                statusText = "Saved"
                                statusText = "Running 4-frame burst..."
                                BurstSpike.run(capture, analysisExecutor) { totalMs, gapsMs, info ->
                                    statusText = "Burst: ${totalMs}ms | Gaps: $gapsMs | $info"
                                }
                            }

                            override fun onError(exc: ImageCaptureException) {
                                statusText = "Error: ${exc.message}"
                            }
                        }
                    )
                }
        )
    }
}
