package com.olzhasstik.madplus.carreport

import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Invisible activity that shows Android's own screen-capture consent dialog. The user decides
 * there (and on Android 14+ can limit it to the game app). Then [CarCaptureService] grabs one frame.
 */
class CarCaptureActivity : ComponentActivity() {

    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            CarCaptureService.start(applicationContext, result.resultCode, data)
        } else {
            CarCaptureBridge.deliver(null)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val manager = getSystemService(MediaProjectionManager::class.java)
            if (manager == null) {
                CarCaptureBridge.deliver(null)
                finish()
                return
            }
            launcher.launch(manager.createScreenCaptureIntent())
        }
    }
}
