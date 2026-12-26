package com.wallgo.tv.game;

import java.util.ArrayList;
import java.util.List;

/** One two-player decision. Keep the actual path so a legal bend can be replayed. */
public final class Turn {
    private static final Dir[] DIRECTIONS = Dir.values();
    final int row, col;
    final Dir first, second, wall;

    private Turn(int row, int col, Dir first, Dir second, Dir wall) {
        this.row = row;
        this.col = col;
        this.first = first;
        this.second = second;
        this.wall = wall;
    }

    public String describe() {
        if (first == null) return "Placed a square at " + cell(row, col);
        int r = row + first.dr + (second == null ? 0 : second.dr);
        int c = col + first.dc + (second == null ? 0 : second.dc);
        return cell(row, col) + " to " + cell(r, c) + "  /  Wall " + wall;
    }

    private static String cell(int r, int c) {
        return "" + (char) ('A' + c) + (r + 1);
    }

    /** Enumerate through the same pick, step and undo operations used by the remote. */
    public static List<Turn> legal(Game game) {
        if (game.players != 2) throw new IllegalArgumentException("Two players required");
        List<Turn> turns = new ArrayList<>(96);
        if (game.canPlace(Board.Shape.SQUARE)) {
            for (int r = 0; r < Board.SIZE; r++) {
                for (int c = 0; c < Board.SIZE; c++) {
                    if (game.board.pieceAt(r, c) == null) turns.add(new Turn(r, c, null, null, null));
                }
            }
        } else if (game.phase() == Game.Phase.SELECT) {
            for (Board.Piece p : game.board.pieces) {
                if (!game.select(p)) continue;
                int r = p.row, c = p.col;
                long seen = 0;
                for (Dir a : DIRECTIONS) {
                    if (game.step(a) != Game.StepResult.MOVED) continue;
                    addWalls(game, turns, r, c, a, null);
                    for (Dir b : DIRECTIONS) {
                        if (b == a.opposite()) continue; // reverse is the remote's undo command
                        if (game.step(b) != Game.StepResult.MOVED) continue;
                        long bit = 1L << (p.row * Board.SIZE + p.col);
                        if ((seen & bit) == 0) addWalls(game, turns, r, c, a, b);
                        seen |= bit;
                        game.undo();
                    }
                    game.undo();
                }
                game.undo();
            }
        }
        return turns;
    }

    private static void addWalls(Game game, List<Turn> turns, int r, int c, Dir a, Dir b) {
        if (!game.canFinishMove()) return;
        for (Dir wall : game.openSides(game.active())) turns.add(new Turn(r, c, a, b, wall));
    }

    /** Validation is transactional. A stale or illegal decision leaves no partial movement. */
    public boolean play(Game game) {
        if (game.players != 2) return false;
        if (first == null) return game.place(row, col, Board.Shape.SQUARE);
        if (!game.select(game.board.pieceAt(row, col))) return false;
        if (game.step(first) == Game.StepResult.MOVED
                && (second == null || game.step(second) == Game.StepResult.MOVED)
                && game.finishMove() && game.build(wall)) return true;
        while (game.undo()) { /* unwind wall, steps and selection */ }
        return false;
    }
}
