/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.Display;

/**
 * Shows the IME of apps on the default display on the device's other built-in display, for
 * dual-screen devices ("Keyboard on bottom screen"). Off unless Settings.Secure
 * {@link #SETTING} (user 0) is 1. When the other screen is switched off it has no logical
 * display, and the IME stays with the app.
 *
 * <p>Read by InputMethodManagerService, which decides the display the IME is shown on, and by
 * DisplayContent, which picks the insets control target that shows it.
 */
public final class ImeDisplayRedirect {
    public static final String SETTING = "thoros_ime_on_secondary_display";

    private static volatile int sDisplayId = INVALID_DISPLAY;

    private ImeDisplayRedirect() {}

    /**
     * Returns the display that shows the IME for an input target on {@code displayId}, or
     * {@link Display#INVALID_DISPLAY} if the IME isn't redirected.
     */
    public static int getRedirectFor(int displayId) {
        return displayId == DEFAULT_DISPLAY ? sDisplayId : INVALID_DISPLAY;
    }

    /** Whether {@code displayId} currently shows the IME of the default display. */
    public static boolean isRedirectDisplay(int displayId) {
        return displayId != INVALID_DISPLAY && displayId == sDisplayId;
    }

    static void start(Context context, Handler handler) {
        final ContentResolver resolver = context.getContentResolver();
        final DisplayManager displayManager = context.getSystemService(DisplayManager.class);
        if (displayManager == null) {
            return;
        }
        final Runnable update = () -> {
            final boolean enabled = Settings.Secure.getIntForUser(resolver, SETTING, 0,
                    UserHandle.USER_SYSTEM) != 0;
            int displayId = INVALID_DISPLAY;
            if (enabled) {
                for (Display display : displayManager.getDisplays()) {
                    if (display.getDisplayId() != DEFAULT_DISPLAY
                            && display.getType() == Display.TYPE_INTERNAL) {
                        displayId = display.getDisplayId();
                        break;
                    }
                }
            }
            sDisplayId = displayId;
        };
        resolver.registerContentObserver(Settings.Secure.getUriFor(SETTING), false,
                new ContentObserver(handler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update.run();
                    }
                }, UserHandle.USER_ALL);
        displayManager.registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
                update.run();
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                update.run();
            }

            @Override
            public void onDisplayChanged(int displayId) {}
        }, handler);
        update.run();
        ImeScreenWake.start(context);
    }
}
