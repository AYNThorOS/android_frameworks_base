/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.devicestate.DeviceState
import android.hardware.devicestate.DeviceStateManager
import android.hardware.devicestate.DeviceStateRequest
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dualscreen.shared.DualScreenSettings
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Applies [DualScreenSettings.SCREEN_MODE] of the current user by overriding the base device state
 * with the matching state declared in device_state_configuration.xml (looked up by name).
 *
 * The override is owned by the SystemUI process: the system drops it if SystemUI dies, and it is
 * applied again from the setting when SystemUI starts. Does nothing unless
 * [R.bool.config_dualScreenBrightness] is set and the device declares all screen states.
 */
@SuppressLint("MissingPermission") // SystemUI holds CONTROL_DEVICE_STATE.
@SysUISingleton
class DualScreenModeController
@Inject
constructor(
    @Application private val context: Context,
    private val deviceStateManager: DeviceStateManager,
    private val secureSettingsRepository: SecureSettingsRepository,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundContext: CoroutineContext,
    @Background private val backgroundExecutor: Executor,
) : CoreStartable {

    private val lock = Any()
    // Guarded by lock.
    private var activeRequest: DeviceStateRequest? = null

    private val requestCallback =
        object : DeviceStateRequest.Callback {
            override fun onRequestActivated(request: DeviceStateRequest) {
                Log.i(TAG, "Device state ${request.state} active")
            }

            override fun onRequestCanceled(request: DeviceStateRequest) {
                val wasActive =
                    synchronized(lock) {
                        (activeRequest === request).also { if (it) activeRequest = null }
                    }
                if (wasActive) {
                    // E.g. the physical state changed. Keep the setting: it is applied again on the
                    // next change or SystemUI start.
                    Log.w(TAG, "Device state ${request.state} override canceled by the system")
                }
            }
        }

    private val isEnabled: Boolean
        get() = context.resources.getBoolean(R.bool.config_dualScreenBrightness)

    /** Whether screen modes can be switched on this device. */
    val isAvailable: Boolean
        get() = isEnabled && findScreenStates() != null

    override fun start() {
        if (!isEnabled) return
        applicationScope.launch(backgroundContext) {
            secureSettingsRepository
                .intSetting(DualScreenSettings.SCREEN_MODE, DualScreenSettings.SCREEN_MODE_BOTH)
                .collect { applyScreenMode(it) }
        }
    }

    private fun applyScreenMode(mode: Int) {
        val states = findScreenStates()
        if (states == null) {
            Log.w(TAG, "Screen device states not declared, ignoring screen mode $mode")
            return
        }
        val state =
            when (mode) {
                DualScreenSettings.SCREEN_MODE_TOP_ONLY -> states.topOnly
                DualScreenSettings.SCREEN_MODE_BOTTOM_ONLY -> states.bottomOnly
                else -> null
            }
        if (state == null) {
            cancelOverride()
            return
        }

        val request = DeviceStateRequest.newBuilder(state.identifier).build()
        synchronized(lock) { activeRequest = request }
        try {
            deviceStateManager.requestBaseStateOverride(
                request,
                backgroundExecutor,
                requestCallback,
            )
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to request device state ${state.name}", e)
            synchronized(lock) { if (activeRequest === request) activeRequest = null }
        }
    }

    private fun cancelOverride() {
        val hadRequest =
            synchronized(lock) { (activeRequest != null).also { activeRequest = null } }
        // Only cancel our own override: SystemUI may have restarted, which already dropped it.
        if (!hadRequest) return
        try {
            deviceStateManager.cancelBaseStateOverride()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to cancel device state override", e)
        }
    }

    private fun findScreenStates(): ScreenStates? {
        val byName = deviceStateManager.supportedDeviceStates.associateBy { it.name }
        return ScreenStates(
            dual = byName[DualScreenSettings.DEVICE_STATE_DUAL_SCREEN] ?: return null,
            topOnly = byName[DualScreenSettings.DEVICE_STATE_TOP_SCREEN_ONLY] ?: return null,
            bottomOnly = byName[DualScreenSettings.DEVICE_STATE_BOTTOM_SCREEN_ONLY] ?: return null,
        )
    }

    private data class ScreenStates(
        val dual: DeviceState,
        val topOnly: DeviceState,
        val bottomOnly: DeviceState,
    )

    private companion object {
        const val TAG = "DualScreenMode"
    }
}
