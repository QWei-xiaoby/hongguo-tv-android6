package cn.hongguo.tv.account;

import org.junit.Test;
import static org.junit.Assert.*;

/** Content and registration requests share the actual runtime Android UA. */
public final class DeviceRegistrationUserAgentTest {
    @Test public void nativeContentUserAgentIncludesTheCompleteAndroidBuildContract() {
        String value = DeviceRegistration.userAgent(null);
        assertTrue("The distribution package and version must be retained", value.startsWith("com.phoenix.read/74732 "));
        assertTrue("The anonymous player route requires the Android environment portion", value.contains("(Linux; U; Android "));
        assertTrue("The language and device separators must be preserved", value.contains("; zh_CN; "));
        assertTrue("The platform Build component must be present", value.contains("; Build/"));
        assertTrue("The content HTTP SDK format must be complete", value.endsWith(";tt-ok/3.12.13.20)"));
        assertFalse("A UA cannot introduce another header", value.contains("\r") || value.contains("\n"));
        assertFalse("A UA cannot include an installation query", value.contains("device_id") || value.contains("iid="));
    }
}
