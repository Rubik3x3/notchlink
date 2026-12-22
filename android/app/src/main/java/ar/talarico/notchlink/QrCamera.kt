// Camera preview that reads QR codes, on Camera2 and ZXing's decoder. Google's scanner would be less code but needs Play
// Services. Used by PairActivity, which is portrait only: that is what the rotation here assumes.
package ar.talarico.notchlink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Shows the back camera and calls `onCode` on the main thread for each code it reads. Needs the CAMERA permission. */
@SuppressLint("ViewConstructor")  // only created from code
class QrCamera(context: Context, private val onCode: (String) -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private val manager = context.getSystemService(CameraManager::class.java)
    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var size = Size(1280, 720)
    private val decoder = QRCodeReader()

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = open(texture)

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = fill()

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    // Android calls this whenever the screen goes to the background, so the camera is always released.
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        device?.close()
        device = null
        thread?.quitSafely()
        thread = null
        reader?.close()
        reader = null
        return true
    }

    @SuppressLint("MissingPermission")  // PairActivity only creates this view with the permission granted
    private fun open(texture: SurfaceTexture) {
        val cameraThread = HandlerThread("notchlink-camera").apply { start() }
        thread = cameraThread
        val handler = Handler(cameraThread.looper)
        runCatching {
            val id = manager.cameraIdList.firstOrNull { facing(it) == CameraCharacteristics.LENS_FACING_BACK }
                ?: manager.cameraIdList.first()
            size = bestSize(id)
            texture.setDefaultBufferSize(size.width, size.height)
            fill()
            val images = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            images.setOnImageAvailableListener({ source ->
                source.acquireLatestImage()?.use { image -> read(image)?.let { text -> post { onCode(text) } } }
            }, handler)
            reader = images
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    // The view may have gone away while the camera was opening.
                    if (thread !== cameraThread) return camera.close()
                    device = camera
                    preview(camera, listOf(Surface(texture), images.surface), handler)
                }
                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) = camera.close()
            }, handler)
        }.onFailure { Log.w("NotchLink", "camera not available", it) }
    }

    private fun preview(camera: CameraDevice, surfaces: List<Surface>, handler: Handler) {
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            surfaces.forEach(::addTarget)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        @Suppress("DEPRECATION")  // the replacement takes the same list with more ceremony
        camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                // The camera may have been closed in the meantime.
                runCatching { session.setRepeatingRequest(request.build(), null, handler) }
            }
            override fun onConfigureFailed(session: CameraCaptureSession) = camera.close()
        }, handler)
    }

    /** The text of the QR code in the image, or null. Only the brightness plane matters. */
    private fun read(image: Image): String? {
        val plane = image.planes[0]
        val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
        // Rows may have padding at the end (rowStride > width), and the last one may lack it.
        if (bytes.size < plane.rowStride * (image.height - 1) + image.width) return null
        val source = PlanarYUVLuminanceSource(
            bytes.copyOf(plane.rowStride * image.height), plane.rowStride, image.height, 0, 0, image.width, image.height, false,
        )
        return try {
            decoder.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: ReaderException) {
            null  // no code in this frame
        }
    }

    private fun facing(id: String) = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)

    /** Around 720p: enough for a code across the desk, and fast to read. */
    private fun bestSize(id: String): Size {
        val map = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().filter { it.height <= 1080 }
        return sizes.minByOrNull { kotlin.math.abs(it.width * it.height - 1280 * 720) } ?: size
    }

    /** Fills the view without stretching: Android scales the rotated image to the view, so undo that and crop. */
    private fun fill() {
        if (width == 0 || height == 0) return
        val imageWidth = size.height.toFloat()  // the sensor is sideways in portrait
        val imageHeight = size.width.toFloat()
        val scale = maxOf(width / imageWidth, height / imageHeight)
        setTransform(Matrix().apply {
            setScale(imageWidth * scale / width, imageHeight * scale / height, width / 2f, height / 2f)
        })
    }
}
