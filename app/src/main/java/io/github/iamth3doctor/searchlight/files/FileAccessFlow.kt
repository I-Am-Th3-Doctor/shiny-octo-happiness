package io.github.iamth3doctor.searchlight.files

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.data.Prefs
import io.github.iamth3doctor.searchlight.searchlight
import io.github.iamth3doctor.searchlight.ui.Permissions

/**
 * Asking for what file search needs, with the reason first: photos, videos & music (a runtime
 * permission) and folders you choose (the system folder picker). Never All Files Access.
 * Both activities route their results here.
 */
object FileAccessFlow {

    const val REQUEST_MEDIA = 140
    const val REQUEST_FOLDER = 141

    fun mediaPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    /** The search row's "Grant": why, then a button for each kind of access still missing. */
    fun ask(activity: Activity, prefs: Prefs) {
        val files = activity.searchlight.files
        val b = AlertDialog.Builder(activity)
            .setTitle(R.string.file_access_dialog_title)
            .setMessage(R.string.file_access_dialog_message)
            .setNeutralButton(R.string.file_access_choose_folder) { _, _ -> pickFolder(activity) }
            .setNegativeButton(R.string.file_access_not_now, null)
        if (!files.hasMediaAccess()) b.setPositiveButton(R.string.file_access_allow_media) { _, _ -> requestMedia(activity, prefs) }
        b.show()
    }

    /** Photos, videos & music: the system prompt, or the app's page when Android won't ask again. */
    fun requestMedia(activity: Activity, prefs: Prefs) {
        val wanted = mediaPermissions()
        if (wanted.any { prefs.wasAsked(it) } && wanted.none { activity.shouldShowRequestPermissionRationale(it) }) {
            Permissions.openAppDetails(activity)
            return
        }
        prefs.markAsked(wanted)
        activity.requestPermissions(wanted, REQUEST_MEDIA)
    }

    /** The system folder picker, opening at Documents; the folder chosen is searched from then on. */
    fun pickFolder(activity: Activity) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"),
            )
        try {
            activity.startActivityForResult(intent, REQUEST_FOLDER)
        } catch (e: Exception) {
            android.widget.Toast.makeText(activity, R.string.no_app_for_action, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** True if this was the folder picker coming back (handled). */
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQUEST_FOLDER) return false
        val uri = data?.data
        if (resultCode == Activity.RESULT_OK && uri != null) activity.searchlight.files.addTree(uri)
        return true
    }
}
