package com.wallgo.tv.game;

import java.util.ArrayList;
import java.util.List;

/** Squares, walls and pieces. Knows geometry only, not turns or scoring. */
public final class Board {
    public static final int SIZE = 7;
    public static final int NONE = -1;

    public enum Shape { SQUARE, ROUND }

    public static final class Piece {
        public final Shape shape;
        public final int owner;
        public int row;
        public int col;

        Piece(int owner, int row, int col, Shape shape) {
            this.shape = shape;
            this.owner = owner;
            this.row = row;
            this.col = col;
        }
    }

    public final List<Piece> pieces = new ArrayList<Piece>();
    /** Player who built the wall on the right / bottom side of a square, or NONE. */
    private final int[][] rightWall = new int[SIZE][SIZE];
    private final int[][] bottomWall = new int[SIZE][SIZE];

    public Board() {
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                rightWall[r][c] = NONE;
                bottomWall[r][c] = NONE;
            }
        }
    }

    void copyFrom(Board source) {
        for (int i = 0; i < SIZE; i++) {
            System.arraycopy(source.rightWall[i], 0, rightWall[i], 0, SIZE);
            System.arraycopy(source.bottomWall[i], 0, bottomWall[i], 0, SIZE);
        }
        pieces.clear();
        for (Piece p : source.pieces) pieces.add(new Piece(p.owner, p.row, p.col, p.shape));
    }

    public static boolean inside(int r, int c) {
        return r >= 0 && c >= 0 && r < SIZE && c < SIZE;
    }

    /** False when this side of the square is the outer edge of the board. */
    public static boolean isInterior(int r, int c, Dir d) {
        return inside(r + d.dr, c + d.dc);
    }

    /** Owner of the built wall on this side, or NONE. The outer edge also gives NONE. */
    public int wallOwner(int r, int c, Dir d) {
        if (!isInterior(r, c, d)) return NONE;
        switch (d) {
            case RIGHT: return rightWall[r][c];
            case LEFT: return rightWall[r][c - 1];
            case DOWN: return bottomWall[r][c];
            default: return bottomWall[r - 1][c];
        }
    }

    public void setWall(int r, int c, Dir d, int owner) {
        if (!isInterior(r, c, d)) throw new IllegalArgumentException("outer edge");
        switch (d) {
            case RIGHT: rightWall[r][c] = owner; break;
            case LEFT: rightWall[r][c - 1] = owner; break;
            case DOWN: bottomWall[r][c] = owner; break;
            default: bottomWall[r - 1][c] = owner; break;
        }
    }

    /** True when there is neither a built wall nor the outer edge on this side. */
    public boolean isOpen(int r, int c, Dir d) {
        return isInterior(r, c, d) && wallOwner(r, c, d) == NONE;
    }

    public Piece pieceAt(int r, int c) {
        for (Piece p : pieces) if (p.row == r && p.col == c) return p;
        return null;
    }

    public boolean canStep(int r, int c, Dir d) {
        return isOpen(r, c, d) && pieceAt(r + d.dr, c + d.dc) == null;
    }

    /** Labels each square with an area number. Only walls separate areas; pieces do not. */
    public int[][] areas() {
        int[][] id = new int[SIZE][SIZE];
        int next = 0;
        Dir[] directions = Dir.values();
        int[] stack = new int[SIZE * SIZE];
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (id[r][c] != 0) continue;
                int top = 0;
                id[r][c] = ++next;
                stack[top++] = r * SIZE + c;
                while (top > 0) {
                    int cell = stack[--top];
                    int cr = cell / SIZE;
                    int cc = cell % SIZE;
                    for (Dir d : directions) {
                        if (!isOpen(cr, cc, d) || id[cr + d.dr][cc + d.dc] != 0) continue;
                        id[cr + d.dr][cc + d.dc] = next;
                        stack[top++] = (cr + d.dr) * SIZE + cc + d.dc;
                    }
                }
            }
        }
        return id;
    }
}
