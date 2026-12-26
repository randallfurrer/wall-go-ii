package com.wallgo.tv.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.wallgo.tv.R;

/**
 * All pictures and colours. To use your own art, replace the PNG files in res/drawable-nodpi and
 * keep their names; any size works. Then match PLAYER and the other colours below to it.
 */
final class Art {
    static final int INK = 0xFF14201D;
    static final int PANEL = 0xFF20322D;
    static final int GROOVE = 0xFF2B4039;
    static final int GRID = 0xFFFFFCF5;
    static final int EDGE = 0xFFF3EDDD;
    static final int TEXT = 0xFFF3EDDD;
    static final int MUTED = 0xFFA9BAB2;
    static final int FOCUS = 0xFFFFFFFF;
    static final int CONFIRMED = 0xFF7FD6A4;
    static final int UNCONFIRMED = 0xFFFFB35C;
    static final int[] PLAYER = {0xFFFF6B4A, 0xFF4FA3FF, 0xFFFFC933, 0xFFB57BFF};

    final Bitmap background;
    final Bitmap tile;
    final Bitmap[] piece;
    /** Drawn lying flat; the game turns it for upright walls. */
    final Bitmap[] wall;

    Art(Resources res) {
        background = load(res, R.drawable.background);
        tile = load(res, R.drawable.tile);
        piece = new Bitmap[]{load(res, R.drawable.piece_1), load(res, R.drawable.piece_2),
                load(res, R.drawable.piece_3), load(res, R.drawable.piece_4)};
        wall = new Bitmap[]{load(res, R.drawable.wall_1), load(res, R.drawable.wall_2),
                load(res, R.drawable.wall_3), load(res, R.drawable.wall_4)};
    }

    private static Bitmap load(Resources res, int id) {
        return BitmapFactory.decodeResource(res, id);
    }

    static int alpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
