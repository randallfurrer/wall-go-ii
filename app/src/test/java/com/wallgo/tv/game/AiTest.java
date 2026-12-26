package com.wallgo.tv.game;

import com.wallgo.tv.game.Computer.Level;
import com.wallgo.tv.rules.RuleSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class AiTest {
    private static Game start(int player) {
        return new Game(2, new RuleSet(), new Random(42) {
            @Override public int nextInt(int bound) { return player; }
        });
    }

    private static Game reference() {
        Game g = start(0);
        for (int cell : new int[]{0, 6, 42, 48})
            assertTrue(g.place(cell / 7, cell % 7, Board.Shape.SQUARE));
        return g;
    }

    private static Computer fixed(Level level, int nodes) {
        return new Computer(level, 123, nodes, 0);
    }

    private static int count(Game game, int depth) {
        if (depth == 0 || game.phase() == Game.Phase.OVER) return 1;
        int n = 0;
        Game child = game.snapshot();
        for (Turn turn : Turn.legal(game)) {
            child.copyPosition(game);
            assertTrue(turn.play(child));
            n += count(child, depth - 1);
        }
        return n;
    }

    @Test public void referenceTreeAndIsolation() {
        Game g = reference();
        assertEquals(72, count(g, 1));
        assertEquals(5184, count(g, 2));
        assertEquals(340676, count(g, 3));
        assertEquals(1, g.turn());
        assertEquals(Game.Phase.SELECT, g.phase());
        assertEquals(0, g.board.pieceAt(0, 0).owner);
        assertEquals(0, walls(g));
    }

    private static int walls(Game g) {
        int count = 0;
        for (int r = 0; r < 7; r++) for (int c = 0; c < 7; c++) {
            if (g.board.wallOwner(r, c, Dir.RIGHT) != Board.NONE) count++;
            if (g.board.wallOwner(r, c, Dir.DOWN) != Board.NONE) count++;
        }
        return count;
    }

    @Test public void placementAndReproducibilityForBothCoinOutcomes() {
        for (Level level : Level.values()) for (int first = 0; first <= 1; first++) {
            Game g = start(first);
            for (int p : new int[]{first, 1-first, 1-first, first}) {
                assertEquals(p, g.current());
                assertEquals(49 - g.board.pieces.size(), Turn.legal(g).size());
                Turn t = fixed(level, 2400).choose(g);
                assertEquals(t.describe(), fixed(level, 2400).choose(g).describe());
                assertTrue(t.play(g));
                assertEquals(Board.Shape.SQUARE, g.board.pieceAt(t.row, t.col).shape);
                assertEquals(p, g.board.pieceAt(t.row, t.col).owner);
            }
            assertEquals(first, g.current());
            assertEquals(8, g.board.pieces.size());
            assertEquals(Game.Phase.SELECT, g.phase());
            assertEquals(fixed(level, 3000).choose(g).describe(),
                    fixed(level, 3000).choose(g).describe());
        }
    }

    @Test public void everyLevelPlaysCompleteLegalGames() {
        for (Level level : Level.values()) for (int first = 0; first < 2; first++) {
            Game g = start(first);
            Random random = new Random(34 + first);
            while (g.phase() != Game.Phase.OVER) {
                List<Turn> legal = Turn.legal(g);
                Set<String> distinct = new HashSet<>();
                for (Turn t : legal) assertTrue(distinct.add(t.describe()));
                int before = walls(g);
                boolean placing = g.phase() == Game.Phase.PLACE;
                Turn chosen = g.current() == 1
                        ? new Computer(level, random.nextLong(), Math.min(1800, level.nodes), 0).choose(g)
                        : legal.get(random.nextInt(legal.size()));
                assertTrue(distinct.contains(chosen.describe()));
                assertTrue(chosen.play(g));
                assertEquals(before + (placing ? 0 : 1), walls(g));
                assertTrue(g.turn() <= 85);
            }
            assertTrue(Turn.legal(g).isEmpty());
            assertNull(fixed(level, 100).choose(g));
            assertFalse(g.score().winners().isEmpty());
            assertEquals(Integer.signum(g.score().compare(0, 1)),
                    Integer.signum(Computer.terminal(g.score(), 0)));
        }
    }

    private static Game position(int... cells) {
        Game g = reference();
        g.board.pieces.clear();
        for (int i = 0; i < cells.length; i++) {
            int cell = cells[i];
            g.board.pieces.add(new Board.Piece(i % 2, cell / 7, cell % 7, Board.Shape.SQUARE));
        }
        return g;
    }

    @Test public void decisiveWallEndsImmediately() {
        for (Level level : new Level[]{Level.MEDIUM, Level.HARD, Level.EXPERT}) {
            Game g = position(44, 6);
            for (int r = 0; r < 6; r++) g.board.setWall(r, 3, Dir.RIGHT, 0);
            Turn t = fixed(level, 2500).choose(g);
            assertTrue(t.play(g));
            assertEquals(Game.Ending.SEPARATED, g.ending());
            assertArrayEquals(new int[]{28, 21}, g.score().total);
            assertTrue(Computer.terminal(g.score(), 0) > 0);
        }
    }

    private static Turn find(Game g, String name) {
        for (Turn t : Turn.legal(g)) if (name.equals(t.describe())) return t;
        throw new AssertionError(name);
    }

    @Test public void skipsAndMixedDeadlockUseGameRules() {
        Game g = position(3, 1, 0);
        g.board.setWall(0, 1, Dir.DOWN, 0);
        assertTrue(find(g, "D1 to C1  /  Wall RIGHT").play(g));
        assertEquals(Arrays.asList(1), g.skipped());
        assertEquals(0, g.current());
        assertTrue(fixed(Level.EXPERT, 2000).choose(g).play(g));

        g = position(47, 1, 0);
        g.board.setWall(0, 0, Dir.DOWN, 0);
        g.board.setWall(0, 1, Dir.DOWN, 0);
        g.board.setWall(0, 1, Dir.RIGHT, 0);
        g.board.setWall(6, 6, Dir.UP, 0);
        assertTrue(find(g, "F7 to G7  /  Wall LEFT").play(g));
        assertEquals(Game.Ending.DEADLOCK, g.ending());
        assertArrayEquals(new int[]{1, 0}, g.score().total);
        assertNull(fixed(Level.EXPERT, 2000).choose(g));
        assertEquals(0, Computer.terminal(position(0, 1).score(), 0));
    }

    @Test public void interruptedIterationKeepsCompletedChoice() {
        Game g = reference();
        Computer one = fixed(Level.EXPERT, 72);
        Computer partial = fixed(Level.EXPERT, 90);
        assertEquals(one.choose(g).describe(), partial.choose(g).describe());
        assertEquals(1, partial.completedDepth());
        Computer expired = new Computer(Level.EXPERT, 1, 210000, System.nanoTime() - 1);
        assertTrue(expired.choose(g).play(g.snapshot()));
        assertEquals(0, expired.nodes());
    }

    @Test public void cancelledAndLateWorkersCannotModifyLiveGame() {
        Game g = reference();
        List<Runnable> jobs = new ArrayList<>();
        Computer ai = fixed(Level.EXPERT, 1000);
        AiTurn job = new AiTurn(g, ai, jobs::add, 5000, null);
        job.cancel();
        jobs.get(0).run();
        assertFalse(job.poll(7000));
        assertEquals(0, ai.nodes());
        assertEquals(0, walls(g));

        job = new AiTurn(g, Level.EXPERT, 1, jobs::add, 1000);
        assertFalse(job.poll(749));
        assertTrue(job.poll(750));
        jobs.get(1).run();
        assertFalse(job.poll(6000));
        assertEquals(1, walls(g));
        assertEquals(2, g.turn());
    }

    @Test public void liveCancellationStopsSearch() throws Exception {
        Computer ai = fixed(Level.EXPERT, Integer.MAX_VALUE);
        CountDownLatch started = new CountDownLatch(1);
        Game copy = reference();
        Thread thread = new Thread(() -> {
            started.countDown();
            ai.choose(copy);
        });
        thread.setDaemon(true);
        thread.start();
        assertTrue(started.await(2, TimeUnit.SECONDS));
        ai.cancel();
        thread.join(2000);
        assertFalse(thread.isAlive());
        assertEquals(Game.Phase.SELECT, copy.phase());
    }

    @Test public void invalidWorkerAnswerRollsBackAndUsesFallback() {
        Game g = reference();
        Turn stale = Turn.legal(g).get(0);
        g.board.setWall(stale.row + stale.first.dr, stale.col + stale.first.dc, stale.wall, 1);
        assertFalse(stale.play(g));
        assertEquals(Game.Phase.SELECT, g.phase());
        AiTurn job = new AiTurn(g, fixed(Level.EASY, 100), Runnable::run, 1000, () -> stale);
        assertTrue(job.poll(600));
        assertEquals(2, walls(g));
        assertEquals(2, g.turn());
    }

    @Test public void consecutiveAiPlacementsDoNotConsumeHumanTurn() {
        Game g = start(0);
        assertTrue(g.place(0, 0, Board.Shape.SQUARE));
        for (int i = 0; i < 2; i++) {
            AiTurn job = new AiTurn(g, fixed(Level.MEDIUM, 256), Runnable::run, 1000, null);
            assertFalse(job.poll(599));
            assertTrue(job.poll(600));
            assertFalse(job.poll(800));
        }
        assertEquals(0, g.current());
        assertEquals(1, g.piecesLeftToPlace(0));
        assertEquals(0, g.piecesLeftToPlace(1));
    }

    /** Optional desktop benchmark. Excludes UI pacing and uses real level budgets. */
    public static void main(String[] args) {
        Random rnd = new Random(739);
        Game[] positions = new Game[Integer.parseInt(args[0])];
        for (int i = 0; i < positions.length; i++) {
            Game g = start(i % 2);
            while (g.phase() == Game.Phase.PLACE) {
                List<Turn> turns = Turn.legal(g);
                turns.get(rnd.nextInt(turns.size())).play(g);
            }
            positions[i] = g;
        }
        fixed(Level.HARD, 15000).choose(reference());
        for (Level level : Level.values()) {
            long[] times = new long[positions.length];
            long total = 0, nodes = 0;
            int min = 99, max = 0;
            for (int i = 0; i < times.length; i++) {
                long start = System.nanoTime();
                Computer ai = new Computer(level, i);
                Turn choice = ai.choose(positions[i]);
                times[i] = System.nanoTime() - start;
                assertTrue(choice.play(positions[i].snapshot()));
                total += times[i];
                nodes += ai.nodes();
                min = Math.min(min, ai.completedDepth());
                max = Math.max(max, ai.completedDepth());
            }
            Arrays.sort(times);
            System.out.printf("%s n=%d avg=%.3fms p95=%.3fms max=%.3fms nodes/s=%.0f depth=%d-%d%n",
                    level, times.length, total/1e6/times.length, times[(int)Math.ceil(.95*times.length)-1]/1e6,
                    times[times.length-1]/1e6, nodes*1e9/total, min, max);
        }
    }
}
