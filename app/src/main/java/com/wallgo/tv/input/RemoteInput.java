package com.wallgo.tv.input;

import android.view.KeyEvent;

/**
 * Turns TV remote and game controller keys into {@link Button}s. This is the only class that
 * knows key codes, so another project's remote handling can replace it.
 */
public final class RemoteInput {
    private RemoteInput() {}

    /** Null for keys the game leaves to the system, such as Home and volume. */
    public static Button map(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return Button.UP;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Button.RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN: return Button.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return Button.LEFT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_BUTTON_A: return Button.OK;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BUTTON_B: return Button.BACK;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_BUTTON_START: return Button.MENU;
            default: return null;
        }
    }
}
