/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.content.ContentResolver;
import android.content.pm.ActivityInfo;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.view.Display;

import com.android.server.wm.LaunchParamsController.LaunchParams;
import com.android.server.wm.LaunchParamsController.LaunchParamsModifier;

import java.util.Map;

/**
 * Per-app launch screen for dual-screen devices: an app listed in Settings.Secure
 * {@link #SETTING} (user 0) opens its new tasks on the top screen (the default display) or the
 * bottom one (the other built-in display), wherever it was started from.
 *
 * <p>The value is {@code package=top|bottom} pairs separated by {@code ;}. A launch that asks
 * for a display or display area itself keeps it, a task that already exists stays where it is,
 * and nothing changes when the chosen screen is off. Registered first, so it runs after the
 * default modifiers and only replaces the display area they chose.
 */
final class AppScreenLaunchParamsModifier implements LaunchParamsModifier {
    static final String SETTING = "thoros_app_screens";

    private static final String TOP = "top";
    private static final String BOTTOM = "bottom";

    private static volatile Map<String, String> sScreens = Map.of();

    private final ActivityTaskSupervisor mSupervisor;

    AppScreenLaunchParamsModifier(ActivityTaskSupervisor supervisor) {
        mSupervisor = supervisor;
    }

    /** Starts following the setting, once the settings provider is up. */
    static void start(Context context, Handler handler) {
        final ContentResolver resolver = context.getContentResolver();
        final Runnable update = () -> sScreens = parse(Settings.Secure.getStringForUser(
                resolver, SETTING, UserHandle.USER_SYSTEM));
        resolver.registerContentObserver(Settings.Secure.getUriFor(SETTING), false,
                new ContentObserver(handler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update.run();
                    }
                }, UserHandle.USER_ALL);
        update.run();
    }

    private static Map<String, String> parse(@Nullable String value) {
        if (TextUtils.isEmpty(value)) {
            return Map.of();
        }
        final ArrayMap<String, String> screens = new ArrayMap<>();
        for (String entry : value.split(";")) {
            final int eq = entry.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            final String screen = entry.substring(eq + 1).trim();
            if (TOP.equals(screen) || BOTTOM.equals(screen)) {
                screens.put(entry.substring(0, eq).trim(), screen);
            }
        }
        return screens;
    }

    @Override
    public int onCalculate(@Nullable Task task, @Nullable ActivityInfo.WindowLayout layout,
            @Nullable ActivityRecord activity, @Nullable ActivityRecord source,
            @Nullable ActivityOptions options, @Nullable ActivityStarter.Request request,
            int phase, @NonNull LaunchParams currentParams, @NonNull LaunchParams outParams) {
        final Map<String, String> screens = sScreens;
        if (screens.isEmpty() || activity == null) {
            return RESULT_SKIP;
        }
        final String screen = screens.get(activity.packageName);
        if (screen == null) {
            return RESULT_SKIP;
        }
        // An existing task stays where it is.
        if (task != null && task.hasChild()) {
            return RESULT_SKIP;
        }
        // The caller chose a display.
        if (options != null && (options.getLaunchDisplayId() != INVALID_DISPLAY
                || options.getLaunchTaskDisplayArea() != null)) {
            return RESULT_SKIP;
        }
        // The app itself starting a new task: it knows where it wants it.
        if (source != null && activity.packageName.equals(source.packageName)) {
            return RESULT_SKIP;
        }
        final DisplayContent display = TOP.equals(screen)
                ? mSupervisor.mRootWindowContainer.getDisplayContent(DEFAULT_DISPLAY)
                : findBottomDisplay();
        if (display == null || !display.isReady() || display.isRemoving()) {
            return RESULT_SKIP;
        }
        final TaskDisplayArea area = display.getDefaultTaskDisplayArea();
        if (area == null || area == currentParams.mPreferredTaskDisplayArea) {
            return RESULT_SKIP;
        }
        outParams.set(currentParams);
        outParams.mPreferredTaskDisplayArea = area;
        // The bounds and root task were chosen for the other display.
        outParams.mBounds.setEmpty();
        outParams.mBoundsSet = false;
        outParams.mBoundsSetFromOptions = false;
        outParams.mAppBounds.setEmpty();
        outParams.mPreferredRootTask = null;
        return RESULT_CONTINUE;
    }

    /** The built-in display that isn't the default one. */
    @Nullable
    private DisplayContent findBottomDisplay() {
        final RootWindowContainer root = mSupervisor.mRootWindowContainer;
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            final DisplayContent dc = root.getChildAt(i);
            if (dc.getDisplayId() != DEFAULT_DISPLAY
                    && dc.getDisplayInfo().type == Display.TYPE_INTERNAL) {
                return dc;
            }
        }
        return null;
    }
}
