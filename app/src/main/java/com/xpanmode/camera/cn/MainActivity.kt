package com.xpanmode.camera.cn

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/** X-Pan 画幅相机：横向取景、2.39:1 裁切、两套界面皮肤，并通过 Camera2 读取镜头信息。 */
class MainActivity : Activity() {
    private lateinit var cameraManager: CameraManager
    private lateinit var preview: TextureView
    private lateinit var root: FrameLayout
    private lateinit var lensText: TextView
    private lateinit var statusText: TextView
    private lateinit var brandLabel: TextView
    private lateinit var shutterView: View
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var selectedId: String? = null
    private var lenses: List<LensInfo> = emptyList()
    private var classic = true
    private var captureInProgress = false
    private val executor = Executors.newSingleThreadExecutor()
    /** Camera2 的拍照回调与 ImageReader 只接受 Handler，用独立后台线程避免阻塞主线程。 */
    private val workerThread = HandlerThread("xpan-camera").apply { start() }
    private val workerHandler = Handler(workerThread.looper)
    private var selectedFilter = Filter.NATURAL
    private var xpanCrop = true

    private enum class Filter(val titleRes: Int) {
        NATURAL(R.string.filter_natural),
        CLASSIC(R.string.filter_classic),
        VIVID(R.string.filter_vivid),
        BRIGHT(R.string.filter_bright)
    }

    private val Filter.title: String get() = getString(titleRes)

    private companion object {
        const val CAMERA_PERMISSION_REQUEST = 41

        /** 相册目录：与上游版本分开，避免两个应用的成片混在一起。 */
        val PHOTO_ALBUM = Environment.DIRECTORY_DCIM + "/Xpan-Mode-CN"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        cameraManager = getSystemService(CAMERA_SERVICE) as CameraManager
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
        } else setup()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) setup()
        else Toast.makeText(this, getString(R.string.permission_required), Toast.LENGTH_LONG).show()
    }

    private fun setup() {
        lenses = LensInfoReader.read(cameraManager, resources).filter { it.facing == CameraCharacteristics.LENS_FACING_BACK }
        selectedId = lenses.firstOrNull { !it.physical }?.id ?: lenses.firstOrNull()?.id
        buildUi()
        preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = openSelectedCamera()
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { closeCamera(); return true }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(8, 9, 11)) }
        preview = TextureView(this)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        val overlay = FrameLayout(this)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        val toggle = textButton("◈") { classic = !classic; refreshUi() }
        add(overlay, toggle, 18, 14, 54, 48, Gravity.TOP or Gravity.LEFT)
        brandLabel = TextView(this).apply {
            text = getString(if (classic) R.string.brand_hasselblad else R.string.brand_xpan_mode)
            setTextColor(Color.WHITE); textSize = 13f; letterSpacing = .18f; gravity = Gravity.CENTER
        }
        add(overlay, brandLabel, 0, 12, 220, 44, Gravity.TOP or Gravity.CENTER_HORIZONTAL)

        lensText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f; setPadding(12, 8, 12, 8); setBackgroundColor(0x88000000.toInt()) }
        add(overlay, lensText, 18, 0, 230, 42, Gravity.BOTTOM or Gravity.LEFT)
        statusText = TextView(this).apply { setTextColor(0xFFE8E2D8.toInt()); textSize = 10f; setPadding(12, 8, 12, 8); setBackgroundColor(0x77000000) }
        add(overlay, statusText, 18, 60, 240, 42, Gravity.TOP or Gravity.LEFT)

        shutterView = View(this).apply {
            background = shutterDrawable()
            setOnClickListener { capture() }
        }
        add(overlay, shutterView, 26, 0, 72, 72, Gravity.RIGHT or Gravity.CENTER_VERTICAL)

        val rightStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(6, 8, 6, 8); setBackgroundColor(0x55000000) }
        val info = smallButton("ⓘ") { showLensDetails() }
        val flip = smallButton("↻") { cycleLens() }
        val crop = smallButton("2.39:1") {
            xpanCrop = !xpanCrop
            Toast.makeText(this, getString(if (xpanCrop) R.string.toast_crop_on else R.string.toast_crop_off), Toast.LENGTH_SHORT).show()
        }
        rightStack.addView(info); rightStack.addView(flip); rightStack.addView(crop)
        add(overlay, rightStack, 0, 0, 54, 166, Gravity.RIGHT or Gravity.TOP)

        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(6, 4, 6, 4); setBackgroundColor(0x77000000) }
        Filter.values().forEach { f -> filterRow.addView(smallButton(f.title) { selectedFilter = f; refreshUi() }) }
        add(overlay, filterRow, 0, 0, 320, 48, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)

        val gallery = smallButton("▣") { Toast.makeText(this, getString(R.string.toast_gallery_hint), Toast.LENGTH_SHORT).show() }
        add(overlay, gallery, 18, 0, 48, 42, Gravity.BOTTOM or Gravity.RIGHT)
        setContentView(root)
        refreshUi()
    }

    /** 快门按钮外观：经典皮肤为米白，XPAN 皮肤为橙色。 */
    private fun shutterDrawable() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (classic) 0xFFE8E7E4.toInt() else 0xFFE77D2C.toInt())
        setStroke(4, if (classic) 0xFF777777.toInt() else Color.WHITE)
    }

    private fun refreshUi() {
        if (!::lensText.isInitialized) return
        val current = lenses.firstOrNull { it.id == selectedId }
        lensText.text = getString(R.string.lens_line, current?.label ?: getString(R.string.lens_fallback))
        statusText.text = getString(
            R.string.status_line,
            selectedFilter.title,
            getString(if (xpanCrop) R.string.crop_label_on else R.string.crop_label_off)
        )
        brandLabel.text = getString(if (classic) R.string.brand_hasselblad else R.string.brand_xpan_mode)
        shutterView.background = shutterDrawable()
    }

    private fun textButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 23f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        background = GradientDrawable().apply { setColor(0x88000000.toInt()); cornerRadius = 16f }
        setOnClickListener { action() }
    }
    private fun smallButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 12f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(8, 10, 8, 10)
        setOnClickListener { action() }
    }
    private fun add(parent: FrameLayout, child: View, left: Int, top: Int, width: Int, height: Int, gravity: Int) {
        val lp = FrameLayout.LayoutParams(if (width == 0) -1 else width.dp(), if (height == 0) -1 else height.dp(), gravity)
        lp.leftMargin = left.dp(); lp.topMargin = top.dp(); parent.addView(child, lp)
    }
    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    private fun cycleLens() {
        if (lenses.isEmpty()) return
        val idx = lenses.indexOfFirst { it.id == selectedId }
        selectedId = lenses[(idx + 1).mod(lenses.size)].id
        refreshUi(); openSelectedCamera()
    }

    private fun openSelectedCamera() {
        val id = selectedId ?: return
        if (!preview.isAvailable) return
        closeCamera()
        val selectedLens = lenses.firstOrNull { it.id == id }
        val openId = selectedLens?.logicalId ?: id
        try {
            cameraManager.openCamera(openId, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) { camera = device; createPreviewSession(device) }
                override fun onDisconnected(device: CameraDevice) { device.close(); camera = null }
                override fun onError(device: CameraDevice, error: Int) {
                    device.close(); camera = null
                    runOnUiThread { Toast.makeText(this@MainActivity, getString(R.string.camera_open_failed, id), Toast.LENGTH_SHORT).show() }
                }
            })
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.camera_open_error, e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }

    private fun createPreviewSession(device: CameraDevice) {
        val texture = preview.surfaceTexture ?: return
        val lens = lenses.firstOrNull { it.id == selectedId }
        val cameraForSizes = lens?.logicalId ?: device.id
        val size = choosePreviewSize(cameraForSizes)
        texture.setDefaultBufferSize(size.first, size.second)
        val surface = Surface(texture)
        try {
            reader?.close()
            val jpeg = chooseJpegSize(cameraForSizes)
            reader = ImageReader.newInstance(jpeg.first, jpeg.second, ImageFormat.JPEG, 2)
            val imageSurface = reader!!.surface
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface); set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }.build()
                    try { s.setRepeatingRequest(request, null, null) } catch (_: Exception) { }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) {
                    runOnUiThread { Toast.makeText(this@MainActivity, getString(R.string.preview_config_failed), Toast.LENGTH_SHORT).show() }
                }
            }
            if (Build.VERSION.SDK_INT >= 28 && lens?.physical == true && lens.logicalId != lens.id) {
                try {
                    val previewOut = OutputConfiguration(surface).apply { setPhysicalCameraId(lens.id) }
                    val jpegOut = OutputConfiguration(imageSurface).apply { setPhysicalCameraId(lens.id) }
                    val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                        listOf(previewOut, jpegOut), executor, callback)
                    device.createCaptureSession(config)
                } catch (_: Exception) {
                    device.createCaptureSession(listOf(surface, imageSurface), callback, null)
                }
            } else {
                device.createCaptureSession(listOf(surface, imageSurface), callback, null)
            }
        } catch (e: Exception) {
            runOnUiThread { Toast.makeText(this, getString(R.string.session_error, e.message ?: ""), Toast.LENGTH_LONG).show() }
        }
    }

    private fun choosePreviewSize(id: String): Pair<Int, Int> {
        val c = cameraManager.getCameraCharacteristics(id)
        val sizes = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
        val s = sizes.filter { it.width >= 1280 }.minByOrNull { abs(it.width.toFloat() / it.height - 1.78f) } ?: sizes.firstOrNull()
        return (s?.width ?: 1920) to (s?.height ?: 1080)
    }
    private fun chooseJpegSize(id: String): Pair<Int, Int> {
        val c = cameraManager.getCameraCharacteristics(id)
        val sizes = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val s = sizes.maxByOrNull { it.width.toLong() * it.height } ?: android.util.Size(4000, 3000)
        return s.width to s.height
    }

    private fun capture() {
        if (captureInProgress) return
        val device = camera ?: return
        val s = session ?: return
        val r = reader ?: return
        captureInProgress = true
        r.setOnImageAvailableListener({ source ->
            val image = source.acquireNextImage() ?: return@setOnImageAvailableListener
            try {
                val bytes = ByteArray(image.planes[0].buffer.remaining()).also { image.planes[0].buffer.get(it) }
                val output = renderOutput(bytes)
                val originalUri = if (xpanCrop || selectedFilter != Filter.NATURAL) saveJpeg(bytes, "_ORIGINAL") else null
                val uri = saveJpeg(output, "_XPAN")
                runOnUiThread {
                    val message = when {
                        uri == null -> getString(R.string.capture_save_failed)
                        originalUri != null -> getString(R.string.capture_saved_both)
                        else -> getString(R.string.capture_saved_single)
                    }
                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, getString(R.string.capture_save_error, e.message ?: ""), Toast.LENGTH_LONG).show() }
            } finally { image.close(); captureInProgress = false }
        }, workerHandler)
        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(r.surface)
                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                set(CaptureRequest.JPEG_ORIENTATION, 0)
            }.build()
            s.capture(request, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    captureInProgress = false
                    runOnUiThread { Toast.makeText(this@MainActivity, getString(R.string.capture_failed), Toast.LENGTH_SHORT).show() }
                }
            }, workerHandler)
        } catch (e: Exception) {
            captureInProgress = false
            Toast.makeText(this, getString(R.string.capture_error, e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }

    /** X-Pan 裁切与色彩渲染只在拿到全分辨率 JPEG 之后进行，保存 sensor 原始尺寸，不用预览帧。 */
    private fun renderOutput(bytes: ByteArray): ByteArray {
        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        val target = if (xpanCrop) {
            val ratio = 2.39f
            val current = source.width.toFloat() / source.height
            if (current > ratio) {
                val w = (source.height * ratio).toInt()
                Bitmap.createBitmap(source, (source.width - w) / 2, 0, w, source.height)
            } else {
                val h = (source.width / ratio).toInt()
                Bitmap.createBitmap(source, 0, (source.height - h) / 2, source.width, h)
            }
        } else source
        val matrix = when (selectedFilter) {
            Filter.NATURAL -> ColorMatrix().apply { setSaturation(1.02f) }
            Filter.CLASSIC -> ColorMatrix(floatArrayOf(
                1.10f, 0f, 0f, 0f, 3f, 0f, 1.04f, 0f, 0f, 1f,
                0f, 0f, 0.94f, 0f, 2f, 0f, 0f, 0f, 1f, 0f))
            Filter.VIVID -> ColorMatrix().apply { setSaturation(1.22f) }
            Filter.BRIGHT -> ColorMatrix(floatArrayOf(
                1.04f, 0f, 0f, 0f, 8f, 0f, 1.04f, 0f, 0f, 8f,
                0f, 0f, 1.04f, 0f, 8f, 0f, 0f, 0f, 1f, 0f)).apply { postConcat(ColorMatrix().apply { setSaturation(0.96f) }) }
        }
        val rendered = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
        Canvas(rendered).drawBitmap(target, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) })
        val stream = ByteArrayOutputStream()
        rendered.compress(Bitmap.CompressFormat.JPEG, 100, stream)
        if (rendered !== target && rendered !== source) rendered.recycle()
        if (target !== source) target.recycle()
        source.recycle()
        return stream.toByteArray()
    }

    private fun saveJpeg(bytes: ByteArray, suffix: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "XPAN_${System.currentTimeMillis()}$suffix.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, PHOTO_ALBUM)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        contentResolver.update(uri, values, null, null)
        return uri
    }

    private fun showLensDetails() {
        val notPublished = getString(R.string.not_published)
        val details = lenses.joinToString("\n\n") { l ->
            val focal = l.focalLengths.joinToString("、") { "%.1f mm".format(it) }.ifBlank { notPublished }
            val aperture = l.aperture.joinToString("、") { "f/$it" }.ifBlank { notPublished }
            val physical = if (l.physical) "　|　" + getString(R.string.lens_detail_physical) else ""
            val focus = when (val d = l.minFocusDistance) {
                null -> notPublished
                0f -> getString(R.string.focus_infinity)
                else -> String.format(Locale.US, "%.1f", d)
            }
            val hardware = listOf(l.hardwareLevel, l.capabilities.joinToString("、"))
                .filter { it.isNotBlank() }.joinToString("　|　")
            """
            ${l.label}
            ${getString(R.string.lens_detail_id)}：${l.id}　|　${getString(R.string.lens_detail_logical)}：${l.logicalId}$physical
            ${getString(R.string.lens_detail_focal)}：$focal
            ${getString(R.string.lens_detail_aperture)}：$aperture
            ${getString(R.string.lens_detail_sensor)}：${l.pixelArray}　|　${getString(R.string.lens_detail_active)}：${l.activeArray}
            ${getString(R.string.lens_detail_focus)}：$focus
            ${getString(R.string.lens_detail_hardware)}：$hardware
            """.trimIndent()
        }.ifBlank { getString(R.string.no_back_camera) }
        ScrollView(this).apply {
            addView(TextView(this@MainActivity).apply { text = details; textSize = 13f; setTextColor(Color.WHITE); setPadding(24, 24, 24, 24) })
        }.also { view ->
            AlertDialog.Builder(this).setTitle(getString(R.string.lens_info_title)).setView(view)
                .setPositiveButton(getString(R.string.close), null).show()
        }
    }

    private fun closeCamera() {
        try { session?.close() } catch (_: Exception) { }
        session = null
        try { camera?.close() } catch (_: Exception) { }
        camera = null
        try { reader?.close() } catch (_: Exception) { }
        reader = null
    }
    override fun onPause() { closeCamera(); super.onPause() }
    override fun onResume() {
        super.onResume()
        if (::preview.isInitialized && preview.isAvailable && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openSelectedCamera()
    }
    override fun onDestroy() { closeCamera(); executor.shutdown(); workerThread.quitSafely(); super.onDestroy() }
}
