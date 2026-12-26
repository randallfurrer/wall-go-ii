package com.wallgo.tv.ui;

import com.wallgo.tv.game.Board;
import com.wallgo.tv.game.Dir;
import com.wallgo.tv.game.Game;

/** Board bounds in logical phone coordinates. Keep the label gutter outside hit testing. */
final class TouchBoard {
    final float x, y, size, panelX, panelY, panelWidth;
    TouchBoard(float w, float h) {
        boolean wide = w >= h && w >= 550;
        size = wide ? Math.min(h - 32, w - 310) : Math.min(w - 32, h - 260);
        x = wide ? 20 : (w - size) / 2 + 5;
        y = wide ? (h - size) / 2 + 5 : 20;
        panelX = wide ? x + size + 14 : 12;
        panelWidth = w - panelX - 12;
        panelY = wide ? (h - 226) / 2 : y + size + 12;
    }

    int cell(float px, float py) {
        if (px < x || py < y || px >= x + size || py >= y + size) return -1;
        return (int)((py-y)*Board.SIZE/size)*Board.SIZE + (int)((px-x)*Board.SIZE/size);
    }

    // A distant dot can be tapped directly. For a specific bend, tap each step instead.
    // Only use clear routes from Game.reachable. Breaking always requires an explicit step.
    static Dir[] route(Game game, int row, int col) {
        if (game.phase() != Game.Phase.MOVE || !Board.inside(row,col)) return new Dir[0];
        Board.Piece p = game.active();
        for (Dir d : Dir.values()) {
            if (p.row+d.dr == row && p.col+d.dc == col) return new Dir[]{d};
        }
        if (game.stepsUsed() != 0 || !game.reachable()[row][col]) return new Dir[0];
        for (Dir d : Dir.values()) {
            int r = p.row+d.dr, c = p.col+d.dc;
            if (!game.board.canStep(p.row,p.col,d)) continue;
            for (Dir next : Dir.values()) {
                if (r+next.dr == row && c+next.dc == col && game.board.canStep(r,c,next))
                    return new Dir[]{d,next};
            }
        }
        return new Dir[0];
    }
}
