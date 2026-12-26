package com.wallgo.tv.game;

import com.wallgo.tv.game.Board.Shape;
import com.wallgo.tv.rules.RuleSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * One game of Wall Go II: placement, turns, wall breaks and ending. Has no Android code, so it
 * can be tested on its own.
 */
public final class Game {
    public enum Phase { PLACE, SELECT, MOVE, WALL, OVER }
    public enum Ending { SEPARATED, DEADLOCK }
    public enum StepResult { MOVED, UNDONE, OUTER_EDGE, WALL, WALL_BREAKABLE, PIECE, WRONG_SHAPE, NO_STEPS_LEFT }

    public static final int MAX_STEPS = 2;

    /** Immutable coordinates survive later movement of the same piece. */
    public static final class LastMove {
        public final int fromRow, fromCol, toRow, toCol;
        public final Shape shape;
        public final boolean brokeWall;

        private final long path;

        private LastMove(List<Action> steps, Board.Piece end) {
            Action start = steps.get(0);
            fromRow = start.row;
            fromCol = start.col;
            toRow = end.row;
            toCol = end.col;
            shape = end.shape;
            // Each retained step records the square it left, including the actual bend.
            long visited = bit(toRow, toCol);
            boolean broken = false;
            for (Action step : steps) {
                visited |= bit(step.row, step.col);
                broken |= step.broken != Board.NONE;
            }
            path = visited;
            brokeWall = broken;
        }

        private static long bit(int row, int col) {
            return 1L << (row * Board.SIZE + col);
        }

        public boolean includes(int row, int col) {
            return Board.inside(row, col) && (path & bit(row, col)) != 0;
        }
    }

    private LastMove lastMove;
    public LastMove lastMove() { return lastMove; }

    /** One undoable part of a move. */
    private static final class Action {
        final int row;
        final int col;
        final Dir dir;
        /** Who built the wall that was broken, or Board.NONE if no wall was broken. */
        final int broken;

        Action(int row, int col, Dir dir, int broken) {
            this.row = row;
            this.col = col;
            this.dir = dir;
            this.broken = broken;
        }
    }

    public final int players;
    public final RuleSet rules;
    public final Board board = new Board();
    private final Random random;

    private Phase phase = Phase.PLACE;
    private Ending ending;
    private int current;
    private int turn;
    private final int[] placeOrder;
    private int placed;
    private final int[] breaksLeft;
    private Board.Piece active;
    private final List<Action> actions = new ArrayList<Action>();
    private final List<Integer> skipped = new ArrayList<Integer>();

    public Game(int players, RuleSet rules, Random random) {
        if (players < 2 || players > 4) throw new IllegalArgumentException("2 to 4 players");
        this.players = players;
        this.rules = new RuleSet(rules);
        this.random = random;
        breaksLeft = new int[players];
        if (players == 2) {
            fix(0, 1, 1);
            fix(0, 5, 5);
            fix(1, 1, 5);
            fix(1, 5, 1);
        } else {
            java.util.Arrays.fill(breaksLeft, 1);
        }
        int first = players == 2 ? random.nextInt(2) : 0;
        placeOrder = new int[2 * players];
        for (int i = 0; i < placeOrder.length; i++) {
            int inRound = i % players;
            boolean reverse = (i / players) % 2 == 1;
            placeOrder[i] = (first + (reverse ? players - 1 - inRound : inRound)) % players;
        }
        current = placeOrder[0];
    }

    /** Isolated two-player position at a decision boundary. No clock or live RNG is shared. */
    public Game snapshot() {
        if (players != 2 || phase == Phase.MOVE || phase == Phase.WALL)
            throw new IllegalStateException("Expected a complete two-player decision");
        return new Game(this);
    }

    private Game(Game source) {
        players = source.players;
        rules = new RuleSet(source.rules);
        random = new Random(0);
        placeOrder = source.placeOrder; // immutable after construction
        breaksLeft = source.breaksLeft.clone();
        copyPosition(source);
    }

    /** Search reuses one snapshot per depth, always within the same game. */
    void copyPosition(Game source) {
        if (placeOrder != source.placeOrder) throw new IllegalArgumentException("Different game");
        board.copyFrom(source.board);
        placed = source.placed;
        current = source.current;
        phase = source.phase;
        turn = source.turn;
        ending = source.ending;
        lastMove = source.lastMove;
        active = null;
        actions.clear();
        skipped.clear();
        skipped.addAll(source.skipped);
        lastBuildScore = null;
    }

    private void fix(int player, int row, int col) {
        board.pieces.add(new Board.Piece(player, row, col, Shape.ROUND));
    }

    public Phase phase() { return phase; }
    /** Why the game ended, or null while it is running. */
    public Ending ending() { return ending; }
    public int current() { return current; }
    /** Goes up by one for each turn, so callers can tell when to restart the clock. */
    public int turn() { return turn; }
    public Board.Piece active() { return active; }
    public int breaksLeft(int player) { return breaksLeft[player]; }
    /** Players passed over just before the current turn because they had no legal move. */
    public List<Integer> skipped() { return skipped; }

    public int piecesLeftToPlace(int player) {
        int n = 0;
        for (int i = placed; i < placeOrder.length; i++) if (placeOrder[i] == player) n++;
        return n;
    }

    public Score score() {
        return new Score(board, players);
    }

    // ---- Placement ----

    public boolean canPlace(Shape shape) {
        if (phase != Phase.PLACE || shape == null) return false;
        if (players == 2) return shape == Shape.SQUARE;
        for (Board.Piece p : board.pieces) {
            if (p.owner == current && p.shape == shape) return false;
        }
        return true;
    }

    public boolean place(int row, int col, Shape shape) {
        if (!canPlace(shape) || !Board.inside(row, col) || board.pieceAt(row, col) != null) return false;
        board.pieces.add(new Board.Piece(current, row, col, shape));
        placed++;
        if (placed < placeOrder.length) {
            current = placeOrder[placed];
        } else {
            startTurn(placeOrder[0]);
        }
        return true;
    }

    // ---- Moving ----

    public boolean canMove(Board.Piece p) {
        for (Dir d : Dir.values()) {
            if (board.canStep(p.row, p.col, d) || isBreakable(p, d)) return true;
        }
        return false;
    }

    /** A break must open the way for the piece, so the square behind the wall has to be empty. */
    private boolean isBreakable(Board.Piece p, Dir d) {
        return breaksLeft[p.owner] > 0
                && board.wallOwner(p.row, p.col, d) != Board.NONE
                && board.pieceAt(p.row + d.dr, p.col + d.dc) == null;
    }

    public boolean select(Board.Piece p) {
        if (phase != Phase.SELECT || p == null || !board.pieces.contains(p) || p.owner != current || !canMove(p)) return false;
        active = p;
        phase = Phase.MOVE;
        return true;
    }

    public int stepsUsed() {
        return actions.size();
    }

    private boolean allowedAfter(Dir first, Dir next) {
        if (first == null) return true;
        if (active.shape == Shape.SQUARE) return next == first;
        return next != first && next != first.opposite();
    }

    private StepResult checkStep(Dir d) {
        if (stepsUsed() >= MAX_STEPS) return StepResult.NO_STEPS_LEFT;
        if (!actions.isEmpty() && !allowedAfter(actions.get(0).dir, d)) return StepResult.WRONG_SHAPE;
        int r = active.row, c = active.col;
        if (!Board.isInterior(r, c, d)) return StepResult.OUTER_EDGE;
        if (board.pieceAt(r + d.dr, c + d.dc) != null) return StepResult.PIECE;
        if (!board.isOpen(r, c, d)) {
            return isBreakable(active, d) ? StepResult.WALL_BREAKABLE : StepResult.WALL;
        }
        return StepResult.MOVED;
    }

    /** Reversing undoes the last step, including any wall break. */
    public StepResult step(Dir d) {
        requirePhase(Phase.MOVE);
        if (!actions.isEmpty() && actions.get(actions.size() - 1).dir == d.opposite()) {
            undo();
            return StepResult.UNDONE;
        }
        StepResult result = checkStep(d);
        if (result == StepResult.MOVED) act(d, Board.NONE);
        return result;
    }

    public boolean breakWall(Dir d) {
        requirePhase(Phase.MOVE);
        if (checkStep(d) != StepResult.WALL_BREAKABLE) return false;
        int builder = board.wallOwner(active.row, active.col, d);
        board.setWall(active.row, active.col, d, Board.NONE);
        breaksLeft[current]--;
        act(d, builder);
        return true;
    }

    private void act(Dir d, int broken) {
        actions.add(new Action(active.row, active.col, d, broken));
        active.row += d.dr;
        active.col += d.dc;
    }

    /** Takes back the last step, or lets go of the piece if it has not moved. */
    public boolean undo() {
        if (phase == Phase.WALL) {
            phase = Phase.MOVE;
            return true;
        }
        if (phase != Phase.MOVE) return false;
        if (actions.isEmpty()) {
            active = null;
            phase = Phase.SELECT;
            return true;
        }
        Action a = actions.remove(actions.size() - 1);
        active.row = a.row;
        active.col = a.col;
        if (a.broken != Board.NONE) {
            board.setWall(a.row, a.col, a.dir, a.broken);
            breaksLeft[current]++;
        }
        return true;
    }

    public boolean canFinishMove() {
        return phase == Phase.MOVE && !actions.isEmpty() && !openSides(active).isEmpty();
    }

    public boolean finishMove() {
        if (!canFinishMove()) return false;
        phase = Phase.WALL;
        return true;
    }

    /** Squares the active piece can still get to with its remaining steps, without a wall break. */
    public boolean[][] reachable() {
        boolean[][] seen = new boolean[Board.SIZE][Board.SIZE];
        if (phase != Phase.MOVE || stepsUsed() == MAX_STEPS) return seen;
        for (Dir d : Dir.values()) {
            if (checkStep(d) != StepResult.MOVED) continue;
            int r = active.row + d.dr, c = active.col + d.dc;
            seen[r][c] = true;
            if (stepsUsed() != 0) continue;
            // Try both bends independently, so either clear path lights a diagonal.
            for (Dir next : Dir.values()) {
                if (allowedAfter(d, next) && board.canStep(r, c, next)) {
                    seen[r + next.dr][c + next.dc] = true;
                }
            }
        }
        return seen;
    }

    // ---- Walls ----

    public List<Dir> openSides(Board.Piece p) {
        List<Dir> open = new ArrayList<Dir>();
        for (Dir d : Dir.values()) if (board.isOpen(p.row, p.col, d)) open.add(d);
        return open;
    }

    public boolean build(Dir d) {
        if (phase != Phase.WALL || !board.isOpen(active.row, active.col, d)) return false;
        board.setWall(active.row, active.col, d, current);
        lastMove = new LastMove(actions, active);
        endTurn();
        return true;
    }

    // ---- Turn order and ending ----

    /** Call when the turn clock reaches zero. */
    public void timeOut() {
        if (phase != Phase.SELECT && phase != Phase.MOVE && phase != Phase.WALL) return;
        if (actions.isEmpty()) {
            // Complete a minimum move first. Preserve the breaker whenever possible.
            List<Board.Piece> options = new ArrayList<>();
            for (Board.Piece p : board.pieces) {
                if (p.owner == current && canMove(p)) options.add(p);
            }
            if (options.isEmpty()) {
                endTurn();
                return;
            }
            if (active == null) {
                List<Board.Piece> free = new ArrayList<>();
                for (Board.Piece p : options) {
                    for (Dir d : Dir.values()) {
                        if (board.canStep(p.row, p.col, d)) {
                            free.add(p);
                            break;
                        }
                    }
                }
                if (!free.isEmpty()) options = free;
                select(options.get(random.nextInt(options.size())));
            }
            List<Dir> moves = new ArrayList<>();
            for (Dir d : Dir.values()) if (checkStep(d) == StepResult.MOVED) moves.add(d);
            if (moves.isEmpty()) {
                for (Dir d : Dir.values()) if (isBreakable(active, d)) moves.add(d);
                breakWall(moves.get(random.nextInt(moves.size())));
            } else {
                step(moves.get(random.nextInt(moves.size())));
            }
        }
        if (phase == Phase.MOVE) finishMove();
        List<Dir> sides = openSides(active);
        build(sides.get(random.nextInt(sides.size())));
    }

    // A search leaf can reuse the flood fill performed by the build that produced it.
    private Score lastBuildScore;

    Score scoreAfterDecision() {
        return lastBuildScore == null ? score() : lastBuildScore;
    }

    private void endTurn() {
        lastBuildScore = score();
        if (!lastBuildScore.anyContested) finish(Ending.SEPARATED);
        else startTurn((current + 1) % players);
    }

    /** Gives the turn to the first player, from this one on, who can take it. */
    private void startTurn(int from) {
        active = null;
        actions.clear();
        skipped.clear();
        for (int i = 0; i < players; i++) {
            int p = (from + i) % players;
            if (canAct(p)) {
                current = p;
                turn++;
                phase = Phase.SELECT;
                return;
            }
            skipped.add(p);
        }
        finish(Ending.DEADLOCK);
    }

    private void finish(Ending how) {
        active = null;
        actions.clear();
        phase = Phase.OVER;
        ending = how;
    }

    private boolean canAct(int player) {
        for (Board.Piece p : board.pieces) if (p.owner == player && canMove(p)) return true;
        return false;
    }

    private void requirePhase(Phase needed) {
        if (phase != needed) throw new IllegalStateException(needed + " expected, was " + phase);
    }
}
