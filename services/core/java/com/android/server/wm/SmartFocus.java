/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.LayoutParams.TYPE_PRESENTATION;
import static android.view.WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;

/**
 * "Smart focus" for dual-screen devices with per-display focus: a tap on the game's own second
 * screen doesn't take the focus (and so the controller) away from the game.
 *
 * <p>While a window on the default display has the focus, a tap on another display keeps the
 * focus where it is when the touched window is a presentation (an emulator's touch screen, a
 * frontend's second screen) or belongs to the focused app. The touch itself is delivered as
 * usual. On unless Settings.Secure {@link #SETTING} (user 0) is 0.
 */
final class SmartFocus {
    static final String SETTING = "thoros_smart_focus";

    private static volatile boolean sEnabled = true;

    private SmartFocus() {}

    /** Whether a tap on {@code touched} should leave the focus on {@code focused}. */
    static boolean keepsFocus(InputTarget touched, InputTarget focused) {
        if (!sEnabled || touched == null || focused == null) {
            return false;
        }
        if (focused.getDisplayId() != DEFAULT_DISPLAY
                || touched.getDisplayId() == DEFAULT_DISPLAY) {
            return false;
        }
        final WindowState w = touched.getWindowState();
        if (w != null) {
            final int type = w.mAttrs.type;
            if (type == TYPE_PRESENTATION || type == TYPE_PRIVATE_PRESENTATION) {
                return true;
            }
        }
        return touched.getUid() == focused.getUid();
    }

    static void start(Context context, Handler handler) {
        final ContentResolver resolver = context.getContentResolver();
        final Runnable update = () -> sEnabled = Settings.Secure.getIntForUser(resolver, SETTING,
                1, UserHandle.USER_SYSTEM) != 0;
        resolver.registerContentObserver(Settings.Secure.getUriFor(SETTING), false,
                new ContentObserver(handler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update.run();
                    }
                }, UserHandle.USER_ALL);
        update.run();
    }
}
