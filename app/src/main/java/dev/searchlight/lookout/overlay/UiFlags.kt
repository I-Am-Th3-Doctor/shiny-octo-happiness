package dev.searchlight.lookout.overlay

import kotlinx.coroutines.flow.MutableStateFlow

/** In-process flags the settings screens use to talk to the live overlay. */
object UiFlags {
    /** While the Pill settings screen is open, outline the pill so it can be lined up with the camera. */
    val alignGuide = MutableStateFlow(false)
}
