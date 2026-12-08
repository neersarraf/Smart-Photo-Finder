package com.example.presentation.screens

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Face
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.permissions.PermissionSnapshot

private enum class CameraLookupMode {
    FACE,
    DOCUMENT
}

@Composable
fun CameraSearchScreen(
    permissions: PermissionSnapshot,
    isBusy: Boolean,
    onRefreshPermissions: () -> Unit,
    onFindFace: (Bitmap, (Boolean) -> Unit) -> Unit,
    onFindDocument: (Bitmap, (Boolean) -> Unit) -> Unit,
    onMatchesFound: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var mode by remember { mutableStateOf(CameraLookupMode.FACE) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    if (!permissions.hasCamera) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Filled.CameraAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text("Camera Permission Needed", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Grant Camera access to scan a live face or paper document and match it offline against your indexed gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("camera_grant_permission_button")
                    ) {
                        Text("Grant Camera")
                    }
                    androidx.compose.material3.OutlinedButton(onClick = onBack) {
                        Text("Back")
                    }
                }
            }
        }
        return
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner, useFrontCamera) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        providerFuture.addListener({
            try {
                val cameraProvider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val selector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                cameraError = null
            } catch (t: Throwable) {
                cameraError = "Camera preview unavailable on this device: ${t.message}"
            }
        }, executor)

        onDispose {
            try {
                providerFuture.get().unbindAll()
            } catch (_: Throwable) {
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Targeting Reticle Frame
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = if (mode == CameraLookupMode.FACE) 240.dp else 290.dp, height = if (mode == CameraLookupMode.FACE) 280.dp else 360.dp)
                .border(
                    width = 2.dp,
                    color = if (mode == CameraLookupMode.FACE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    shape = RoundedCornerShape(24.dp)
                )
        )

        // Top Bar with Back & Camera Flip
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("camera_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
            }
            Text(
                text = "Offline Visual Lookup",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            IconButton(
                onClick = { useFrontCamera = !useFrontCamera },
                modifier = Modifier.testTag("camera_flip_button")
            ) {
                Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
            }
        }

        // Bottom Mode Switch + Shutter
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            cameraError?.let { err ->
                Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == CameraLookupMode.FACE,
                    onClick = { mode = CameraLookupMode.FACE },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("camera_mode_face_button")
                ) {
                    Text(stringResource(R.string.camera_mode_face))
                }
                SegmentedButton(
                    selected = mode == CameraLookupMode.DOCUMENT,
                    onClick = { mode = CameraLookupMode.DOCUMENT },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("camera_mode_doc_button")
                ) {
                    Text(stringResource(R.string.camera_mode_document))
                }
            }

            Text(
                text = if (mode == CameraLookupMode.FACE) {
                    "Center a face to extract a 192-D embedding and rank matching photos"
                } else {
                    "Frame a printed or handwritten paper to extract OCR keywords & query FTS5"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f)
            )

            Surface(
                shape = CircleShape,
                color = if (mode == CameraLookupMode.FACE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                border = BorderStroke(4.dp, Color.White),
                onClick = {
                    if (isBusy) return@Surface
                    val executor = ContextCompat.getMainExecutor(context)
                    imageCapture.takePicture(
                        executor,
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val bmp = imageProxyToUprightBitmap(image)
                                image.close()
                                if (bmp != null) {
                                    if (mode == CameraLookupMode.FACE) {
                                        onFindFace(bmp) { matched ->
                                            bmp.recycle()
                                            if (matched) onMatchesFound()
                                        }
                                    } else {
                                        onFindDocument(bmp) { matched ->
                                            bmp.recycle()
                                            if (matched) onMatchesFound()
                                        }
                                    }
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                cameraError = "Capture failed: ${exception.message}"
                            }
                        }
                    )
                },
                modifier = Modifier
                    .size(74.dp)
                    .testTag("camera_capture_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = "Capture reference image",
                            tint = Color.Black,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun imageProxyToUprightBitmap(proxy: ImageProxy): Bitmap? {
    return try {
        val raw = proxy.toBitmap()
        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation == 0) {
            raw
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw) raw.recycle()
            rotated
        }
    } catch (_: Throwable) {
        null
    }
}
