package cn.hongguo.tv.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LibraryLayoutTest {
    @Test public void favoriteGridUsesFiveDenseColumnsOnTvAndShortPhone() {
        assertEquals(5, LibraryActivity.favoriteColumnsForContentWidthDp(864));
        assertEquals(5, LibraryActivity.favoriteColumnsForContentWidthDp(816));
    }

    @Test public void favoriteGridDropsColumnsOnNarrowViewportsWithoutOverflow() {
        assertEquals(3, LibraryActivity.favoriteColumnsForContentWidthDp(504));
        assertEquals(1, LibraryActivity.favoriteColumnsForContentWidthDp(184));
        assertEquals(1, LibraryActivity.favoriteColumnsForContentWidthDp(1));
        assertEquals(1, LibraryActivity.favoriteColumnsForContentWidthDp(0));
    }

    @Test public void favoriteGridNeverExceedsDenseDesktopWidth() {
        assertEquals(5, LibraryActivity.favoriteColumnsForContentWidthDp(3000));
    }
}
