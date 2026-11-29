package com.taikoris.rhythmos

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.launch

class UpdateInstallerActivity : ComponentActivity() {
    private var awaitingPermission = false
    private val permission: ActivityResultLauncher<Intent> = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        awaitingPermission = false
        if (packageManager.canRequestPackageInstalls()) install()
        else closeWithMessage("Allow installs from Rhythmos to install the update.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        awaitingPermission = savedInstanceState?.getBoolean("awaiting_permission") == true
        if (!awaitingPermission) install()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("awaiting_permission", awaitingPermission)
        super.onSaveInstanceState(outState)
    }

    private fun install() {
        lifecycleScope.launch {
            val updates = (application as RhythmosApp).updates
            try {
                val file = updates.verifiedApk()
                if (!packageManager.canRequestPackageInstalls()) {
                    awaitingPermission = true
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    return@launch
                }
                val uri = FileProvider.getUriForFile(this@UpdateInstallerActivity, "$packageName.updates", file)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                finish()
            } catch (error: IOException) {
                closeWithMessage(error.message ?: "Verify and download the update again.")
            } catch (_: ActivityNotFoundException) {
                closeWithMessage("Android's APK installer is unavailable.")
            } catch (_: SecurityException) {
                closeWithMessage("Android could not open this APK for installation.")
            }
        }
    }

    private fun closeWithMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}
