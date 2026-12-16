/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import static android.view.Display.DEFAULT_DISPLAY;

import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Slog;
import android.view.Display;

import com.android.internal.os.BackgroundThread;

/**
 * "Turn the bottom screen on for typing", with {@link ImeDisplayRedirect}: when an app on the
 * default display asks for the IME while the other built-in screen is blanked
 * (thoros_bottom_blank, applied by SystemUI) or switched off (thoros_screen_mode top only), that
 * screen comes on, and goes back as it was when the IME is hidden again. Off unless
 * {@link ImeDisplayRedirect#SETTING} is 1; {@link #SETTING} (default 1) turns it off.
 *
 * <p>{@link #onImeRequested} is called by ImeInsetsSourceProvider with the WM lock held: it only
 * posts. The rest runs on the background thread. Settings are only put back if they still have
 * the value set here, so a change by the user meanwhile wins.
 */
final class ImeScreenWake {
    private static final String TAG = "ImeScreenWake";

    static final String SETTING = "thoros_keyboard_wakes_bottom";
    private static final String BOTTOM_BLANK = "thoros_bottom_blank";
    private static final String SCREEN_MODE = "thoros_screen_mode";
    private static final int SCREEN_MODE_BOTH = 0;
    private static final int SCREEN_MODE_TOP_ONLY = 1;

    /** A hide followed by a show within this (moving between fields) keeps the screen on. */
    private static final long RESTORE_DELAY_MS = 1500;
    /** Turning a screen on moves the focus around: hides meanwhile don't count. */
    private static final long WAKE_GRACE_MS = 3000;
    /** The other screen's home takes the focus when it comes back; then the app takes it back. */
    private static final long REFOCUS_DELAY_MS = 800;

    private static volatile boolean sRequested;
    private static Handler sHandler;

    // Only touched on sHandler's thread.
    private static Context sContext;
    private static boolean sWokeBlank;
    private static boolean sWokeScreen;
    private static boolean sAwaitingScreen;
    private static long sWokeAt;

    private static final Runnable sRestore = ImeScreenWake::restore;
    private static final Runnable sRefocus = ImeScreenWake::refocus;

    private ImeScreenWake() {}

    static void start(Context context) {
        final Handler handler = new Handler(BackgroundThread.getHandler().getLooper());
        handler.post(() -> {
            sContext = context;
            final DisplayManager dm = context.getSystemService(DisplayManager.class);
            if (dm != null) {
                dm.registerDisplayListener(new DisplayManager.DisplayListener() {
                    @Override
                    public void onDisplayAdded(int displayId) {
                        if (sAwaitingScreen && displayId != DEFAULT_DISPLAY) {
                            sAwaitingScreen = false;
                            sHandler.removeCallbacks(sRefocus);
                            sHandler.postDelayed(sRefocus, REFOCUS_DELAY_MS);
                        }
                    }

                    @Override
                    public void onDisplayRemoved(int displayId) {}

                    @Override
                    public void onDisplayChanged(int displayId) {}
                }, handler);
            }
            // SystemUI unblanks on sleep: nothing is put back after it.
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    forget();
                }
            }, new IntentFilter(Intent.ACTION_SCREEN_OFF), null, handler,
                    Context.RECEIVER_NOT_EXPORTED);
            sHandler = handler;
        });
    }

    /**
     * The IME input target of {@code displayId} asks for the IME ({@code visible}) or not. Called
     * with the WM lock held.
     */
    static void onImeRequested(int displayId, boolean visible) {
        final Handler handler = sHandler;
        if (displayId != DEFAULT_DISPLAY || handler == null || sRequested == visible) {
            return;
        }
        sRequested = visible;
        handler.post(visible ? ImeScreenWake::onShow : ImeScreenWake::onHide);
    }

    private static void onShow() {
        sHandler.removeCallbacks(sRestore);
        if (sWokeBlank || sWokeScreen) {
            return;
        }
        final ContentResolver cr = sContext.getContentResolver();
        if (getInt(cr, ImeDisplayRedirect.SETTING, 0) == 0 || getInt(cr, SETTING, 1) == 0) {
            return;
        }
        final KeyguardManager km = sContext.getSystemService(KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) {
            return;
        }
        final int mode = getInt(cr, SCREEN_MODE, SCREEN_MODE_BOTH);
        if (mode == SCREEN_MODE_TOP_ONLY) {
            sWokeScreen = true;
            sAwaitingScreen = true;
            sWokeAt = SystemClock.uptimeMillis();
            putInt(cr, SCREEN_MODE, SCREEN_MODE_BOTH);
            Slog.i(TAG, "Bottom screen on for the keyboard");
        } else if (mode == SCREEN_MODE_BOTH && getInt(cr, BOTTOM_BLANK, 0) != 0) {
            sWokeBlank = true;
            sWokeAt = SystemClock.uptimeMillis();
            putInt(cr, BOTTOM_BLANK, 0);
            Slog.i(TAG, "Bottom screen unblanked for the keyboard");
        }
    }

    private static void onHide() {
        if (!sWokeBlank && !sWokeScreen) {
            return;
        }
        sHandler.removeCallbacks(sRestore);
        final long grace = sWokeAt + WAKE_GRACE_MS - SystemClock.uptimeMillis();
        sHandler.postDelayed(sRestore, Math.max(RESTORE_DELAY_MS, grace));
    }

    private static void restore() {
        if (sRequested) {
            return;
        }
        final ContentResolver cr = sContext.getContentResolver();
        if (sWokeBlank && getInt(cr, BOTTOM_BLANK, 0) == 0
                && getInt(cr, SCREEN_MODE, SCREEN_MODE_BOTH) == SCREEN_MODE_BOTH) {
            putInt(cr, BOTTOM_BLANK, 1);
            Slog.i(TAG, "Bottom screen blanked again");
        }
        if (sWokeScreen && getInt(cr, SCREEN_MODE, SCREEN_MODE_BOTH) == SCREEN_MODE_BOTH) {
            putInt(cr, SCREEN_MODE, SCREEN_MODE_TOP_ONLY);
            Slog.i(TAG, "Bottom screen off again");
        }
        forget();
    }

    private static void forget() {
        sHandler.removeCallbacks(sRestore);
        sHandler.removeCallbacks(sRefocus);
        sWokeBlank = false;
        sWokeScreen = false;
        sAwaitingScreen = false;
    }

    /**
     * The IME follows the focus: giving it back to the app's screen starts its input again, and
     * the IME, still requested, opens on the screen that just came back.
     */
    private static void refocus() {
        if (!sRequested) {
            return;
        }
        try {
            ActivityTaskManager.getService().focusTopTask(DEFAULT_DISPLAY);
        } catch (RemoteException | RuntimeException e) {
            Slog.w(TAG, "Can't focus the top screen", e);
        }
    }

    private static int getInt(ContentResolver cr, String key, int def) {
        return Settings.Secure.getIntForUser(cr, key, def, UserHandle.USER_SYSTEM);
    }

    private static void putInt(ContentResolver cr, String key, int value) {
        Settings.Secure.putIntForUser(cr, key, value, UserHandle.USER_SYSTEM);
    }
}
