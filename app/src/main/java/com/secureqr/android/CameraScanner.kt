package com.secureqr.android

import android.content.Context
import android.os.SystemClock
import android.util.Size
import android.hardware.display.DisplayManager
import android.view.View
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.secureqr.core.QrSymbol
import com.secureqr.core.LowLightAdvisor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val MAX_FRAME_PIXELS = 4_000_000
private const val SCAN_INTERVAL_MS = 125L

@Composable
internal fun CameraScanner(
    modifier: Modifier,
    onCode: (String) -> Unit,
    onError: () -> Unit,
    controls: ScannerControls,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val codeCallback by rememberUpdatedState(onCode)
    val errorCallback by rememberUpdatedState(onError)
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            contentDescription = context.getString(R.string.camera_preview)
        }
    }

    AndroidView(factory = { view }, modifier = modifier)

    DisposableEffect(view, owner, controls) {
        val active = AtomicBoolean(true)
        val delivered = AtomicBoolean(false)
        val bindingEpoch = AtomicInteger(0)
        val main = ContextCompat.getMainExecutor(context)
        val worker = Executors.newSingleThreadExecutor()
        val resetLightAdvisor = AtomicBoolean(false)
        val lightEpoch = AtomicInteger(0)
        var lightAdvisor = LowLightAdvisor() // Accessed only by the analysis worker.
        var provider: ProcessCameraProvider? = null
        var camera: Camera? = null
        fun canControl(): Boolean {
            val state = camera?.cameraInfo?.cameraState?.value
            return active.get() &&
                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                state != null && state.type == CameraState.Type.OPEN && state.error == null
        }

        val cameraObserver = Observer<CameraState> { state ->
            if (active.get()) {
                controls.ready = canControl() && state.error == null
                if (state.error != null && !delivered.get()) errorCallback()
            }
        }
        val torchObserver = Observer<Int> { state ->
            if (active.get()) controls.torchOn = state == TorchState.ON
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (active.get()) {
                controls.ready = canControl()
                if (event == Lifecycle.Event.ON_START) {
                    resetLightAdvisor.set(true)
                    lightEpoch.incrementAndGet()
                    controls.lowLight = false
                }
                if (event == Lifecycle.Event.ON_STOP) {
                    lightEpoch.incrementAndGet()
                    resetLightAdvisor.set(true)
                    controls.lowLight = false
                    // CameraX closes on stop; also explicitly release any torch request.
                    runCatching { camera?.cameraControl?.enableTorch(false) }
                }
            }
        }
        controls.clear()
        controls.torchAction = { enabled ->
            if (canControl() && controls.hasTorch) {
                runCatching { camera?.cameraControl?.enableTorch(enabled) }
            }
        }
        owner.lifecycle.addObserver(lifecycleObserver)
        var lastAttempt = -SCAN_INTERVAL_MS
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .setResolutionFilter { sizes, _ ->
                        sizes.filter { it.width.toLong() * it.height <= MAX_FRAME_PIXELS }
                    }
                    .build(),
            )
            .build()

        analysis.setAnalyzer(worker) { image ->
            try {
                val now = SystemClock.elapsedRealtime()
                if (active.get() && !delivered.get() && now - lastAttempt >= SCAN_INTERVAL_MS) {
                    lastAttempt = now
                    val frameBinding = bindingEpoch.get()
                    val frameLightEpoch = lightEpoch.get()
                    val frame = decodeFrame(image)
                    if (frame != null) {
                        if (resetLightAdvisor.getAndSet(false)) lightAdvisor = LowLightAdvisor()
                        val lowLight = lightAdvisor.observe(frame.luminanceMean, now, frame.code != null)
                        // An in-flight frame spanning a stop must not seed the next session.
                        if (frameLightEpoch != lightEpoch.get()) resetLightAdvisor.set(true)
                        main.execute {
                            if (active.get() &&
                                frameBinding == bindingEpoch.get() &&
                                frameLightEpoch == lightEpoch.get() &&
                                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                                controls.lowLight != lowLight
                            ) controls.lowLight = lowLight
                        }
                    }
                    val code = frame?.code
                    if (code != null) {
                        main.execute {
                            if (active.get() && frameBinding == bindingEpoch.get() &&
                                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                                delivered.compareAndSet(false, true)
                            ) {
                                codeCallback(code)
                            }
                        }
                    }
                }
            } catch (_: RuntimeException) {
                // A frame can become unreadable as CameraX changes camera state.
            } finally {
                image.close()
            }
        }

        var lastBinding: Triple<Int, Int, Int>? = null
        fun bindVisibleArea() {
            if (!active.get() || view.width <= 0 || view.height <= 0) return
            val ready = provider ?: return
            val viewport = view.viewPort ?: return
            val rotation = view.display?.rotation ?: return
            val next = Triple(view.width, view.height, rotation)
            if (next == lastBinding) return
            try {
                bindingEpoch.incrementAndGet()
                resetLightAdvisor.set(true)
                lightEpoch.incrementAndGet()
                delivered.set(false)
                camera?.cameraInfo?.cameraState?.removeObserver(cameraObserver)
                camera?.cameraInfo?.torchState?.removeObserver(torchObserver)
                runCatching { camera?.cameraControl?.enableTorch(false) }
                controls.clear()
                controls.torchAction = { enabled ->
                    if (canControl() && controls.hasTorch) {
                        runCatching { camera?.cameraControl?.enableTorch(enabled) }
                    }
                }
                ready.unbind(preview, analysis)
                preview.targetRotation = rotation
                analysis.targetRotation = rotation
                val selector = if (ready.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                    else CameraSelector.DEFAULT_FRONT_CAMERA
                preview.setSurfaceProvider(view.surfaceProvider)
                val group = UseCaseGroup.Builder().setViewPort(viewport)
                    .addUseCase(preview).addUseCase(analysis).build()
                val bound = ready.bindToLifecycle(owner, selector, group)
                camera = bound
                lastBinding = next
                controls.hasTorch = bound.cameraInfo.hasFlashUnit()
                bound.cameraInfo.torchState.observe(owner, torchObserver)
                bound.cameraInfo.cameraState.observe(owner, cameraObserver)
            } catch (_: Exception) { if (active.get()) errorCallback() }
        }
        val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right-left != oldRight-oldLeft || bottom-top != oldBottom-oldTop) bindVisibleArea()
        }
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (view.display?.displayId == displayId) view.post { bindVisibleArea() }
            }
        }
        view.addOnLayoutChangeListener(layoutListener)
        displayManager.registerDisplayListener(displayListener, android.os.Handler(android.os.Looper.getMainLooper()))
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (active.get()) {
                try { provider = future.get(); bindVisibleArea() }
                catch (_: Exception) { if (active.get()) errorCallback() }
            }
        }, main)

        onDispose {
            active.set(false)
            bindingEpoch.incrementAndGet()
            view.removeOnLayoutChangeListener(layoutListener)
            displayManager.unregisterDisplayListener(displayListener)
            owner.lifecycle.removeObserver(lifecycleObserver)
            camera?.cameraInfo?.cameraState?.removeObserver(cameraObserver)
            camera?.cameraInfo?.torchState?.removeObserver(torchObserver)
            runCatching { camera?.cameraControl?.enableTorch(false) }
            controls.clear()
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            worker.shutdown()
        }
    }
}

private data class FrameResult(val code: String?, val luminanceMean: Int)

private fun decodeFrame(image: ImageProxy): FrameResult? {
    val crop = image.cropRect
    val width = crop.width()
    val height = crop.height()
    if (width <= 0 || height <= 0 || width.toLong() * height > MAX_FRAME_PIXELS ||
        crop.left < 0 || crop.top < 0 || crop.right > image.width || crop.bottom > image.height
    ) {
        return null
    }
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer.duplicate()
    val base = buffer.position().toLong()
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    if (rowStride <= 0 || pixelStride <= 0) return null
    val last = base + (crop.bottom - 1L) * rowStride + (crop.right - 1L) * pixelStride
    if (last >= buffer.limit()) return null

    val luminance = ByteArray(width * height)
    for (y in 0 until height) {
        val rowStart = (base + (crop.top.toLong() + y) * rowStride +
            crop.left.toLong() * pixelStride).toInt()
        val output = y * width
        if (pixelStride == 1) {
            buffer.position(rowStart)
            buffer.get(luminance, output, width)
        } else {
            for (x in 0 until width) {
                luminance[output + x] = buffer.get(rowStart + x * pixelStride)
            }
        }
    }
    // Evenly sample the packed Y plane without an additional image allocation.
    val stride = ((luminance.size + 1023) / 1024).coerceAtLeast(1)
    var sum = 0
    var samples = 0
    var index = 0
    while (index < luminance.size) {
        sum += luminance[index].toInt() and 0xff
        samples++
        index += stride
    }
    return FrameResult(QrSymbol.decodeLuminance(luminance, width, height), sum / samples)
}
