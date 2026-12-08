/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.handheld

import com.android.systemui.CoreStartable
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

/** Support for handheld game consoles with the vendor.ayn.hardware.handheld HAL. */
@Module
interface HandheldModule {
    @Binds
    @IntoMap
    @ClassKey(StickLightsScreenController::class)
    fun bindStickLightsScreenController(impl: StickLightsScreenController): CoreStartable
}
