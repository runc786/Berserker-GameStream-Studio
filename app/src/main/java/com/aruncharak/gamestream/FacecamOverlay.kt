package com.aruncharak.gamestream

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class TrackedFace(
    val centerX: Float,   // Normalized 0..1 relative to overlay width
    val centerY: Float,   // Normalized 0..1 relative to overlay height
    val widthRatio: Float,// Face width / frame width
    val heightRatio: Float,// Face height / frame height
    val rollAngle: Float  // Head tilt in degrees
)

@Composable
fun FacecamOverlay(
    useFrontCamera: Boolean,
    maskBitmap: Bitmap?,
    calibrateTrigger: Int = 0,
    onCalibrationResult: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var trackedFace by remember { mutableStateOf<TrackedFace?>(null) }
    var calibratedScaleFactor by remember { mutableFloatStateOf(1.15f) }
    var calibratedOffsetY by remember { mutableFloatStateOf(-0.02f) }
    var isCalibrated by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    val faceDetector = remember {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    // Manual calibration triggered by user before going live
    LaunchedEffect(calibrateTrigger) {
        if (calibrateTrigger > 0) {
            val face = trackedFace
            if (face != null) {
                // Slightly oversize mask relative to detected face width so it covers cleanly
                calibratedScaleFactor = (1.18f).coerceIn(0.95f, 1.45f)
                calibratedOffsetY = -0.03f
                isCalibrated = true
                onCalibrationResult?.invoke("Face locked & calibrated!")
            } else {
                isCalibrated = false
                onCalibrationResult?.invoke("No face detected — look at the camera and try again")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            faceDetector.close()
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .size(width = 140.dp, height = 180.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(
                width = 2.dp,
                color = if (trackedFace != null && isCalibrated) Color(0xFF4CAF50)
                else if (trackedFace != null) Color(0xFF00E5FF)
                else Color(0xFFFFB74D),
                shape = RoundedCornerShape(14.dp)
            )
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            },
            update = { previewView ->
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        processFrameForFace(
                            imageProxy = imageProxy,
                            detector = faceDetector,
                            isFrontCamera = useFrontCamera
                        ) { detected ->
                            if (detected != null) {
                                val prev = trackedFace
                                trackedFace = if (prev == null) {
                                    detected
                                } else {
                                    // Smooth out frame-to-frame jitter
                                    val s = 0.45f
                                    TrackedFace(
                                        centerX = prev.centerX + (detected.centerX - prev.centerX) * s,
                                        centerY = prev.centerY + (detected.centerY - prev.centerY) * s,
                                        widthRatio = prev.widthRatio + (detected.widthRatio - prev.widthRatio) * s,
                                        heightRatio = prev.heightRatio + (detected.heightRatio - prev.heightRatio) * s,
                                        rollAngle = prev.rollAngle + (detected.rollAngle - prev.rollAngle) * s
                                    )
                                }
                            } else {
                                trackedFace = null
                            }
                        }
                    }

                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            imageAnalysis
                        )
                    } catch (_: Exception) {
                    }
                }, ContextCompat.getMainExecutor(context))
            }
        )

        // Draw tracked cartoon mask directly onto the detected face coordinates
        val face = trackedFace
        if (maskBitmap != null && face != null) {
            val imageBitmap = remember(maskBitmap) { maskBitmap.asImageBitmap() }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val drawW = size.width * face.widthRatio * calibratedScaleFactor
                val drawH = size.height * face.heightRatio * calibratedScaleFactor
                val cx = size.width * face.centerX
                val cy = size.height * (face.centerY + calibratedOffsetY)

                withTransform({
                    rotate(degrees = face.rollAngle, pivot = Offset(cx, cy))
                }) {
                    drawImage(
                        image = imageBitmap,
                        dstOffset = IntOffset(
                            (cx - drawW / 2f).roundToInt(),
                            (cy - drawH / 2f).roundToInt()
                        ),
                        dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                    )
                }
            }
        }

        // Small status badge inside facecam corner
        val badgeText = when {
            trackedFace != null && isCalibrated -> "LOCKED"
            trackedFace != null -> "TRACKING"
            else -> "NO FACE"
        }
        val badgeColor = when {
            trackedFace != null && isCalibrated -> Color(0xFF4CAF50)
            trackedFace != null -> Color(0xFF00E5FF)
            else -> Color(0xFFFFB74D)
        }
        Text(
            text = badgeText,
            color = badgeColor,
            fontSize = 9.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(Color(0x99000000), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@SuppressLint("UnsafeOptInUsageError")
private fun processFrameForFace(
    imageProxy: ImageProxy,
    detector: com.google.mlkit.vision.face.FaceDetector,
    isFrontCamera: Boolean,
    onResult: (TrackedFace?) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }

    val rotation = imageProxy.imageInfo.rotationDegrees
    val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

    val frameW = if (rotation == 90 || rotation == 270) imageProxy.height.toFloat() else imageProxy.width.toFloat()
    val frameH = if (rotation == 90 || rotation == 270) imageProxy.width.toFloat() else imageProxy.height.toFloat()

    detector.process(inputImage)
        .addOnSuccessListener { faces ->
            val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            if (primaryFace != null) {
                val box = primaryFace.boundingBox
                var normX = box.centerX() / frameW
                val normY = box.centerY() / frameH
                val wRatio = box.width() / frameW
                val hRatio = box.height() / frameH
                var roll = primaryFace.headEulerAngleZ

                if (isFrontCamera) {
                    normX = 1f - normX
                    roll = -roll
                }

                onResult(
                    TrackedFace(
                        centerX = normX.coerceIn(0f, 1f),
                        centerY = normY.coerceIn(0f, 1f),
                        widthRatio = wRatio.coerceIn(0.15f, 1.2f),
                        heightRatio = hRatio.coerceIn(0.15f, 1.2f),
                        rollAngle = roll
                    )
                )
            } else {
                onResult(null)
            }
        }
        .addOnFailureListener {
            onResult(null)
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}