/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.dualscreen.qs;

import static com.android.internal.logging.MetricsLogger.VIEW_UNKNOWN;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.service.quicksettings.Tile;
import android.widget.Switch;

import androidx.annotation.Nullable;

import com.android.internal.logging.MetricsLogger;
import com.android.systemui.animation.Expandable;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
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
import com.android.systemui.util.settings.SecureSettings;

import javax.inject.Inject;

/**
 * Quick settings tile: force landscape. On: apps' fixed orientations are ignored (games keep
 * theirs), so portrait-only apps fill the landscape screens. Writes Settings.Secure
 * {@link #SETTING} of user 0, applied by the window manager (WindowManagerConstants); Thor
 * Center's Displays pane and quick panel write the same setting.
 */
public class ForceLandscapeTile extends QSTileImpl<BooleanState> {

    public static final String TILE_SPEC = "force_landscape";

    private static final String SETTING = "thoros_force_landscape";

    private static final String ACTION_THOR_CENTER = "org.thoros.center.action.OPEN";
    private static final String EXTRA_PANE = "org.thoros.center.extra.PANE";

    private final UserSettingObserver mSetting;

    @Inject
    public ForceLandscapeTile(
            QSHost host,
            QsEventLogger uiEventLogger,
            @Background Looper backgroundLooper,
            @Main Handler mainHandler,
            FalsingManager falsingManager,
            MetricsLogger metricsLogger,
            StatusBarStateController statusBarStateController,
            ActivityStarter activityStarter,
            QSLogger qsLogger,
            SecureSettings secureSettings
    ) {
        super(host, uiEventLogger, backgroundLooper, mainHandler, falsingManager, metricsLogger,
                statusBarStateController, activityStarter, qsLogger);
        // A device-wide setting: always user 0, like the window manager reads it.
        mSetting = new UserSettingObserver(secureSettings, mHandler, SETTING,
                UserHandle.USER_SYSTEM, 0) {
            @Override
            protected void handleValueChanged(int value, boolean observedChange) {
                // mHandler is the background handler so calling this is OK
                handleRefreshState(value);
            }
        };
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
        handleRefreshState(mSetting.getValue());
    }

    @Override
    protected void handleClick(@Nullable Expandable expandable) {
        mSetting.setValue(mState.value ? 0 : 1);
    }

    @Override
    public Intent getLongClickIntent() {
        return new Intent(ACTION_THOR_CENTER).putExtra(EXTRA_PANE, "displays");
    }

    @Override
    public CharSequence getTileLabel() {
        return mContext.getString(R.string.quick_settings_force_landscape_label);
    }

    @Override
    protected void handleUpdateState(BooleanState state, Object arg) {
        final int value = arg instanceof Integer ? (Integer) arg : mSetting.getValue();
        state.value = value != 0;
        state.state = state.value ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
        state.label = mContext.getString(R.string.quick_settings_force_landscape_label);
        state.secondaryLabel = mContext.getString(state.value
                ? R.string.quick_settings_force_landscape_on
                : R.string.quick_settings_force_landscape_off);
        state.icon = maybeLoadResourceIcon(R.drawable.ic_qs_force_landscape);
        state.expandedAccessibilityClassName = Switch.class.getName();
        state.contentDescription = state.label;
    }

    @Override
    public int getMetricsCategory() {
        return VIEW_UNKNOWN;
    }
}
