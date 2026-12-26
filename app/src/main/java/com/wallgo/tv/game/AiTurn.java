package com.wallgo.tv.game;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;

/** One UI-owned job. The worker sees only a snapshot and never posts to a View. */
public final class AiTurn {
    private final Game live;
    private final int turn, placed, player;
    private final Computer computer;
    private final FutureTask<Turn> task;
    private final Turn fallback;
    private final long cutoffMs;
    private boolean closed;

    public AiTurn(Game live, Computer.Level level, long seed, Executor executor, long timeLeftMs) {
        this(live, new Computer(level, seed), executor,
                Math.min(level.hardMs, Math.max(0, timeLeftMs - 250)), null);
    }

    AiTurn(Game live, Computer computer, Executor executor, long cutoffMs, Callable<Turn> worker) {
        this.live = live;
        this.computer = computer;
        this.cutoffMs = cutoffMs;
        player = live.current();
        turn = live.turn();
        placed = live.board.pieces.size();
        Game copy = live.snapshot();
        List<Turn> legal = Turn.legal(copy);
        if (legal.isEmpty()) throw new IllegalArgumentException("No decision pending");
        fallback = legal.get(0);
        task = new FutureTask<>(worker == null ? () -> computer.choose(copy) : worker);
        executor.execute(task);
    }

    public void cancel() {
        closed = true;
        computer.cancel();
        task.cancel(true);
    }

    /** Called on the UI thread. Never waits for an unfinished worker. */
    public boolean poll(long elapsedMs) {
        if (closed) return false;
        if (elapsedMs < cutoffMs && (elapsedMs < 600 || !task.isDone())) return false;
        Turn choice = null;
        if (task.isDone() && !task.isCancelled()) {
            try {
                choice = task.get();
            } catch (ExecutionException failed) {
                // A worker failure must not strand the game.
                System.err.println("Wall Go II AI failed: " + failed.getCause());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        cancel();
        if (turn != live.turn() || player != live.current() || placed != live.board.pieces.size()
                || live.phase() == Game.Phase.OVER) return false;
        if (choice != null && choice.play(live)) played = choice;
        else if (fallback.play(live)) played = fallback;
        else throw new IllegalStateException("Position changed while AI was thinking");
        return true;
    }

    private Turn played;
    public Turn played() { return played; }
}
