package com.wallgo.tv.game;

import static org.junit.Assert.*;

import com.wallgo.tv.game.Game.Phase;
import com.wallgo.tv.game.Game.StepResult;
import com.wallgo.tv.game.Board.Shape;
import static com.wallgo.tv.game.Board.Shape.*;
import com.wallgo.tv.rules.RuleSet;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class GameTest {
    private static Game start(int players, int flip) {
        return new Game(players, new RuleSet(), new Random(1) {
            @Override public int nextInt(int bound) { return flip; }
        });
    }

    private static Shape nextShape(Game g) {
        return g.canPlace(SQUARE) ? SQUARE : ROUND;
    }

    private static String setup(Game g) {
        StringBuilder order = new StringBuilder();
        for (int c = 0; g.phase() == Phase.PLACE; c++) {
            order.append(g.current() + 1);
            assertTrue(g.place(c / 7, c % 7, nextShape(g)));
        }
        return order.toString();
    }

    private static Game at(int players, Shape shape, int r, int c, int[]... others) {
        Game g = start(players, 0);
        setup(g);
        g.board.pieces.clear();
        g.board.pieces.add(new Board.Piece(0, r, c, shape));
        for (int[] p : others) g.board.pieces.add(new Board.Piece(p[0], p[1], p[2], SQUARE));
        return g;
    }

    private static void pick(Game g) {
        assertTrue(g.select(g.board.pieces.get(0)));
    }

    private static void turn(Game g, Dir move, Dir wall) {
        pick(g);
        assertEquals(StepResult.MOVED, g.step(move));
        assertTrue(g.finishMove());
        assertTrue(g.build(wall));
    }

    @Test public void twoPlayerFlipAndInventory() {
        for (int flip = 0; flip < 2; flip++) {
            Game g = start(2, flip);
            assertEquals(0, g.board.pieceAt(1, 1).owner);
            assertEquals(0, g.board.pieceAt(5, 5).owner);
            assertEquals(1, g.board.pieceAt(1, 5).owner);
            assertEquals(1, g.board.pieceAt(5, 1).owner);
            for (Board.Piece p : g.board.pieces) assertEquals(ROUND, p.shape);
            assertFalse(g.place(1, 1, SQUARE));
            assertFalse(g.place(0, 0, ROUND));
            assertEquals(flip == 0 ? "1221" : "2112", setup(g));
            assertEquals(flip, g.current());
            assertEquals(8, g.board.pieces.size());
            for (int p = 0; p < 2; p++) assertEquals(0, g.breaksLeft(p));
        }
    }

    @Test public void freePlacementInEitherShapeOrder() {
        for (int n = 3; n <= 4; n++) {
            Game g = start(n, 0);
            assertEquals(n == 3 ? "123321" : "12344321", setup(g));
            assertEquals(0, g.current());
            for (int p = 0; p < n; p++) {
                assertEquals(1, g.breaksLeft(p));
                assertEquals(SQUARE, g.board.pieces.get(p).shape);
                assertEquals(ROUND, g.board.pieces.get(2*n-1-p).shape);
            }
            g = start(n, 0);
            for (int i = 0; i < n; i++) assertTrue(g.place(i, 3, ROUND));
            assertFalse(g.place(6, 6, ROUND));
            assertFalse(g.place(0, 3, SQUARE));
            assertTrue(g.place(6, 6, SQUARE));
        }
    }

    @Test public void squareMustMoveStraightAndBuildAtDestination() {
        Game g = at(2, SQUARE, 0, 0, new int[]{1, 0, 2});
        pick(g);
        assertFalse(g.finishMove());
        assertFalse(g.reachable()[1][1]);
        assertTrue(g.reachable()[2][0]);
        assertFalse(g.reachable()[0][2]);
        assertEquals(StepResult.OUTER_EDGE, g.step(Dir.UP));
        assertEquals(StepResult.MOVED, g.step(Dir.RIGHT));
        assertEquals(StepResult.PIECE, g.step(Dir.RIGHT));
        assertEquals(StepResult.WRONG_SHAPE, g.step(Dir.DOWN));
        assertEquals(StepResult.UNDONE, g.step(Dir.LEFT));
        assertFalse(g.finishMove());
        g.step(Dir.DOWN);
        assertEquals(StepResult.MOVED, g.step(Dir.DOWN));
        assertEquals(StepResult.NO_STEPS_LEFT, g.step(Dir.DOWN));
        assertTrue(g.finishMove());
        assertFalse(g.build(Dir.LEFT));
        assertTrue(g.build(Dir.UP));
        assertEquals(0, g.board.wallOwner(1, 0, Dir.DOWN));
        assertFalse(g.build(Dir.RIGHT));
    }

    @Test public void roundCanStopOrTakeEitherClearBend() {
        for (Dir first : new Dir[]{Dir.UP, Dir.RIGHT}) {
            Dir second = first == Dir.UP ? Dir.RIGHT : Dir.UP;
            Game g = at(2, ROUND, 3, 3, new int[]{1, 3 + second.dr, 3 + second.dc});
            pick(g);
            assertTrue(g.reachable()[2][4]);
            assertFalse(g.reachable()[1][3]);
            assertEquals(StepResult.PIECE, g.step(second));
            assertEquals(StepResult.MOVED, g.step(first));
            assertTrue(g.finishMove());
            g.undo();
            assertEquals(StepResult.WRONG_SHAPE, g.step(first));
            assertEquals(StepResult.MOVED, g.step(second));
            assertTrue(g.finishMove());
        }
    }

    @Test public void blockedBendsAndEdgesCannotBeCrossed() {
        Game g = at(2, ROUND, 0, 0, new int[]{1, 0, 1});
        g.board.setWall(1, 0, Dir.RIGHT, 1);
        pick(g);
        assertFalse(g.reachable()[1][1]);
        g.step(Dir.DOWN);
        assertEquals(StepResult.WALL, g.step(Dir.RIGHT));
        assertFalse(g.breakWall(Dir.RIGHT));
        assertTrue(g.finishMove());
        assertFalse(g.build(Dir.RIGHT));
        assertFalse(g.build(Dir.LEFT));
    }

    @Test public void breakerOnlyOnLegalStepAndUndoRestoresWall() {
        Game g = at(3, ROUND, 0, 0, new int[]{1, 1, 0}, new int[]{2, 6, 6});
        g.board.setWall(0, 0, Dir.DOWN, 1);
        g.board.setWall(0, 0, Dir.RIGHT, 2);
        g.board.setWall(0, 1, Dir.DOWN, 1);
        pick(g);
        assertFalse(g.breakWall(Dir.UP));
        assertFalse(g.breakWall(Dir.DOWN));
        assertEquals(StepResult.WALL_BREAKABLE, g.step(Dir.RIGHT));
        assertTrue(g.breakWall(Dir.RIGHT));
        assertEquals(1, g.active().col);
        assertFalse(g.breakWall(Dir.DOWN));
        assertEquals(StepResult.UNDONE, g.step(Dir.LEFT));
        assertFalse(g.finishMove());
        assertEquals(2, g.board.wallOwner(0, 0, Dir.RIGHT));
        assertEquals(1, g.breaksLeft(0));
        g.board.setWall(0, 0, Dir.RIGHT, Board.NONE);
        g.board.setWall(0, 1, Dir.RIGHT, 1);
        g.step(Dir.RIGHT);
        assertFalse(g.breakWall(Dir.RIGHT));
        assertTrue(g.breakWall(Dir.DOWN));
        assertEquals(0, g.breaksLeft(0));
        assertEquals(2, g.stepsUsed());
    }

    @Test public void boxedPieceCannotBePicked() {
        Game g = at(2, SQUARE, 0, 0, new int[]{1, 0, 1}, new int[]{1, 1, 0}, new int[]{0, 5, 5});
        assertFalse(g.select(g.board.pieceAt(0, 0)));
        assertTrue(g.select(g.board.pieceAt(5, 5)));
    }

    @Test public void skipsBlockedPlayerWithoutBuilding() {
        Game g = at(2, SQUARE, 0, 3, new int[]{1, 0, 1}, new int[]{0, 0, 0});
        g.board.setWall(0, 1, Dir.DOWN, 0);
        turn(g, Dir.LEFT, Dir.RIGHT);
        assertEquals(0, g.current());
        assertEquals(Arrays.asList(1), g.skipped());
        assertTrue(g.board.isOpen(0, 1, Dir.LEFT));
        assertTrue(g.board.isOpen(0, 1, Dir.RIGHT));
    }

    @Test public void separationEndsEvenWithBreakersAndEmptyRegions() {
        Game g = at(3, SQUARE, 6, 1, new int[]{1, 0, 6}, new int[]{2, 0, 5});
        for (int r = 0; r < 7; r++) {
            if (r < 6) g.board.setWall(r, 2, Dir.RIGHT, 1);
            g.board.setWall(r, 3, Dir.RIGHT, 1);
            g.board.setWall(r, 5, Dir.RIGHT, 1);
        }
        turn(g, Dir.RIGHT, Dir.RIGHT);
        assertEquals(Game.Ending.SEPARATED, g.ending());
        assertEquals(1, g.breaksLeft(1));
        assertArrayEquals(new int[]{21, 7, 14}, g.score().total);
        assertEquals(Board.NONE, g.score().owner[0][3]);
    }

    @Test public void mixedDeadlockScoresZero() {
        Game g = at(2, SQUARE, 6, 5, new int[]{0, 0, 0}, new int[]{1, 0, 1});
        g.board.setWall(0, 0, Dir.DOWN, 0);
        g.board.setWall(0, 1, Dir.DOWN, 0);
        g.board.setWall(0, 1, Dir.RIGHT, 0);
        g.board.setWall(6, 6, Dir.UP, 0);
        turn(g, Dir.RIGHT, Dir.LEFT);
        assertEquals(Game.Ending.DEADLOCK, g.ending());
        assertArrayEquals(new int[]{1, 0}, g.score().total);
    }

    @Test public void largestAreaThenDraw() {
        Board b = new Board();
        for (int col : new int[]{0, 1, 3}) {
            for (int r = 0; r < 7; r++) b.setWall(r, col, Dir.RIGHT, 0);
        }
        b.pieces.add(new Board.Piece(0, 0, 0, SQUARE));
        b.pieces.add(new Board.Piece(0, 0, 1, ROUND));
        b.pieces.add(new Board.Piece(1, 0, 2, SQUARE));
        Score s = new Score(b, 2);
        assertArrayEquals(new int[]{14, 14}, s.total);
        assertEquals(Arrays.asList(1), s.winners());
        for (int r = 0; r < 7; r++) b.setWall(r, 0, Dir.RIGHT, Board.NONE);
        assertEquals(Arrays.asList(0, 1), new Score(b, 2).winners());
    }

    @Test public void timeoutCompletesEveryPhase() {
        for (int n = 0; n < 4; n++) {
            Game g = at(2, SQUARE, 3, 3, new int[]{1, 6, 6});
            assertEquals(45000L, g.rules.turnMillis());
            if (n > 0) pick(g);
            if (n > 1) g.step(Dir.UP);
            if (n > 2) g.finishMove();
            g.timeOut();
            assertEquals(1, g.current());
            assertNotNull(g.board.pieceAt(2, 3));
            assertEquals(3, g.openSides(g.board.pieceAt(2, 3)).size());
        }
    }

    @Test public void timeoutWithOnlyBreakerMove() {
        Game g = at(3, SQUARE, 0, 0, new int[]{1, 0, 1}, new int[]{2, 6, 6});
        g.board.setWall(0, 0, Dir.DOWN, 1);
        g.timeOut();
        assertEquals(0, g.breaksLeft(0));
        assertEquals(0, g.board.pieceAt(1, 0).owner);
        assertEquals(0, g.board.wallOwner(1, 0, Dir.UP));
    }

    @Test public void randomGamesAlwaysFinishAcrossAllModes() {
        Random rnd = new Random(42);
        int deadlocks = 0;
        for (int n = 0; n < 6000; n++) {
            RuleSet rules = new RuleSet();
            Game g = new Game(2 + n % 3, rules, rnd);
            while (g.phase() == Phase.PLACE) g.place(rnd.nextInt(7), rnd.nextInt(7), nextShape(g));
            while (g.phase() != Phase.OVER) {
                assertTrue("too many turns", g.turn() <= 100);
                if (rnd.nextInt(10) == 0) g.timeOut();
                else playRandomTurn(g, rnd);
            }
            if (g.ending() == Game.Ending.DEADLOCK) deadlocks++;
            else assertFalse(g.score().anyContested);
            int sum = 0;
            for (int t : g.score().total) sum += t;
            assertTrue(sum <= 49);
            assertFalse(g.score().winners().isEmpty());
        }
        assertTrue("deadlocks should be covered", deadlocks > 0);
    }

    private static void playRandomTurn(Game g, Random rnd) {
        int turn = g.turn();
        for (int tries = 0; g.phase() != Phase.OVER && g.turn() == turn; tries++) {
            assertTrue("stuck in a turn", tries < 5000);
            Dir d = Dir.values()[rnd.nextInt(4)];
            switch (g.phase()) {
                case SELECT:
                    List<Board.Piece> all = g.board.pieces;
                    g.select(all.get(rnd.nextInt(all.size())));
                    break;
                case MOVE:
                    int what = rnd.nextInt(8);
                    if (what == 0) g.undo();
                    else if (what == 1) g.finishMove();
                    else if (g.step(d) == StepResult.WALL_BREAKABLE && rnd.nextBoolean()) g.breakWall(d);
                    break;
                default:
                    if (rnd.nextInt(8) == 0) g.undo();
                    else g.build(d);
            }
        }
    }
}
