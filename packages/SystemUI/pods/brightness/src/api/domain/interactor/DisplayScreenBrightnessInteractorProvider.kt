/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.domain.interactor

/**
 * Provides [ScreenBrightnessInteractor]s bound to a fixed display, instead of the display that
 * hosts the shade. Used on devices with more than one internal screen, where Quick Settings shows
 * one brightness slider per screen.
 */
public interface DisplayScreenBrightnessInteractorProvider {
    /**
     * Returns the interactor that reads and controls the brightness of [displayId]. Instances are
     * created on first use and cached per display id.
     */
    public fun forDisplay(displayId: Int): ScreenBrightnessInteractor
}
