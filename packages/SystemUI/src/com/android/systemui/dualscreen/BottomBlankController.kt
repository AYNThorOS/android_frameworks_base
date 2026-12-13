/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.DisplayManagerGlobal
import android.os.Handler
import android.util.Log
import android.view.Display
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dualscreen.shared.DualScreenSettings
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Applies [DualScreenSettings.BOTTOM_BLANK]: turns the bottom screen's panel off without changing
 * the screen mode, so its apps stay where they are, and back on in a moment.
 *
 * The display service keeps a blanked display off whatever its power controller asks for (see
 * DisplayManagerService.requestDisplayPower). The setting goes back to 0 when the device goes to
 * sleep, when the bottom screen goes away (screen mode change), and when SystemUI starts.
 */
@SuppressLint("MissingPermission") // SystemUI holds MANAGE_DISPLAYS.
@SysUISingleton
class BottomBlankController
@Inject
constructor(
    @Application private val context: Context,
    private val displayManager: DisplayManager,
    private val powerInteractor: PowerInteractor,
    private val secureSettingsRepository: SecureSettingsRepository,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundContext: CoroutineContext,
    @Background private val backgroundHandler: Handler,
) : CoreStartable {

    // Only touched in the collector below.
    private var blankedDisplayId = Display.INVALID_DISPLAY

    override fun start() {
        if (!context.resources.getBoolean(R.bool.config_dualScreenBrightness)) return
        applicationScope.launch(backgroundContext) {
            // A previous SystemUI's blank, or a value left from before a reboot.
            secureSettingsRepository.setInt(DualScreenSettings.BOTTOM_BLANK, 0)
            findBottomDisplay()?.let { requestPower(it, Display.STATE_UNKNOWN) }

            val bottomDisplay =
                callbackFlow {
                        val listener =
                            object : DisplayManager.DisplayListener {
                                override fun onDisplayAdded(displayId: Int) {
                                    trySend(findBottomDisplay())
                                }

                                override fun onDisplayRemoved(displayId: Int) {
                                    trySend(findBottomDisplay())
                                }

                                override fun onDisplayChanged(displayId: Int) {}
                            }
                        displayManager.registerDisplayListener(listener, backgroundHandler)
                        trySend(findBottomDisplay())
                        awaitClose { displayManager.unregisterDisplayListener(listener) }
                    }
                    .distinctUntilChanged()

            launch {
                powerInteractor.isAsleep.filter { it }.collect {
                    secureSettingsRepository.setInt(DualScreenSettings.BOTTOM_BLANK, 0)
                }
            }

            combine(
                    secureSettingsRepository.intSetting(DualScreenSettings.BOTTOM_BLANK, 0),
                    bottomDisplay,
                ) { blank, display ->
                    (blank != 0) to display
                }
                .collect { (blank, display) -> apply(blank, display) }
        }
    }

    private suspend fun apply(blank: Boolean, display: Int?) {
        if (display == null) {
            // The bottom screen went away: the display service dropped the request with it.
            blankedDisplayId = Display.INVALID_DISPLAY
            if (blank) secureSettingsRepository.setInt(DualScreenSettings.BOTTOM_BLANK, 0)
            return
        }
        if (blank && blankedDisplayId != display) {
            if (requestPower(display, Display.STATE_OFF)) blankedDisplayId = display
        } else if (!blank) {
            // Always give the control back, even if the blank request looked refused: the
            // display service may still hold it.
            val id = if (blankedDisplayId != Display.INVALID_DISPLAY) blankedDisplayId else display
            requestPower(id, Display.STATE_UNKNOWN)
            blankedDisplayId = Display.INVALID_DISPLAY
        }
    }

    /** The built-in display that isn't the default one. */
    private fun findBottomDisplay(): Int? =
        displayManager.displays
            .firstOrNull {
                it.displayId != Display.DEFAULT_DISPLAY && it.type == Display.TYPE_INTERNAL
            }
            ?.displayId

    private fun requestPower(displayId: Int, state: Int): Boolean =
        try {
            DisplayManagerGlobal.getInstance().requestDisplayPower(displayId, state).also {
                if (!it) Log.w(TAG, "Display $displayId refused power state $state")
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to set the power state of display $displayId", e)
            false
        }

    private companion object {
        const val TAG = "BottomBlank"
    }
}
