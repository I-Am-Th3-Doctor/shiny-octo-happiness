package dev.searchlight.lookout.system

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Torch needs no permission: CameraManager.setTorchMode works without CAMERA. */
object Torch {
    private var cm: CameraManager? = null
    private var cameraId: String? = null
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on
    val available get() = cameraId != null

    fun init(ctx: Context) {
        val m = ctx.getSystemService(CameraManager::class.java) ?: return
        cm = m
        cameraId = runCatching {
            m.cameraIdList.firstOrNull {
                m.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
        m.registerTorchCallback(object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) {
                if (id == cameraId) _on.value = enabled
            }
        }, null)
    }

    fun set(enabled: Boolean): Boolean {
        val id = cameraId ?: return false
        return runCatching { cm?.setTorchMode(id, enabled); true }.getOrDefault(false)
    }
}
