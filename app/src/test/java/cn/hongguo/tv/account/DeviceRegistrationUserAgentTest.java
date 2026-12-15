package cn.hongguo.tv.account;

import org.junit.Test;
import static org.junit.Assert.*;

/** Content and registration requests share the actual runtime Android UA. */
public final class DeviceRegistrationUserAgentTest {
    @Test public void nativeContentUserAgentIncludesTheCompleteAndroidBuildContract() {
        String value = DeviceRegistration.userAgent(null);
        assertEquals("com.phoenix.read/73932 (Linux; U; Android 16; zh_CN; 25053RT47C; "
                + "Build/BP2A.250605.031.A3; Cronet/TTNetVersion:04657795 2026-01-23 "
                + "QuicVersion:c67e9834 2025-09-08)", value);
        assertFalse("A UA cannot introduce another header", value.contains("\r") || value.contains("\n"));
        assertFalse("A UA cannot include an installation query", value.contains("device_id") || value.contains("iid="));
    }
}
