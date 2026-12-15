package io.github.iamth3doctor.searchlight.island

import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import io.github.iamth3doctor.searchlight.R

/**
 * Long-press the island: a quick panel under it. Calculator, the clipboard, a new note, the
 * flashlight, Wi-Fi, Bluetooth, Do Not Disturb, and "Position" (nudge the island to sit right
 * under this screen's camera; the cover and inner screens each keep their own).
 */
class IslandPanel(
    private val activity: Activity,
    /** Search for text (the clipboard's "Search"). */
    private val onSearch: (String) -> Unit,
    /** Nudge the island by (dx, dy) dp on this display; (0, 0) with reset = back to automatic. */
    private val onNudge: (dx: Int, dy: Int, reset: Boolean) -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private var popup: PopupWindow? = null
    private val camera = activity.getSystemService(CameraManager::class.java)
    private val torchId: String? by lazy {
        val cm = camera ?: return@lazy null
        try {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        } catch (e: Exception) { null }
    }
    private var torchOn = false
    private var torchTile: TextView? = null
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) { torchOn = enabled; paintTorch() }
        }
    }

    val isShowing get() = popup?.isShowing == true

    fun show(anchor: View) {
        dismiss()
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF0101010.toInt()); cornerRadius = 28 * density }
            elevation = 12 * density
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
        }
        grid(card)
        val p = PopupWindow(card, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(0))
            isOutsideTouchable = true
            elevation = 12 * density
            setOnDismissListener {
                try { camera?.unregisterTorchCallback(torchCallback) } catch (e: Exception) { /* fine */ }
                torchTile = null
            }
        }
        try { camera?.registerTorchCallback(torchCallback, null) } catch (e: Exception) { /* no camera */ }
        popup = p
        card.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        p.showAsDropDown(anchor, (anchor.width - card.measuredWidth) / 2, dp(8f))
    }

    fun dismiss() {
        popup?.dismiss()
        popup = null
    }

    private fun grid(card: LinearLayout) {
        card.removeAllViews()
        val g = GridLayout(activity).apply { columnCount = 4 }
        tile(g, R.drawable.ic_add, R.string.island_qa_calculator) { calculator() }
        tile(g, R.drawable.ic_message, R.string.island_qa_clipboard) { clipboard() }
        tile(g, R.drawable.ic_calendar, R.string.island_qa_note) { note() }
        torchTile = tile(g, R.drawable.ic_flashlight, R.string.island_qa_flashlight) { torch() }
        paintTorch()
        tile(g, R.drawable.ic_wifi, R.string.qa_wifi) { open(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) }
        tile(g, R.drawable.ic_bluetooth, R.string.qa_bluetooth) { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        tile(g, R.drawable.ic_dnd, R.string.qa_dnd) { dnd() }
        tile(g, R.drawable.ic_gesture_hand, R.string.island_qa_position) { calibrate(card) }
        card.addView(g)
    }

    private fun tile(g: GridLayout, icon: Int, label: Int, onClick: () -> Unit): TextView {
        val t = TextView(activity).apply {
            text = activity.getString(label)
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 2
            val d = activity.getDrawable(icon)?.mutate()?.apply { setTint(0xFFFFFFFF.toInt()); setBounds(0, 0, dp(24f), dp(24f)) }
            setCompoundDrawables(null, d, null, null)
            compoundDrawablePadding = dp(6f)
            setPadding(dp(4f), dp(10f), dp(4f), dp(8f))
            background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = 18 * density }
            setOnClickListener { onClick() }
        }
        g.addView(t, GridLayout.LayoutParams().apply {
            width = dp(76f)
            setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
        })
        return t
    }

    private fun paintTorch() {
        val t = torchTile ?: return
        (t.background as? GradientDrawable)?.setColor(if (torchOn) 0xFFFFD34D.toInt() else 0x22FFFFFF)
        t.setTextColor(if (torchOn) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
        t.compoundDrawables[1]?.setTint(if (torchOn) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
    }

    // ------------------------------------------------------------------ actions

    private fun open(intent: Intent) {
        dismiss()
        try {
            activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.island_qa_none, Toast.LENGTH_SHORT).show()
        }
    }

    private fun calculator() = open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))

    private fun note() {
        val create = Intent(ACTION_CREATE_NOTE).setType("text/plain")
        if (create.resolveActivity(activity.packageManager) != null) open(create)
        else activity.packageManager.getLaunchIntentForPackage(KEEP)?.let { open(it) }
            ?: run { dismiss(); Toast.makeText(activity, R.string.island_qa_no_notes, Toast.LENGTH_SHORT).show() }
    }

    /** The clipboard's current text: search it, or share it. */
    private fun clipboard() {
        val cm = activity.getSystemService(ClipboardManager::class.java)
        val text = try { cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString() } catch (e: Exception) { null }
        dismiss()
        if (text.isNullOrBlank()) {
            Toast.makeText(activity, R.string.island_qa_clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }
        android.app.AlertDialog.Builder(activity)
            .setTitle(R.string.island_qa_clipboard)
            .setMessage(text.take(600))
            .setPositiveButton(R.string.island_qa_search) { _, _ -> onSearch(text) }
            .setNeutralButton(R.string.island_qa_share) { _, _ ->
                activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun torch() {
        val id = torchId ?: run { Toast.makeText(activity, R.string.island_qa_no_torch, Toast.LENGTH_SHORT).show(); return }
        try { camera?.setTorchMode(id, !torchOn) } catch (e: Exception) { Toast.makeText(activity, R.string.island_qa_no_torch, Toast.LENGTH_SHORT).show() }
    }

    private fun dnd() {
        val nm = activity.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.isNotificationPolicyAccessGranted) {
            open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return
        }
        val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        Toast.makeText(activity, if (on) R.string.island_qa_dnd_off else R.string.island_qa_dnd_on, Toast.LENGTH_SHORT).show()
        dismiss()
    }

    /** Position: arrows nudge the island 2dp at a time on this screen; Automatic resets it. */
    private fun calibrate(card: LinearLayout) {
        card.removeAllViews()
        card.addView(TextView(activity).apply {
            setText(R.string.island_position_help)
            setTextColor(0xB3FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxWidth = dp(300f)
            setPadding(dp(4f), 0, dp(4f), dp(8f))
        })
        val pad = GridLayout(activity).apply { columnCount = 3 }
        fun key(label: String, desc: Int, onClick: () -> Unit) = pad.addView(TextView(activity).apply {
            text = label
            contentDescription = activity.getString(desc)
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = 999f }
            setOnClickListener { onClick() }
        }, GridLayout.LayoutParams().apply { width = dp(56f); height = dp(48f); setMargins(dp(4f), dp(4f), dp(4f), dp(4f)) })
        fun blank() = pad.addView(View(activity), GridLayout.LayoutParams().apply { width = dp(56f); height = dp(48f); setMargins(dp(4f), dp(4f), dp(4f), dp(4f)) })
        blank(); key("↑", R.string.island_position_up) { onNudge(0, -STEP, false) }; blank()
        key("←", R.string.island_position_left) { onNudge(-STEP, 0, false) }
        key("⟲", R.string.island_position_reset) { onNudge(0, 0, true) }
        key("→", R.string.island_position_right) { onNudge(STEP, 0, false) }
        blank(); key("↓", R.string.island_position_down) { onNudge(0, STEP, false) }; blank()
        card.addView(pad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        card.addView(TextView(activity).apply {
            setText(R.string.island_position_done)
            setTextColor(0xFF111111.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = 999f }
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            setOnClickListener { dismiss() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        popup?.update(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private companion object {
        const val STEP = 2
        const val ACTION_CREATE_NOTE = "com.google.android.gms.actions.CREATE_NOTE"
        const val KEEP = "com.google.android.keep"
    }
}
