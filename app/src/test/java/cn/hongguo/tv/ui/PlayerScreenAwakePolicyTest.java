package cn.hongguo.tv.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlayerScreenAwakePolicyTest {
    @Test public void playingForegroundWindowStaysAwake() {
        assertTrue(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, true, false, false, true, false));
    }

    @Test public void preparationKeepsScreenAwakeAcrossEpisodeHandoff() {
        assertTrue(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, true, false, false, false, true));
    }

    @Test public void pausedOrBackgroundedWindowReturnsToSystemTimeout() {
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, true, true, false, true, false));
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                false, true, true, false, false, true, true));
    }

    @Test public void stoppedFailedOrInactiveWindowNeverStaysAwake() {
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, true, false, false, false, false));
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, true, false, true, true, true));
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, false, true, false, false, true, true));
        assertFalse(PlayerScreenAwakePolicy.shouldKeepAwake(
                true, true, false, false, false, true, true));
    }
}
