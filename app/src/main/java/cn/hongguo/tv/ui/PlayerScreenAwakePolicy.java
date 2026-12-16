package cn.hongguo.tv.ui;

/** Decides whether the player window should suppress the system screen saver. */
final class PlayerScreenAwakePolicy {
    private PlayerScreenAwakePolicy() { }

    static boolean shouldKeepAwake(boolean foreground, boolean activeWindow,
                                   boolean playbackWanted, boolean userPaused, boolean failed,
                                   boolean playing, boolean loading) {
        return foreground && activeWindow && playbackWanted && !userPaused && !failed
                && (playing || loading);
    }
}
