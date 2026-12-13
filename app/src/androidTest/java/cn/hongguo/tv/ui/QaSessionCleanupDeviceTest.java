package cn.hongguo.tv.ui;

import android.test.InstrumentationTestCase;

/** Explicit recovery entry point; unknown QA sessions are preserved by the helper's identity guard. */
public final class QaSessionCleanupDeviceTest extends InstrumentationTestCase {
    public void testClearOnlyKnownSyntheticAccount() {
        QaAccountFixture.clearSynthetic(getInstrumentation().getTargetContext());
    }
}
