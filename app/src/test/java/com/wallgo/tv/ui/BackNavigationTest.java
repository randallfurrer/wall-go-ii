package com.wallgo.tv.ui;

import com.wallgo.tv.game.Game;
import com.wallgo.tv.game.Turn;
import com.wallgo.tv.input.Button;
import com.wallgo.tv.rules.RuleSet;
import com.wallgo.tv.ui.GameView.Confirmation;
import com.wallgo.tv.ui.GameView.Screen;

import org.junit.Test;
import java.util.Random;

import static org.junit.Assert.*;

public class BackNavigationTest {
    @Test public void backFromAnyPauseOptionGoesHomeWithoutConfirmation() {
        for (int i = 0; i < 3; i++) {
            assertEquals(Screen.HOME, Screen.pauseTarget(Button.BACK, i));
            assertEquals(Screen.GAME, Screen.pauseTarget(Button.MENU, i));
            assertEquals(Screen.PAUSE, Screen.pauseTarget(Button.DOWN, i));
        }
    }

    @Test public void onlyResumeReturnsDirectlyToPlay() {
        assertEquals(Screen.GAME, Screen.pauseTarget(Button.OK, 0));
        assertEquals(Screen.CONFIRM, Screen.pauseTarget(Button.OK, 1));
        assertEquals(Screen.CONFIRM, Screen.pauseTarget(Button.OK, 2));
    }

    @Test public void backAndDefaultOkKeepMatchEvenWhenChangingGameMode() {
        for (Screen origin : new Screen[]{Screen.PAUSE, Screen.HOME, Screen.DIFFICULTY}) {
            int[] calls = {0, 0};
            Confirmation prompt = new Confirmation(origin, 2, () -> calls[0]++);
            Runnable cancel = () -> calls[1]++;
            prompt.resolve(Button.DOWN, 1, cancel);
            prompt.resolve(Button.MENU, 1, cancel);
            assertArrayEquals(new int[]{0, 0}, calls);
            prompt.resolve(Button.BACK, 1, cancel);
            prompt.resolve(Button.OK, 0, cancel);
            assertArrayEquals(new int[]{0, 2}, calls);
            prompt.resolve(Button.OK, 1, cancel);
            assertArrayEquals(new int[]{1, 2}, calls);
        }
    }

    @Test public void offerResumeAndProtectOnlyUnfinishedMatches() {
        assertFalse(Screen.hasLiveMatch(null));
        Game g = new Game(2, new RuleSet(), new Random(23));
        for (int i = 0; i < 90 && g.phase() != Game.Phase.OVER; i++) {
            assertTrue(Screen.hasLiveMatch(g));
            assertTrue(Turn.legal(g).get(0).play(g));
        }
        assertEquals(Game.Phase.OVER, g.phase());
        assertFalse(Screen.hasLiveMatch(g));
    }
}
