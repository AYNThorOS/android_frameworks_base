/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.handheld

import android.os.IBinder
import android.os.IServiceCallback
import android.os.RemoteException
import android.os.ServiceManager
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.power.shared.model.ScreenPowerState
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import vendor.ayn.hardware.handheld.ILighting

/**
 * Tells the handheld HAL when the screens go to sleep and wake up, so that the stick lights go with
 * them: they fade out with the screen-off animation as soon as the device starts going to sleep,
 * and come back on once the screen has turned on again. Does nothing on devices without the HAL.
 */
@SysUISingleton
class StickLightsScreenController
@Inject
constructor(
    private val powerInteractor: PowerInteractor,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundContext: CoroutineContext,
) : CoreStartable {

    // The HAL's latest registration. It registers again after a restart, with the screen on.
    private val lighting = MutableStateFlow<ILighting?>(null)

    private val serviceCallback =
        object : IServiceCallback.Stub() {
            override fun onRegistration(name: String, binder: IBinder) {
                lighting.value = ILighting.Stub.asInterface(binder)
            }
        }

    override fun start() {
        applicationScope.launch(backgroundContext) {
            if (!ServiceManager.isDeclared(SERVICE)) return@launch
            try {
                ServiceManager.registerForNotifications(SERVICE, serviceCallback)
            } catch (e: RemoteException) {
                Log.e(TAG, "Failed to watch for $SERVICE", e)
                return@launch
            }

            val screenOn =
                combine(powerInteractor.detailedWakefulness, powerInteractor.screenPowerState) {
                        wakefulness,
                        screen ->
                        wakefulness.isAwake() to screen
                    }
                    // Awake with the screen off is the state before keyguard reports the real one
                    // (or a wake-up that has not turned the screen on yet): wait for it, so that
                    // the lights don't blink while SystemUI starts.
                    .dropWhile { (awake, screen) -> awake && screen == ScreenPowerState.SCREEN_OFF }
                    // Off as soon as the device starts going to sleep; on once the screen has
                    // turned on after waking up. A screen that turns off and on while the device
                    // stays awake (switching between the screens) leaves them as they are.
                    .runningFold(false) { on, (awake, screen) ->
                        when {
                            !awake -> false
                            screen == ScreenPowerState.SCREEN_ON -> true
                            else -> on
                        }
                    }
                    .drop(1)
                    .distinctUntilChanged()

            combine(lighting.filterNotNull(), screenOn, ::Pair).collect { (hal, on) ->
                try {
                    hal.setScreenOn(on)
                } catch (e: RemoteException) {
                    // It registers again when it restarts, and gets the state then.
                    Log.w(TAG, "Failed to set the screen state of the stick lights", e)
                }
            }
        }
    }

    companion object {
        private const val TAG = "StickLightsScreen"
        private val SERVICE = ILighting.DESCRIPTOR + "/default"
    }
}
