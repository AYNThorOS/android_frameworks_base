/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen

import com.android.systemui.CoreStartable
import com.android.systemui.dualscreen.domain.interactor.DualScreenBrightnessInteractor
import com.android.systemui.dualscreen.qs.BottomScreenTile
import com.android.systemui.dualscreen.qs.ForceLandscapeTile
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.res.R
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

/**
 * Support for devices with two internal screens. Everything is inert unless
 * [R.bool.config_dualScreenBrightness] is set.
 */
@Module
interface DualScreenModule {
    @Binds
    @IntoMap
    @ClassKey(DualScreenModeController::class)
    fun bindDualScreenModeController(impl: DualScreenModeController): CoreStartable

    @Binds
    @IntoMap
    @ClassKey(BottomBlankController::class)
    fun bindBottomBlankController(impl: BottomBlankController): CoreStartable

    @Binds
    @IntoMap
    @ClassKey(DualScreenBrightnessInteractor::class)
    fun bindDualScreenBrightnessInteractor(impl: DualScreenBrightnessInteractor): CoreStartable

    /** Inject BottomScreenTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(BottomScreenTile.TILE_SPEC)
    fun bindBottomScreenTile(bottomScreenTile: BottomScreenTile): QSTileImpl<*>

    /** Inject ForceLandscapeTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(ForceLandscapeTile.TILE_SPEC)
    fun bindForceLandscapeTile(forceLandscapeTile: ForceLandscapeTile): QSTileImpl<*>

    companion object {
        @Provides
        @IntoMap
        @StringKey(BottomScreenTile.TILE_SPEC)
        fun provideBottomScreenTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(BottomScreenTile.TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_qs_bottom_screen,
                        labelRes = R.string.quick_settings_bottom_screen_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.DISPLAY,
            )

        @Provides
        @IntoMap
        @StringKey(ForceLandscapeTile.TILE_SPEC)
        fun provideForceLandscapeTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(ForceLandscapeTile.TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_qs_force_landscape,
                        labelRes = R.string.quick_settings_force_landscape_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.DISPLAY,
            )
    }
}
