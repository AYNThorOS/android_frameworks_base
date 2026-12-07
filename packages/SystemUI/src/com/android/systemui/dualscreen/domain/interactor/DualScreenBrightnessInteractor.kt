/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.domain.interactor

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.BrightnessInfo
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.android.settingslib.display.BrightnessUtils
import com.android.systemui.CoreStartable
import com.android.systemui.brightness.domain.interactor.DisplayScreenBrightnessInteractorProvider
import com.android.systemui.brightness.domain.interactor.ScreenBrightnessInteractor
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.dualscreen.shared.DualScreenSettings
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The two internal displays that get their own brightness slider. */
data class DualScreenDisplays(val top: Int, val bottom: Int) {
    /** Returns the display linked to [displayId], or null if it isn't one of the two. */
    fun other(displayId: Int): Int? =
        when (displayId) {
            top -> bottom
            bottom -> top
            else -> null
        }
}

/**
 * Brightness of devices with two internal screens (enabled with
 * [R.bool.config_dualScreenBrightness]).
 *
 * Reading is delegated to per-display [ScreenBrightnessInteractor]s. Writing goes through a single
 * serial queue so that, when the sliders are linked ([DualScreenSettings.BRIGHTNESS_LINK]), the
 * other screen can be set to the same luminance right after the dragged one was committed:
 * * while dragging, the other screen keeps the slider distance it had when the drag started;
 * * when the drag ends with manual brightness, the other screen gets the same nits as the dragged
 *   one through [DisplayManager.BRIGHTNESS_UNIT_NITS] (falls back to the slider position if a
 *   screen has no nits mapping);
 * * with auto-brightness on, the bottom screen follows the top screen's (automatic) brightness at
 *   the same slider position, as the framework doesn't expose a nits conversion for arbitrary
 *   brightness values.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("MissingPermission")
@SysUISingleton
class DualScreenBrightnessInteractor
@Inject
constructor(
    @Application context: Context,
    displayRepository: DisplayRepository,
    private val secureSettingsRepository: SecureSettingsRepository,
    private val displayManager: DisplayManager,
    private val brightnessInteractorProvider: DisplayScreenBrightnessInteractorProvider,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundContext: CoroutineContext,
) : CoreStartable {

    val isEnabled: Boolean = context.resources.getBoolean(R.bool.config_dualScreenBrightness)

    /** The two internal screens while both are enabled, null otherwise. */
    val dualScreenDisplays: StateFlow<DualScreenDisplays?> =
        if (isEnabled) {
            displayRepository.displays
                .map { it.toDualScreenDisplays() }
                .distinctUntilChanged()
                .stateIn(
                    applicationScope,
                    SharingStarted.WhileSubscribed(),
                    displayRepository.displays.value.toDualScreenDisplays(),
                )
        } else {
            MutableStateFlow(null)
        }

    /** Whether moving one slider also moves the other one. */
    val isLinked: StateFlow<Boolean> =
        if (isEnabled) {
            secureSettingsRepository
                .boolSetting(
                    DualScreenSettings.BRIGHTNESS_LINK,
                    DualScreenSettings.BRIGHTNESS_LINK_DEFAULT,
                )
                .stateIn(
                    applicationScope,
                    SharingStarted.WhileSubscribed(),
                    DualScreenSettings.BRIGHTNESS_LINK_DEFAULT,
                )
        } else {
            MutableStateFlow(DualScreenSettings.BRIGHTNESS_LINK_DEFAULT)
        }

    suspend fun setLinked(linked: Boolean) {
        secureSettingsRepository.setBoolean(DualScreenSettings.BRIGHTNESS_LINK, linked)
    }

    private val interactors = ConcurrentHashMap<Int, ScreenBrightnessInteractor>()

    /** Returns the interactor driving the slider of [displayId]. */
    fun forDisplay(displayId: Int): ScreenBrightnessInteractor =
        interactors.computeIfAbsent(displayId) { id ->
            LinkableScreenBrightnessInteractor(brightnessInteractorProvider.forDisplay(id), id)
        }

    private sealed interface Request {
        data class Adjust(
            val displayId: Int,
            val brightness: GammaBrightness,
            val permanent: Boolean,
        ) : Request

        object FollowTop : Request
    }

    private val requests = Channel<Request>(Channel.UNLIMITED)

    // Only accessed from the request loop.
    private var dragDisplayId: Int? = null
    private var lastAdjustUptimeMillis = 0L
    private var dragGammaOffset = 0
    private val dragInfo = mutableMapOf<Int, BrightnessInfo>()

    init {
        if (isEnabled) {
            applicationScope.launch(backgroundContext) {
                for (request in requests) {
                    try {
                        when (request) {
                            is Request.Adjust -> adjust(request)
                            Request.FollowTop -> followTop()
                        }
                    } catch (e: RuntimeException) {
                        Log.e(TAG, "Failed to apply $request", e)
                    }
                }
            }
        }
    }

    /**
     * While linked with auto-brightness on, make the bottom screen follow the brightness the top
     * screen gets from the light sensor. Only listens to brightness changes of the top display, and
     * only in that state.
     */
    override fun start() {
        if (!isEnabled) return
        applicationScope.launch {
            combine(isLinked, dualScreenDisplays) { linked, displays ->
                    displays.takeIf { linked }
                }
                .distinctUntilChanged()
                .flatMapLatest { displays ->
                    if (displays == null) {
                        emptyFlow<GammaBrightness>()
                    } else {
                        val top = brightnessInteractorProvider.forDisplay(displays.top)
                        top.isAutoBrightnessEnabledFlow.flatMapLatest { auto ->
                            if (auto) top.gammaBrightness else emptyFlow<GammaBrightness>()
                        }
                    }
                }
                .collect { requests.trySend(Request.FollowTop) }
        }
    }

    private fun adjust(request: Request.Adjust) {
        val source = request.displayId
        lastAdjustUptimeMillis = SystemClock.uptimeMillis()
        val other = if (isLinked.value) dualScreenDisplays.value?.other(source) else null

        if (dragDisplayId != source) {
            // New gesture: cache the ranges and remember how far apart the two sliders are, so the
            // other slider keeps its relative position while this one is dragged.
            dragDisplayId = source
            dragInfo.clear()
            brightnessInfo(source)?.let { dragInfo[source] = it }
            other?.let { id -> brightnessInfo(id)?.let { dragInfo[id] = it } }
            val sourceInfo = dragInfo[source]
            val otherInfo = other?.let { dragInfo[it] }
            dragGammaOffset =
                if (sourceInfo != null && otherInfo != null) {
                    otherInfo.gamma() - sourceInfo.gamma()
                } else {
                    0
                }
        }

        val sourceInfo = dragInfo[source]
        if (sourceInfo != null) {
            setBrightness(source, request.brightness.value, sourceInfo, request.permanent)
            val otherInfo = other?.let { dragInfo[it] }
            if (other != null && otherInfo != null) {
                val matchedNits =
                    request.permanent && !isAutoBrightnessEnabled() && setSameNits(source, other)
                if (!matchedNits) {
                    setBrightness(
                        other,
                        request.brightness.value + dragGammaOffset,
                        otherInfo,
                        request.permanent,
                    )
                }
            }
        }

        if (request.permanent) {
            dragDisplayId = null
            dragInfo.clear()
        }
    }

    private fun followTop() {
        if (
            dragDisplayId != null &&
                SystemClock.uptimeMillis() - lastAdjustUptimeMillis < DRAG_TIMEOUT_MILLIS
        ) {
            // The user is dragging a slider: that one drives both screens.
            return
        }
        // A drag that never ended (e.g. the panel went away mid-drag) doesn't block following.
        dragDisplayId = null
        dragInfo.clear()
        if (!isLinked.value) return
        val displays = dualScreenDisplays.value ?: return
        val topInfo = brightnessInfo(displays.top) ?: return
        val bottomInfo = brightnessInfo(displays.bottom) ?: return
        val gamma = topInfo.gamma()
        if (abs(gamma - bottomInfo.gamma()) <= FOLLOW_GAMMA_TOLERANCE) return
        setBrightness(displays.bottom, gamma, bottomInfo, permanent = true)
    }

    private fun isAutoBrightnessEnabled(): Boolean {
        val top = dualScreenDisplays.value?.top ?: Display.DEFAULT_DISPLAY
        return brightnessInteractorProvider.forDisplay(top).isAutoBrightnessEnabledFlow.value
    }

    /** Sets [target] to the luminance [source] has now. Returns false if nits aren't supported. */
    private fun setSameNits(source: Int, target: Int): Boolean {
        return try {
            val nits = displayManager.getBrightness(source, DisplayManager.BRIGHTNESS_UNIT_NITS)
            if (nits >= 0f) {
                displayManager.setBrightness(target, nits, DisplayManager.BRIGHTNESS_UNIT_NITS)
                true
            } else {
                false
            }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Brightness in nits unsupported for displays $source/$target", e)
            false
        }
    }

    private fun setBrightness(
        displayId: Int,
        gamma: Int,
        info: BrightnessInfo,
        permanent: Boolean,
    ) {
        val linear =
            BrightnessUtils.convertGammaToLinearFloat(
                gamma.coerceIn(BrightnessUtils.GAMMA_SPACE_MIN, BrightnessUtils.GAMMA_SPACE_MAX),
                info.brightnessMinimum,
                info.brightnessMaximum,
            )
        if (permanent) {
            displayManager.setBrightness(displayId, linear)
        } else {
            displayManager.setTemporaryBrightness(displayId, linear)
        }
    }

    private fun brightnessInfo(displayId: Int): BrightnessInfo? =
        displayManager.getDisplay(displayId)?.brightnessInfo

    private fun BrightnessInfo.gamma(): Int =
        BrightnessUtils.convertLinearToGammaFloat(brightness, brightnessMinimum, brightnessMaximum)

    private fun Set<Display>.toDualScreenDisplays(): DualScreenDisplays? {
        val internal = filter { it.type == Display.TYPE_INTERNAL }.map { it.displayId }.sorted()
        if (internal.size != 2 || internal[0] != Display.DEFAULT_DISPLAY) return null
        return DualScreenDisplays(top = internal[0], bottom = internal[1])
    }

    /** Reads through [delegate]; routes writes through the serial request queue. */
    private inner class LinkableScreenBrightnessInteractor(
        private val delegate: ScreenBrightnessInteractor,
        private val displayId: Int,
    ) : ScreenBrightnessInteractor by delegate {
        override suspend fun setTemporaryBrightness(gammaBrightness: GammaBrightness) {
            requests.trySend(Request.Adjust(displayId, gammaBrightness, permanent = false))
        }

        override suspend fun setBrightness(gammaBrightness: GammaBrightness) {
            requests.trySend(Request.Adjust(displayId, gammaBrightness, permanent = true))
        }
    }

    private companion object {
        const val TAG = "DualScreenBrightness"
        // About 0.1% of the slider: ignore rounding differences.
        const val FOLLOW_GAMMA_TOLERANCE = 64
        const val DRAG_TIMEOUT_MILLIS = 5_000L
    }
}
