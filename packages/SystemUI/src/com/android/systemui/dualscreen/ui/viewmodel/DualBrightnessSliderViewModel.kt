/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.ui.viewmodel

import com.android.systemui.brightness.domain.interactor.BrightnessMirrorShowingInteractor
import com.android.systemui.brightness.domain.interactor.BrightnessPolicyEnforcementInteractor
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.classifier.domain.interactor.FalsingInteractor
import com.android.systemui.dualscreen.domain.interactor.DualScreenBrightnessInteractor
import com.android.systemui.dualscreen.domain.interactor.DualScreenDisplays
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.settings.brightness.ui.BrightnessWarningToast
import com.google.android.msdl.domain.MSDLPlayer
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * View model for the brightness area of Quick Settings on devices with two internal screens: one
 * [BrightnessSliderViewModel] per screen plus the link toggle.
 */
class DualBrightnessSliderViewModel
@AssistedInject
constructor(
    private val interactor: DualScreenBrightnessInteractor,
    private val brightnessPolicyEnforcementInteractor: BrightnessPolicyEnforcementInteractor,
    private val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    private val brightnessMirrorShowingInteractorLazy: Lazy<BrightnessMirrorShowingInteractor>,
    private val falsingInteractor: FalsingInteractor,
    private val brightnessWarningToast: BrightnessWarningToast,
    private val imageLoader: ImageLoader,
    private val msdlPlayer: MSDLPlayer,
    @Assisted private val supportsMirroring: Boolean,
) : HydratedActivatable() {

    /** The screens to show a slider for, or null to show the regular single slider. */
    val displays: DualScreenDisplays? by interactor.dualScreenDisplays.hydratedStateOf()

    val isLinked: Boolean by interactor.isLinked.hydratedStateOf()

    suspend fun setLinked(linked: Boolean) {
        interactor.setLinked(linked)
    }

    /** Creates the slider view model of [displayId], sharing everything but the interactor. */
    fun createSliderViewModel(displayId: Int): BrightnessSliderViewModel =
        BrightnessSliderViewModel(
            screenBrightnessInteractor = interactor.forDisplay(displayId),
            brightnessPolicyEnforcementInteractor = brightnessPolicyEnforcementInteractor,
            hapticsViewModelFactory = hapticsViewModelFactory,
            brightnessMirrorShowingInteractorLazy = brightnessMirrorShowingInteractorLazy,
            falsingInteractor = falsingInteractor,
            supportsMirroring = supportsMirroring,
            brightnessWarningToast = brightnessWarningToast,
            imageLoader = imageLoader,
            msdlPlayer = msdlPlayer,
        )

    @AssistedFactory
    interface Factory {
        fun create(supportsMirroring: Boolean): DualBrightnessSliderViewModel
    }
}
