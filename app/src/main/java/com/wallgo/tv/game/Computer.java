package com.wallgo.tv.game;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Single-use, bounded search. All values are relative to the root player, even after skips. */
public final class Computer {
    public enum Level {
        BEGINNER("Beginner", 1, 1, 96, 256, 200, 500),
        EASY("Easy", 1, 1, 18, 256, 200, 500),
        MEDIUM("Medium", 2, 1, 0, 20000, 500, 1000),
        HARD("Hard", 4, 2, 0, 65000, 2000, 3000),
        EXPERT("Expert", 84, 4, 0, 210000, 4000, 5000);

        public final String name;
        final int depth, setupDepth, noise, nodes, softMs, hardMs;

        Level(String name, int depth, int setupDepth, int noise, int nodes, int softMs, int hardMs) {
            this.name = name;
            this.depth = depth;
            this.setupDepth = setupDepth;
            this.noise = noise;
            this.nodes = nodes;
            this.softMs = softMs;
            this.hardMs = hardMs;
        }
    }

    private static final int WIN = 1000000, INF = 2000000;
    private static final Dir[] DIRECTIONS = Dir.values();
    private final Level level;
    private final Random random;
    private final Game[] stack = new Game[85];
    private final int[][] distances = new int[2][49];
    private final int[] queue = new int[49];
    private final int limit;
    private final long deadline;
    private int me;
    private boolean heuristicUsed;
    private int nodes, completedDepth;
    private volatile boolean cancelled;

    public Computer(Level level, long seed) {
        this(level, seed, level.nodes, System.nanoTime() + level.softMs * 1000000L);
    }

    // A zero deadline selects deterministic node-only budgets for tests.
    Computer(Level level, long seed, int limit, long deadline) {
        this.level = level;
        random = new Random(seed);
        this.limit = limit;
        this.deadline = deadline;
    }

    public void cancel() { cancelled = true; }
    int nodes() { return nodes; }
    int completedDepth() { return completedDepth; }

    private static final class Cutoff extends RuntimeException {}

    private void checkBudget() {
        if (cancelled || Thread.currentThread().isInterrupted() || nodes >= limit
                || (deadline != 0 && System.nanoTime() - deadline >= 0)) throw new Cutoff();
    }

    public Turn choose(Game root) {
        List<Turn> turns = Turn.legal(root);
        if (turns.isEmpty()) return null;
        me = root.current();
        Turn best = turns.get(0);
        boolean placement = root.phase() == Game.Phase.PLACE;
        if (placement && level == Level.BEGINNER) return turns.get(random.nextInt(turns.size()));
        int depthLimit = placement ? level.setupDepth : level.depth;
        try {
            for (int depth = 1; depth <= depthLimit; depth++) {
                heuristicUsed = false;
                int high = -INF;
                Turn candidate = best;
                for (Turn t : turns) {
                    Game child = advance(root, t, 1);
                    int value = search(child, depth - 1, 1, high, INF);
                    if (level.noise > 0 && Math.abs(value) < WIN)
                        value += (int) (random.nextGaussian() * level.noise);
                    if (value > high) {
                        high = value;
                        candidate = t;
                    }
                }
                best = candidate;
                completedDepth = depth;
                if (!heuristicUsed) break;
                Collections.swap(turns, 0, turns.indexOf(best));
            }
        } catch (Cutoff stop) {
            // Keep only fully compared root iterations, or the initial legal fallback.
        }
        return best;
    }

    private Game advance(Game parent, Turn turn, int ply) {
        checkBudget();
        nodes++;
        Game child = stack[ply];
        if (child == null) stack[ply] = child = parent.snapshot();
        else child.copyPosition(parent);
        if (!turn.play(child)) throw new IllegalStateException("Invalid generated turn");
        return child;
    }

    private int search(Game g, int remaining, int ply, int alpha, int beta) {
        if (g.phase() == Game.Phase.OVER) return terminal(g.scoreAfterDecision(), me);
        if (remaining == 0) {
            heuristicUsed = true;
            return evaluate(g);
        }
        // Placement can give the same player two decisions, as can a forced skip.
        boolean maximize = g.current() == me;
        int best = maximize ? -INF : INF;
        for (Turn turn : Turn.legal(g)) {
            Game child = advance(g, turn, ply + 1);
            int value = search(child, remaining - 1, ply + 1, alpha, beta);
            if (maximize) {
                best = Math.max(best, value);
                alpha = Math.max(alpha, best);
            } else {
                best = Math.min(best, value);
                beta = Math.min(beta, best);
            }
            if (alpha >= beta) break;
        }
        return best;
    }

    static int terminal(Score score, int player) {
        int other = 1 - player;
        return Integer.signum(score.compare(player, other)) * WIN
                + 64 * (score.total[player] - score.total[other])
                + score.largest[player] - score.largest[other];
    }

    /** Estimate contested space by shortest open paths from either team's pieces.
     * These distances are a pressure estimate only. Actual moves always go through Game. */
    private int evaluate(Game g) {
        Board b = g.board;
        Score s = g.scoreAfterDecision();
        int value = 16 * (s.total[me] - s.total[1 - me]);
        long occupied = 0;
        for (Board.Piece p : b.pieces) occupied |= 1L << (7 * p.row + p.col);
        for (int player = 0; player < 2; player++) {
            int[] dist = distances[player];
            Arrays.fill(dist, 99);
            int tail = 0;
            for (Board.Piece p : b.pieces) {
                if (p.owner != player || s.owner[p.row][p.col] != Score.CONTESTED) continue;
                int cell = 7 * p.row + p.col;
                queue[tail++] = cell;
                dist[cell] = 0;
                if (level == Level.HARD || level == Level.EXPERT) {
                    int exits = 0;
                    for (Dir d : DIRECTIONS) if (b.canStep(p.row, p.col, d)) exits++;
                    value += (player == me ? 1 : -1) * (exits == 0 ? -8 : exits);
                }
            }
            for (int head = 0; head < tail; head++) {
                int cell = queue[head];
                for (Dir d : DIRECTIONS) {
                    if (!b.isOpen(cell / 7, cell % 7, d)) continue;
                    int next = cell + 7 * d.dr + d.dc;
                    if (dist[next] != 99 || (occupied & (1L << next)) != 0) continue;
                    dist[next] = dist[cell] + 1;
                    queue[tail++] = next;
                }
            }
        }
        for (int i = 0; i < 49; i++) {
            if ((occupied & (1L << i)) == 0)
                value += 12 * Integer.compare(distances[1 - me][i], distances[me][i]);
        }
        return value;
    }
}
