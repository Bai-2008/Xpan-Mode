package com.xpanmode.camera.cn

import android.content.res.Resources
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import java.util.Locale

data class LensInfo(
    val id: String,
    val logicalId: String,
    val label: String,
    val facing: Int,
    val focalLengths: List<Float>,
    val aperture: List<Float>,
    val pixelArray: String,
    val activeArray: String,
    val minFocusDistance: Float?,
    val hardwareLevel: String,
    val capabilities: List<String>,
    val physical: Boolean
)

/** 读取 Android 相机 HAL 公布的全部相机 ID，并在系统允许时把逻辑相机展开为物理相机子项。 */
object LensInfoReader {
    fun read(manager: CameraManager, res: Resources): List<LensInfo> {
        val out = linkedMapOf<String, LensInfo>()
        for (id in manager.cameraIdList) {
            try {
                val c = manager.getCameraCharacteristics(id)
                add(out, id, id, c, false, res)
                if (Build.VERSION.SDK_INT >= 28) {
                    c.physicalCameraIds.forEach { physicalId ->
                        try {
                            val pc = manager.getCameraCharacteristics(physicalId)
                            add(out, physicalId, id, pc, true, res)
                        } catch (_: Exception) { }
                    }
                }
            } catch (_: Exception) { }
        }
        return out.values.sortedWith(compareBy<LensInfo> { it.facing }.thenBy { it.focalLengths.minOrNull() ?: 0f })
    }

    private fun add(out: MutableMap<String, LensInfo>, id: String, logicalId: String,
                    c: CameraCharacteristics, physical: Boolean, res: Resources) {
        val facing = c.get(CameraCharacteristics.LENS_FACING) ?: -1
        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
        val apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty()
        val notPublished = res.getString(R.string.not_published)
        val pixels = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.let { "${it.width} × ${it.height}" } ?: notPublished
        val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let { "${it.width()} × ${it.height()}" } ?: notPublished
        val focus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        val level = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> res.getString(R.string.hw_level_legacy)
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> res.getString(R.string.hw_level_limited)
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> res.getString(R.string.hw_level_full)
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> res.getString(R.string.hw_level_level3)
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> res.getString(R.string.hw_level_external)
            else -> res.getString(R.string.hw_level_unknown)
        }
        val caps: List<String> = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.map {
            when (it) {
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> res.getString(R.string.cap_raw)
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> res.getString(R.string.cap_manual_sensor)
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> res.getString(R.string.cap_manual_post)
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> res.getString(R.string.cap_logical_multi)
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> res.getString(R.string.cap_burst)
                else -> null
            }
        }?.filterNotNull().orEmpty()
        val lens = when {
            facing != CameraCharacteristics.LENS_FACING_BACK -> res.getString(R.string.lens_camera, id)
            focal.isEmpty() -> res.getString(R.string.lens_rear_camera, id)
            else -> {
                val f = focal.minOrNull() ?: 0f
                val type = when {
                    f < 2.5f -> res.getString(R.string.lens_ultrawide)
                    f < 5.5f -> res.getString(R.string.lens_main)
                    else -> res.getString(R.string.lens_tele)
                }
                res.getString(R.string.lens_name_with_focal, type, f.format1())
            }
        }
        out[id] = LensInfo(id, logicalId, lens, facing, focal, apertures, pixels, active,
            focus, level, caps, physical)
    }
    private fun Float.format1() = String.format(Locale.US, "%.1f", this)
}
