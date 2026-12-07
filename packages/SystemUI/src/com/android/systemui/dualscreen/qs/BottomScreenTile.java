/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.qs;

import static com.android.internal.logging.MetricsLogger.VIEW_UNKNOWN;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.widget.Switch;

import androidx.annotation.Nullable;

import com.android.internal.logging.MetricsLogger;
import com.android.systemui.animation.Expandable;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.dualscreen.DualScreenModeController;
import com.android.systemui.dualscreen.shared.DualScreenSettings;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.qs.QSTile.BooleanState;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.qs.QSHost;
import com.android.systemui.qs.QsEventLogger;
import com.android.systemui.qs.UserSettingObserver;
import com.android.systemui.qs.logging.QSLogger;
import com.android.systemui.qs.tileimpl.QSTileImpl;
import com.android.systemui.res.R;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.util.settings.SecureSettings;

import javax.inject.Inject;

/**
 * Quick settings tile: bottom screen. On while the bottom screen is on, off in top screen only
 * mode. Writes {@link DualScreenSettings#SCREEN_MODE}, applied by {@link DualScreenModeController}.
 */
public class BottomScreenTile extends QSTileImpl<BooleanState> {

    public static final String TILE_SPEC = "bottom_screen";

    private final DualScreenModeController mDualScreenModeController;
    private final UserSettingObserver mSetting;

    @Inject
    public BottomScreenTile(
            QSHost host,
            QsEventLogger uiEventLogger,
            @Background Looper backgroundLooper,
            @Main Handler mainHandler,
            FalsingManager falsingManager,
            MetricsLogger metricsLogger,
            StatusBarStateController statusBarStateController,
            ActivityStarter activityStarter,
            QSLogger qsLogger,
            UserTracker userTracker,
            SecureSettings secureSettings,
            DualScreenModeController dualScreenModeController
    ) {
        super(host, uiEventLogger, backgroundLooper, mainHandler, falsingManager, metricsLogger,
                statusBarStateController, activityStarter, qsLogger);
        mDualScreenModeController = dualScreenModeController;
        mSetting = new UserSettingObserver(secureSettings, mHandler,
                DualScreenSettings.SCREEN_MODE, userTracker.getUserId(),
                DualScreenSettings.SCREEN_MODE_BOTH) {
            @Override
            protected void handleValueChanged(int value, boolean observedChange) {
                // mHandler is the background handler so calling this is OK
                handleRefreshState(value);
            }
        };
    }

    @Override
    public boolean isAvailable() {
        return mDualScreenModeController.isAvailable();
    }

    @Override
    public BooleanState newTileState() {
        return new BooleanState();
    }

    @Override
    protected void handleDestroy() {
        super.handleDestroy();
        mSetting.setListening(false);
    }

    @Override
    public void handleSetListening(boolean listening) {
        super.handleSetListening(listening);
        mSetting.setListening(listening);
    }

    @Override
    protected void handleUserSwitch(int newUserId) {
        mSetting.setUserId(newUserId);
        handleRefreshState(mSetting.getValue());
    }

    @Override
    protected void handleClick(@Nullable Expandable expandable) {
        mSetting.setValue(mState.value
                ? DualScreenSettings.SCREEN_MODE_TOP_ONLY
                : DualScreenSettings.SCREEN_MODE_BOTH);
    }

    @Override
    public Intent getLongClickIntent() {
        return new Intent(Settings.ACTION_DISPLAY_SETTINGS);
    }

    @Override
    public CharSequence getTileLabel() {
        return mContext.getString(R.string.quick_settings_bottom_screen_label);
    }

    @Override
    protected void handleUpdateState(BooleanState state, Object arg) {
        final int mode = arg instanceof Integer ? (Integer) arg : mSetting.getValue();
        state.value = mode != DualScreenSettings.SCREEN_MODE_TOP_ONLY;
        state.state = state.value ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
        state.label = mContext.getString(R.string.quick_settings_bottom_screen_label);
        state.secondaryLabel = mode == DualScreenSettings.SCREEN_MODE_BOTTOM_ONLY
                ? mContext.getString(R.string.quick_settings_bottom_screen_only)
                : null;
        state.icon = maybeLoadResourceIcon(R.drawable.ic_qs_bottom_screen);
        state.expandedAccessibilityClassName = Switch.class.getName();
        state.contentDescription = state.label;
    }

    @Override
    public int getMetricsCategory() {
        return VIEW_UNKNOWN;
    }
}
