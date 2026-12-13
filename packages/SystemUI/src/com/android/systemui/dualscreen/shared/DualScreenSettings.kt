/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.shared

/** [android.provider.Settings.Secure] keys and values shared with the device settings app. */
object DualScreenSettings {
    /** Which internal screens are on: one of the `SCREEN_MODE_*` values. */
    const val SCREEN_MODE = "thoros_screen_mode"
    const val SCREEN_MODE_BOTH = 0
    const val SCREEN_MODE_TOP_ONLY = 1
    const val SCREEN_MODE_BOTTOM_ONLY = 2

    /** 1 (default) if the brightness sliders of both screens move together, 0 otherwise. */
    const val BRIGHTNESS_LINK = "thoros_brightness_link"
    const val BRIGHTNESS_LINK_DEFAULT = true

    /** 1 while the bottom screen's panel is blanked (apps stay on it), 0 otherwise. */
    const val BOTTOM_BLANK = "thoros_bottom_blank"

    /** Names of the device states (device_state_configuration.xml) backing each screen mode. */
    const val DEVICE_STATE_DUAL_SCREEN = "DUAL_SCREEN"
    const val DEVICE_STATE_TOP_SCREEN_ONLY = "TOP_SCREEN_ONLY"
    const val DEVICE_STATE_BOTTOM_SCREEN_ONLY = "BOTTOM_SCREEN_ONLY"
}
