/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.ui.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dualscreen.domain.interactor.DualScreenDisplays
import com.android.systemui.dualscreen.ui.viewmodel.DualBrightnessSliderViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.ui.compose.borderOnFocus
import com.android.systemui.res.R
import kotlinx.coroutines.launch

/**
 * Two stacked brightness sliders ("Top" and "Bottom") and, next to them, a toggle that links them.
 * Each slider is the regular [BrightnessSliderContainer] (mirror, haptics, policy, falsing) bound
 * to its own display. Only the top slider shows the auto-brightness toggle.
 */
@Composable
fun DualBrightnessSliderContainer(
    viewModel: DualBrightnessSliderViewModel,
    displays: DualScreenDisplays,
    containerColors: ContainerColors,
    modifier: Modifier = Modifier,
    dimensions: BrightnessSliderDimensions = BrightnessSliderDimensions.Default,
) {
    val topViewModel =
        rememberViewModel(traceName = "DualBrightnessSlider.top", key = displays.top) {
            viewModel.createSliderViewModel(displays.top)
        }
    val bottomViewModel =
        rememberViewModel(traceName = "DualBrightnessSlider.bottom", key = displays.bottom) {
            viewModel.createSliderViewModel(displays.bottom)
        }
    val coroutineScope = rememberCoroutineScope()

    Layout(
        content = {
            Column {
                LabeledBrightnessSlider(
                    viewModel = topViewModel,
                    label = stringResource(R.string.dual_brightness_top_label),
                    accessibilityLabel = stringResource(R.string.accessibility_dual_brightness_top),
                    showAutoBrightnessToggle = true,
                    containerColors = containerColors,
                    dimensions = dimensions,
                )
                LabeledBrightnessSlider(
                    viewModel = bottomViewModel,
                    label = stringResource(R.string.dual_brightness_bottom_label),
                    accessibilityLabel =
                        stringResource(R.string.accessibility_dual_brightness_bottom),
                    showAutoBrightnessToggle = false,
                    containerColors = containerColors,
                    dimensions = dimensions,
                )
            }
            BrightnessLinkButton(
                linked = viewModel.isLinked,
                onLinkedChange = { linked ->
                    coroutineScope.launch { viewModel.setLinked(linked) }
                },
                modifier = Modifier.padding(vertical = dimensions.verticalPadding),
            )
        },
        modifier = modifier.sysuiResTag("dual_brightness_slider"),
    ) { measurables, constraints ->
        // The link toggle is as tall as both sliders together.
        val buttonWidth = LinkButtonWidth.roundToPx()
        val gap = LinkButtonGap.roundToPx()
        val slidersConstraints =
            if (constraints.hasBoundedWidth) {
                val width = (constraints.maxWidth - buttonWidth - gap).coerceAtLeast(0)
                constraints.copy(minWidth = width, maxWidth = width)
            } else {
                constraints.copy(minWidth = 0)
            }
        val sliders = measurables[0].measure(slidersConstraints)
        val button = measurables[1].measure(Constraints.fixed(buttonWidth, sliders.height))
        val width = constraints.constrainWidth(sliders.width + gap + buttonWidth)
        val height = constraints.constrainHeight(sliders.height)
        layout(width, height) {
            sliders.placeRelative(0, 0)
            button.placeRelative(width - buttonWidth, 0)
        }
    }
}

@Composable
private fun LabeledBrightnessSlider(
    viewModel: BrightnessSliderViewModel,
    label: String,
    accessibilityLabel: String,
    showAutoBrightnessToggle: Boolean,
    containerColors: ContainerColors,
    dimensions: BrightnessSliderDimensions,
) {
    Box(Modifier.fillMaxWidth()) {
        BrightnessSliderContainer(
            viewModel = viewModel,
            containerColors = containerColors,
            dimensions = dimensions,
            accessibilityLabel = accessibilityLabel,
            showAutoBrightnessToggle = showAutoBrightnessToggle,
        )

        // The label sits at the start of the active track; hide it when the track is too short.
        val gamma = viewModel.currentBrightness.value
        val min = viewModel.minBrightness.value
        val max = viewModel.maxBrightness.value
        val fraction = if (max > min) (gamma - min).toFloat() / (max - min) else 0f
        if (gamma >= min && fraction >= LabelMinFraction) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.labelLarge,
                modifier =
                    Modifier.align(Alignment.CenterStart)
                        .padding(start = LabelStartPadding)
                        .clearAndSetSemantics {},
            )
        }
    }
}

@Composable
private fun BrightnessLinkButton(
    linked: Boolean,
    onLinkedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backgroundColor by
        animateColorAsState(
            targetValue =
                if (linked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    LocalAndroidColorScheme.current.surfaceEffect1
                },
            label = "BrightnessLinkBackground",
        )
    val iconTint by
        animateColorAsState(
            targetValue =
                if (linked) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            label = "BrightnessLinkIcon",
        )
    val description = stringResource(R.string.accessibility_dual_brightness_link)

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .borderOnFocus(
                    color = MaterialTheme.colorScheme.secondary,
                    cornerSize = CornerSize(percent = 50),
                )
                .clip(CircleShape)
                .background(backgroundColor)
                .semantics { contentDescription = description }
                .toggleable(value = linked, role = Role.Switch, onValueChange = onLinkedChange)
                .sysuiResTag("dual_brightness_link"),
    ) {
        Icon(
            painter =
                painterResource(
                    if (linked) R.drawable.ic_brightness_link else R.drawable.ic_brightness_link_off
                ),
            contentDescription = null,
            tint = iconTint,
        )
    }
}

private val LinkButtonWidth = 52.dp
private val LinkButtonGap = 10.dp
private val LabelStartPadding = 16.dp
private const val LabelMinFraction = 0.22f
