package com.aruncharak.gamestream

import android.annotation.SuppressLint
import android.graphics.Bitmap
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
import kotlin.math.max
import kotlin.math.roundToInt

data class TrackedFace(
    val centerX: Float,
    val centerY: Float,
    val widthRatio: Float,
    val heightRatio: Float,
    val frameAspect: Float,
    val rollAngle: Float
)

@Composable
fun FacecamOverlay(
    useFrontCamera: Boolean,
    maskBitmap: Bitmap?,
    maskScale: Float = 1.25f,
    maskOffsetY: Float = -0.03f,
    calibrateTrigger: Int = 0,
    onCalibrationResult: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var trackedFace by remember { mutableStateOf<TrackedFace?>(null) }
    var lastSeenMs by remember { mutableLongStateOf(0L) }
    var isCalibrated by remember { mutableStateOf(false) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    val faceDetector = remember {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    LaunchedEffect(calibrateTrigger) {
        if (calibrateTrigger > 0) {
            if (trackedFace != null) {
                isCalibrated = true
                onCalibrationResult?.invoke("Face locked & calibrated!")
            } else {
                isCalibrated = false
                onCalibrationResult?.invoke("No face detected — look at the camera and try again")
            }
        }
    }

    // Bind CameraX ONLY when camera lens or PreviewView changes
    LaunchedEffect(useFrontCamera, previewViewRef) {
        val previewView = previewViewRef ?: return@LaunchedEffect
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
                    val now = System.currentTimeMillis()
                    if (detected != null) {
                        lastSeenMs = now
                        val prev = trackedFace
                        trackedFace = if (prev == null) {
                            detected
                        } else {
                            val s = 0.5f
                            TrackedFace(
                                centerX = prev.centerX + (detected.centerX - prev.centerX) * s,
                                centerY = prev.centerY + (detected.centerY - prev.centerY) * s,
                                widthRatio = prev.widthRatio + (detected.widthRatio - prev.widthRatio) * s,
                                heightRatio = prev.heightRatio + (detected.heightRatio - prev.heightRatio) * s,
                                frameAspect = detected.frameAspect,
                                rollAngle = prev.rollAngle + (detected.rollAngle - prev.rollAngle) * s
                            )
                        }
                    } else if (now - lastSeenMs > 450L) {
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
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(context))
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
                color = when {
                    trackedFace != null && isCalibrated -> Color(0xFF4CAF50)
                    trackedFace != null -> Color(0xFF00E5FF)
                    else -> Color(0xFFFFB74D)
                },
                shape = RoundedCornerShape(14.dp)
            )
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewViewRef = this
                }
            }
        )

        val face = trackedFace
        if (maskBitmap != null && face != null) {
            val imageBitmap = remember(maskBitmap) { maskBitmap.asImageBitmap() }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val viewAspect = size.width / size.height
                val scaleX: Float
                val scaleY: Float
                val offsetX: Float
                val offsetY: Float

                if (face.frameAspect > viewAspect) {
                    val displayedW = size.height * face.frameAspect
                    scaleX = displayedW
                    scaleY = size.height
                    offsetX = (size.width - displayedW) / 2f
                    offsetY = 0f
                } else {
                    val displayedH = size.width / face.frameAspect
                    scaleX = size.width
                    scaleY = displayedH
                    offsetX = 0f
                    offsetY = (size.height - displayedH) / 2f
                }

                val cx = offsetX + face.centerX * scaleX
                val cy = offsetY + (face.centerY + maskOffsetY) * scaleY
                val baseSize = max(face.widthRatio * scaleX, face.heightRatio * scaleY) * maskScale

                withTransform({
                    rotate(degrees = face.rollAngle, pivot = Offset(cx, cy))
                }) {
                    drawImage(
                        image = imageBitmap,
                        dstOffset = IntOffset(
                            (cx - baseSize / 2f).roundToInt(),
                            (cy - baseSize / 2f).roundToInt()
                        ),
                        dstSize = IntSize(baseSize.roundToInt(), baseSize.roundToInt())
                    )
                }
            }
        }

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
                        widthRatio = wRatio.coerceIn(0.1f, 1.2f),
                        heightRatio = hRatio.coerceIn(0.1f, 1.2f),
                        frameAspect = frameW / frameH,
                        rollAngle = roll
                    )
                )
            } else {
                onResult(null)
            }
        }
        .addOnFailureListener { onResult(null) }
        .addOnCompleteListener { imageProxy.close() }
}