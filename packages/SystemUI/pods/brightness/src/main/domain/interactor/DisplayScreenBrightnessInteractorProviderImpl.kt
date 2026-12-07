/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.domain.interactor

import android.content.Context
import android.hardware.display.DisplayManager
import com.android.systemui.brightness.data.repository.ScreenBrightnessDisplayManagerRepository
import com.android.systemui.brightness.shared.BrightnessLog
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.table.TableLogBuffer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Creates one [ScreenBrightnessDisplayManagerRepository] + [ScreenBrightnessInteractorImpl] pair
 * per display, reusing the same brightness info tracking, min/max handling and gamma/linear
 * conversion as the shade display slider.
 */
@SysUISingleton
public class DisplayScreenBrightnessInteractorProviderImpl
@Inject
constructor(
    private val displayManager: DisplayManager,
    @BrightnessLog private val logBuffer: LogBuffer,
    @BrightnessLog private val tableBuffer: TableLogBuffer,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundContext: CoroutineContext,
    @Application private val context: Context,
) : DisplayScreenBrightnessInteractorProvider {

    private val interactors = ConcurrentHashMap<Int, ScreenBrightnessInteractor>()

    override fun forDisplay(displayId: Int): ScreenBrightnessInteractor =
        interactors.computeIfAbsent(displayId) { id ->
            val repository =
                ScreenBrightnessDisplayManagerRepository(
                    displayId = MutableStateFlow(id).asStateFlow(),
                    displayManager = displayManager,
                    logBuffer = logBuffer,
                    tableBuffer = tableBuffer,
                    applicationScope = applicationScope,
                    backgroundContext = backgroundContext,
                    context = context,
                )
            ScreenBrightnessInteractorImpl(repository, applicationScope, tableBuffer)
        }
}
