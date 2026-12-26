package com.wallgo.tv.ui;

import com.wallgo.tv.game.Board;
import com.wallgo.tv.game.Game;

/** Observes only live UI transitions. Search, legal enumeration and redraws are silent. */
public final class TurnFeedback {
    public enum Cue { PICK, PLACE, SQUARE, ROUND, BUILD, BREAK, NAVIGATE, CONFIRM, CANCEL, UNDO }
    public interface Output {
        void play(Cue cue, int delayMs);
    }

    private final Output output;
    private Game.LastMove previous;
    private int pieces, steps, breaks;
    private Game.Phase phase;

    public TurnFeedback(Game game, Output output) {
        this.output = output;
        remember(game);
    }

    private void remember(Game game) {
        previous = game.lastMove();
        pieces = game.board.pieces.size();
        steps = game.stepsUsed();
        breaks = game.breaksLeft(game.current());
        phase = game.phase();
    }

    private Cue step(Board.Shape shape) {
        return shape == Board.Shape.SQUARE ? Cue.SQUARE : Cue.ROUND;
    }

    public void changed(Game game) {
        Game.LastMove move = game.lastMove();
        if (move != previous) {
            // AI and timeout may complete both movement and wall in one UI update.
            if (steps == 0) output.play(move.brokeWall ? Cue.BREAK : step(move.shape), 0);
            output.play(Cue.BUILD, steps == 0 ? (move.brokeWall ? 155 : 105) : 0);
        } else if (game.board.pieces.size() > pieces) {
            output.play(Cue.PLACE, 0);
        } else if (phase == Game.Phase.SELECT && game.phase() == Game.Phase.MOVE) {
            output.play(Cue.PICK, 0);
        } else if (phase == Game.Phase.MOVE && game.phase() == Game.Phase.WALL) {
            output.play(Cue.CONFIRM, 0);
        } else if ((phase == Game.Phase.WALL && game.phase() == Game.Phase.MOVE)
                || (phase == Game.Phase.MOVE && game.phase() == Game.Phase.SELECT)) {
            output.play(Cue.CANCEL, 0);
        } else if (game.stepsUsed() < steps) {
            // Both Back and reversing a step reach this path.
            output.play(Cue.UNDO, 0);
        } else if (game.stepsUsed() > steps) {
            output.play(game.breaksLeft(game.current()) < breaks ? Cue.BREAK : step(game.active().shape), 0);
        }
        remember(game);
    }
}
