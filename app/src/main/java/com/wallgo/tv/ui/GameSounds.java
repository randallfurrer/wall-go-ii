package com.wallgo.tv.ui;

import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;
import android.view.View;

import com.wallgo.tv.R;
import com.wallgo.tv.ui.TurnFeedback.Cue;

import java.util.EnumMap;

/** Asynchronous short effects. No audio focus, volume changes or blocking waits. */
final class GameSounds implements TurnFeedback.Output {
    private final View view;
    private final EnumMap<Cue, Integer> samples = new EnumMap<>(Cue.class);
    private SoundPool pool;
    private final Runnable delayedWall = () -> play(Cue.BUILD, 0);

    GameSounds(View view) {
        this.view = view;
    }

    void load() {
        if (pool != null) return;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            pool = new SoundPool.Builder().setAudioAttributes(attributes).setMaxStreams(4).build();
            load(Cue.NAVIGATE, R.raw.ui_navigate);
            load(Cue.CONFIRM, R.raw.ui_confirm);
            load(Cue.CANCEL, R.raw.ui_cancel);
            load(Cue.UNDO, R.raw.ui_undo);
            load(Cue.PICK, R.raw.pick_piece);
            load(Cue.PLACE, R.raw.place_piece);
            load(Cue.SQUARE, R.raw.step_square);
            load(Cue.ROUND, R.raw.step_round);
            load(Cue.BUILD, R.raw.build_wall);
            load(Cue.BREAK, R.raw.break_wall);
        } catch (RuntimeException failure) {
            Log.w("WallGo", "Effects unavailable", failure);
            release();
        }
    }

    private void load(Cue cue, int resource) {
        samples.put(cue, pool.load(view.getContext(), resource, 1));
    }

    @Override public void play(Cue cue, int delayMs) {
        if (pool == null) return;
        if (delayMs > 0) {
            view.postDelayed(delayedWall, delayMs);
            return;
        }
        int id = samples.get(cue);
        try {
            if (id != 0) pool.play(id, 0.75f, 0.75f, 1, 0, 1f);
        } catch (RuntimeException failure) {
            Log.w("WallGo", "Disabling effects after playback failure", failure);
            release();
        }
    }

    void cancelPending() {
        view.removeCallbacks(delayedWall);
    }

    void release() {
        cancelPending();
        if (pool != null) pool.release();
        pool = null;
        samples.clear();
    }
}
