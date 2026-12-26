package com.wallgo.tv.game;

import com.wallgo.tv.rules.RuleSet;
import com.wallgo.tv.ui.TurnFeedback;
import com.wallgo.tv.ui.TurnFeedback.Cue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static com.wallgo.tv.ui.TurnFeedback.Cue.*;
import static org.junit.Assert.*;

public class FeedbackTest {
    private final List<Cue> heard = new ArrayList<>();
    private final List<Integer> delays = new ArrayList<>();
    private Game g;
    private TurnFeedback feedback;

    private void start(int players) {
        g = new Game(players, new RuleSet(), new Random(4) {
            @Override public int nextInt(int bound) { return 0; }
        });
        feedback = new TurnFeedback(g, (cue, delay) -> {
            heard.add(cue);
            delays.add(delay);
        });
        assertNull(g.lastMove());
    }

    private void expect(Cue... expected) {
        feedback.changed(g);
        feedback.changed(g); // unchanged state must be silent
        assertEquals(Arrays.asList(expected), heard);
        heard.clear();
    }

    private void setup() {
        start(2);
        for (int c : new int[]{0, 6, 5, 3}) {
            assertTrue(g.place(0, c, Board.Shape.SQUARE));
            expect(PLACE);
            assertNull(g.lastMove());
        }
        delays.clear();
    }

    private void highlighted(int... path) {
        int from = path[0], to = path[path.length - 1];
        boolean[] expected = new boolean[49];
        for (int cell : path) expected[cell] = true;
        Game.LastMove last = g.lastMove();
        assertEquals(from, 7 * last.fromRow + last.fromCol);
        assertEquals(to, 7 * last.toRow + last.toCol);
        for (int i = 0; i < 49; i++)
            assertEquals("cell " + i, expected[i], last.includes(i / 7, i % 7));
    }

    @Test public void twoStepMovePersistsThroughOpponentUndoAndIsReplacedAtBuild() {
        setup();
        assertFalse(g.select(g.board.pieceAt(0, 6)));
        expect();
        assertTrue(g.select(g.board.pieceAt(0, 0)));
        expect(PICK);
        assertEquals(Game.StepResult.OUTER_EDGE, g.step(Dir.LEFT));
        expect();
        g.step(Dir.DOWN);
        expect(Cue.SQUARE);
        g.step(Dir.DOWN);
        expect(Cue.SQUARE);
        assertTrue(g.finishMove());
        expect(CONFIRM);
        assertFalse(g.build(Dir.LEFT));
        expect();
        assertNull(g.lastMove());
        assertTrue(g.build(Dir.DOWN));
        expect(BUILD);
        highlighted(0, 7, 14);
        Game copy = g.snapshot();
        assertTrue(g.select(g.board.pieceAt(1, 5)));
        expect(PICK);
        g.step(Dir.LEFT);
        expect(Cue.ROUND);
        assertEquals(Game.StepResult.UNDONE, g.step(Dir.RIGHT));
        expect(UNDO);
        g.step(Dir.DOWN);
        expect(Cue.ROUND);
        g.step(Dir.LEFT);
        expect(Cue.ROUND);
        assertTrue(g.finishMove());
        expect(CONFIRM);
        highlighted(0, 7, 14);
        assertTrue(g.build(Dir.RIGHT));
        expect(BUILD);
        highlighted(12, 19, 18); // F2-F3-E3, not the undone E2
        assertTrue(copy.lastMove().includes(1, 0));
        assertTrue(copy.lastMove().includes(2, 0));
        assertFalse(copy.lastMove().includes(2, 4));
        start(2);
        expect();
    }

    @Test public void aiEnumerationIsSilentAndOnlyPlayedTurnIsHighlighted() {
        setup();
        List<Turn> legal = Turn.legal(g);
        assertFalse(legal.isEmpty());
        Game snapshot = g.snapshot();
        Turn answer = new Computer(Computer.Level.MEDIUM, 17, 500, 0).choose(snapshot);
        expect();
        assertNull(g.lastMove());
        assertTrue(answer.play(g));
        Cue movement = g.lastMove().shape == Board.Shape.ROUND ? Cue.ROUND : Cue.SQUARE;
        expect(movement, BUILD);
        assertEquals(Arrays.asList(0, 105), delays);
        int r = answer.row + answer.first.dr + (answer.second == null ? 0 : answer.second.dr);
        int c = answer.col + answer.first.dc + (answer.second == null ? 0 : answer.second.dc);
        int from = answer.row * 7 + answer.col;
        if (answer.second == null) highlighted(from, r * 7 + c);
        else highlighted(from, from + 7 * answer.first.dr + answer.first.dc, r * 7 + c);
        assertNull(snapshot.lastMove());
        Turn.legal(g);
        expect();
    }

    @Test public void straightD6ToD4HighlightsD5OnlyAfterBuild() {
        setup();
        Board.Piece square = g.board.pieceAt(0, 3);
        square.row = 5;
        assertTrue(g.select(square));
        expect(PICK);
        for (int i = 0; i < 2; i++) {
            assertEquals(Game.StepResult.MOVED, g.step(Dir.UP));
            expect(SQUARE);
        }
        assertTrue(g.finishMove());
        expect(CONFIRM);
        assertNull(g.lastMove());
        delays.clear();
        assertTrue(g.build(Dir.LEFT));
        expect(BUILD);
        assertEquals(Arrays.asList(0), delays);
        highlighted(38, 31, 24);
        start(2);
        assertNull(g.lastMove());
    }

    @Test public void undoSecondStepBeforeBuildingLeavesOnlyOneStep() {
        setup();
        assertTrue(g.select(g.board.pieceAt(1, 1)));
        assertEquals(Game.StepResult.MOVED, g.step(Dir.RIGHT));
        assertEquals(Game.StepResult.MOVED, g.step(Dir.DOWN));
        assertTrue(g.undo());
        assertTrue(g.finishMove());
        assertTrue(g.build(Dir.RIGHT));
        highlighted(8, 9);
    }

    @Test public void aiUsesOnlyClearBendAndPlaysOneDelayedWallCue() {
        setup();
        g.board.setWall(1, 1, Dir.RIGHT, 1); // B2-C2 blocked, B2-B3-C3 open
        AiTurn ai = new AiTurn(g, new Computer(Computer.Level.EASY, 1), Runnable::run, 1000, () -> {
            for (Turn t : Turn.legal(g.snapshot())) {
                if (t.row == 1 && t.col == 1 && t.first == Dir.DOWN && t.second == Dir.RIGHT) return t;
            }
            throw new AssertionError("Missing legal bend");
        });
        assertFalse(ai.poll(599));
        assertNull(g.lastMove());
        expect();
        assertTrue(ai.poll(600));
        highlighted(8, 15, 16);
        expect(ROUND, BUILD);
        assertEquals(Arrays.asList(0, 105), delays);
        assertFalse(ai.poll(800));
        expect();
    }

    @Test public void breakerUndoSoundsDifferentFromBreaking() {
        start(3);
        for (int i = 0; i < 6; i++) {
            assertTrue(g.place(0, i, i < 3 ? Board.Shape.SQUARE : Board.Shape.ROUND));
            expect(PLACE);
        }
        g.board.setWall(0, 0, Dir.DOWN, 1);
        assertTrue(g.select(g.board.pieceAt(0, 0)));
        expect(PICK);
        assertEquals(Game.StepResult.WALL_BREAKABLE, g.step(Dir.DOWN));
        expect();
        assertTrue(g.breakWall(Dir.DOWN));
        expect(BREAK);
        g.undo();
        expect(UNDO);
        assertNull(g.lastMove());
        assertTrue(g.breakWall(Dir.DOWN));
        expect(BREAK);
        assertTrue(g.finishMove());
        expect(CONFIRM);
        assertTrue(g.build(Dir.RIGHT));
        expect(BUILD);
        assertTrue(g.lastMove().brokeWall);
        highlighted(0, 7);
    }

    @Test public void cancelSelectionAndBacktrackThroughEveryPhase() {
        setup();
        assertTrue(g.select(g.board.pieceAt(0, 0)));
        expect(PICK);
        assertTrue(g.undo());
        expect(CANCEL);
        assertFalse(g.undo());
        expect();
        assertTrue(g.select(g.board.pieceAt(0, 0)));
        expect(PICK);
        assertFalse(g.finishMove());
        expect();
        g.step(Dir.DOWN);
        expect(SQUARE);
        g.step(Dir.DOWN);
        expect(SQUARE);
        assertTrue(g.finishMove());
        expect(CONFIRM);
        assertTrue(g.undo());
        expect(CANCEL);
        assertTrue(g.undo());
        expect(UNDO);
        assertEquals(Game.StepResult.UNDONE, g.step(Dir.UP));
        expect(UNDO);
        assertTrue(g.undo());
        expect(CANCEL);
        assertEquals(Game.Phase.SELECT, g.phase());
        assertNull(g.lastMove());
    }

    @Test public void timeoutOnlyPlaysMissingActions() {
        setup();
        assertTrue(g.select(g.board.pieceAt(0, 0)));
        expect(PICK);
        g.step(Dir.RIGHT);
        expect(Cue.SQUARE);
        g.timeOut();
        expect(BUILD);
        highlighted(0, 1);
        g.timeOut();
        expect(Cue.ROUND, BUILD);
        highlighted(12, 13);
    }

    @Test public void finalMoveRemainsVisibleOnResult() {
        setup();
        g.board.pieces.clear();
        g.board.pieces.add(new Board.Piece(0, 6, 1, Board.Shape.SQUARE));
        g.board.pieces.add(new Board.Piece(1, 0, 6, Board.Shape.ROUND));
        for (int r = 0; r < 6; r++) g.board.setWall(r, 2, Dir.RIGHT, 0);
        assertTrue(g.select(g.board.pieceAt(6, 1)));
        expect(PICK);
        g.step(Dir.RIGHT);
        expect(Cue.SQUARE);
        assertTrue(g.finishMove());
        expect(CONFIRM);
        assertTrue(g.build(Dir.RIGHT));
        expect(BUILD);
        assertEquals(Game.Phase.OVER, g.phase());
        highlighted(43, 44);
    }
}
