package com.wallgo.tv.game;


import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Works out territory from a board. Valid mid-game too, where it counts only sealed areas. */
public final class Score {
    /** Marks a square whose area holds pieces of more than one player. */
    public static final int CONTESTED = -2;

    public final int[] total;
    public final int[] largest;
    /** Owner of each square, Board.NONE for empty areas, or CONTESTED. */
    public final int[][] owner = new int[Board.SIZE][Board.SIZE];
    public final boolean anyContested;

    public Score(Board board, int players) {
        total = new int[players];
        largest = new int[players];
        int[][] area = board.areas();
        int max = Board.SIZE * Board.SIZE + 1;
        int[] size = new int[max];
        int[] holder = new int[max];
        for (int i = 0; i < max; i++) holder[i] = Board.NONE;
        for (Board.Piece p : board.pieces) {
            int a = area[p.row][p.col];
            if (holder[a] == Board.NONE) holder[a] = p.owner;
            else if (holder[a] != p.owner) holder[a] = CONTESTED;
        }
        boolean contested = false;
        for (int r = 0; r < Board.SIZE; r++) {
            for (int c = 0; c < Board.SIZE; c++) {
                int a = area[r][c];
                size[a]++;
                owner[r][c] = holder[a];
                contested |= holder[a] == CONTESTED;
            }
        }
        anyContested = contested;
        for (int a = 1; a < max; a++) {
            if (holder[a] >= 0) add(holder[a], size[a]);
        }
    }

    private void add(int player, int squares) {
        total[player] += squares;
        largest[player] = Math.max(largest[player], squares);
    }

    /** One player for an outright win, several for a draw. */
    public List<Integer> winners() {
        List<Integer> best = new ArrayList<Integer>();
        for (int p = 0; p < total.length; p++) {
            int cmp = best.isEmpty() ? 1 : compare(p, best.get(0));
            if (cmp > 0) best.clear();
            if (cmp >= 0) best.add(p);
        }
        return Collections.unmodifiableList(best);
    }

    public int compare(int a, int b) {
        if (total[a] != total[b]) return total[a] - total[b];
        return largest[a] - largest[b];
    }
}
