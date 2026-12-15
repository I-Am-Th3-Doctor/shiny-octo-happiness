package dev.searchlight.lookout

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** Invisible activity that asks for one runtime permission the first time a search source needs it. */
class PermissionActivity : ComponentActivity() {
    companion object { const val EXTRA_PERMISSION = "permission" }

    private val launcher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val perm = intent.getStringExtra(EXTRA_PERMISSION).orEmpty()
        if (!granted && !shouldShowRequestPermissionRationale(perm)) {
            Toast.makeText(this, "Permission is blocked — enable it in App info › Permissions", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else if (granted) {
            Toast.makeText(this, "Done — open Lookout again to search", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perm = intent.getStringExtra(EXTRA_PERMISSION)
        if (perm == null) { finish(); return }
        if (savedInstanceState == null) launcher.launch(perm)
    }
}
