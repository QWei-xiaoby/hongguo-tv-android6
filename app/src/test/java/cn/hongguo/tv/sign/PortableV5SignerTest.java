package cn.hongguo.tv.sign;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class PortableV5SignerTest {
    private static final String BASE =
            "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/";
    private static final String DEVICE_A = "1234567890123456";
    private static final String DEVICE_B = "1234567890123457";
    private static final String BODY = "{\"biz_param\":{\"video_platform\":1024}}";
    private static final long NOW = 1800000000000L;

    private static final class FixedRandom implements PortableV5Signer.RandomSource {
        @Override public void nextBytes(byte[] target) {
            Arrays.fill(target, (byte) 0x42);
        }

        @Override public double nextDouble() {
            return 0.5d;
        }
    }

    private static LinkedHashMap<String, String> ordered(String... pairs) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return out;
    }

    private static LinkedHashMap<String, String> baseQuery() {
        return ordered("aid", "8662", "device_id", DEVICE_A, "version_code", "73932");
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bodyHash(byte[] body) throws Exception {
        return MessageDigest.getInstance("MD5").digest(body);
    }

    @Test public void queryEncodingMatchesReference() {
        assertEquals("A%20z~*%21%27%28%20%29%2F%E4%B8%AD%2B%26%3D",
                PortableV5Signer.encodeQueryComponent("A z~*!'( )/\u4e2d+&="));
        assertEquals("1280*2772", PortableV5Signer.encodeQueryComponent("1280*2772"));
        assertEquals("a%2Fb%3Fc%23d%5Be%5D", PortableV5Signer.encodeQueryComponent("a/b?c#d[e]"));
        assertEquals("", PortableV5Signer.encodeQueryComponent(null));
    }

    @Test public void mapListAndRawUrlOverloadsAgreeAndKeepOrder() {
        LinkedHashMap<String, String> query = ordered(
                "z", "1", "a", "2", "resolution", "1280*2772", "q", "hello world");
        String rawQuery = "z=1&a=2&resolution=1280*2772&q=hello%20world";
        byte[] body = utf8(BODY);
        PortableV5Signer.Result byMap = new PortableV5Signer(new FixedRandom())
                .sign(BASE, query, body, NOW, DEVICE_A);
        List<PortableV5Signer.QueryParam> list = Arrays.asList(
                new PortableV5Signer.QueryParam("z", "1"),
                new PortableV5Signer.QueryParam("a", "2"),
                new PortableV5Signer.QueryParam("resolution", "1280*2772"),
                new PortableV5Signer.QueryParam("q", "hello world"));
        PortableV5Signer.Result byList = new PortableV5Signer(new FixedRandom())
                .sign(BASE, list, body, NOW, DEVICE_A);
        PortableV5Signer.Result byUrl = new PortableV5Signer(new FixedRandom())
                .signUrl(BASE + "?" + rawQuery, body, NOW, DEVICE_A);

        assertTrue(byMap.url.startsWith(BASE + "?" + rawQuery + "&ts=1800000000&_rticket="));
        assertEquals(byMap.url, byList.url);
        assertEquals(byMap.url, byUrl.url);
        assertEquals(byMap.headers, byList.headers);
        assertEquals(byMap.headers, byUrl.headers);
        assertEquals(byMap.url, byMap.getUrl());
        assertEquals(byMap.headers, byMap.getHeaders());
    }

    @Test public void signUrlStripsExistingTicketFieldsBeforeRetuning() {
        LinkedHashMap<String, String> query = ordered(
                "aid", "8662", "resolution", "1280*2772");
        String raw = "aid=8662&ts=1&_rticket=2&resolution=1280*2772";
        byte[] body = utf8(BODY);
        PortableV5Signer.Result expected = new PortableV5Signer(new FixedRandom())
                .sign(BASE, query, body, NOW, DEVICE_A);
        PortableV5Signer.Result stripped = new PortableV5Signer(new FixedRandom())
                .signUrl(BASE + "?" + raw, body, NOW, DEVICE_A);
        assertEquals(expected.url, stripped.url);
        assertEquals(expected.headers, stripped.headers);
    }

    @Test public void signUrlRejectsNonCanonicalQueryBoundaries() {
        PortableV5Signer signer = new PortableV5Signer(new FixedRandom());
        byte[] body = utf8(BODY);
        String[] invalid = {
                BASE + "?",
                BASE + "?aid=8662?version_code=73932",
                BASE + "?&aid=8662&version_code=73932",
                BASE + "?aid=8662&version_code=73932&",
                BASE + "?aid=8662&&version_code=73932",
                BASE + "?aid",
                BASE + "?=8662",
                BASE + "?aid=8662=1",
                BASE + "?aid=8662+1",
                BASE + "?aid=8662%2f1",
                BASE + "?%61id=8662",
                BASE + "?aid=hello%20world%GG",
                BASE + "?aid=hello%2",
                BASE + "?aid=%7E",
                BASE + "?aid=%2A",
                BASE + "?aid=%C0%AF",
                BASE + "?aid=%E4%B8",
                BASE + "?aid=a/b",
                BASE + "?aid=a b",
                BASE + "?aid=\u4e2d",
                BASE + "?q=hello+world",
                BASE + "?ts=0180000000&_rticket=1800000000000",
                BASE + "?ts=1800000000&_rticket=0180000000000",
                BASE + "?ts=1234567890123&_rticket=1800000000000",
                BASE + "?ts=1800000000&_rticket=12345678901234567",
                BASE + "?ts=&_rticket=1800000000000",
                BASE + "?device_id=0123456789&aid=8662",
                BASE + "?iid=0123456789&aid=8662",
                BASE + "?device_id=" + repeat("1", 25),
                BASE + "\n?aid=8662",
                BASE + "?aid=8662\n",
                BASE + "?q=" + repeat("a", 8192)
        };
        for (String url : invalid) {
            assertInvalid(() -> signer.signUrl(url, body, NOW, DEVICE_A));
        }
    }

    @Test public void signUrlAcceptsFullCanonicalEncoding() {
        LinkedHashMap<String, String> query = ordered(
                "aid", "8662",
                "q", "hello world/\u4e2d!'()~+&=",
                "resolution", "1280*2772",
                "empty", "");
        String rawQuery = "aid=8662"
                + "&q=hello%20world%2F%E4%B8%AD%21%27%28%29~%2B%26%3D"
                + "&resolution=1280*2772&empty=";
        byte[] body = utf8(BODY);
        PortableV5Signer.Result expected = new PortableV5Signer(new FixedRandom())
                .sign(BASE, query, body, NOW, DEVICE_A);
        PortableV5Signer.Result byUrl = new PortableV5Signer(new FixedRandom())
                .signUrl(BASE + "?" + rawQuery, body, NOW, DEVICE_A);
        assertEquals(expected.url, byUrl.url);
        assertEquals(expected.headers, byUrl.headers);
    }

    @Test public void numericQueryIdsRejectLeadingZerosAndOverlongValues() {
        PortableV5Signer signer = new PortableV5Signer(new FixedRandom());
        byte[] body = utf8(BODY);
        for (String invalid : new String[]{
                "0123456789", "123456789", repeat("1", 25), "1234567890abc"}) {
            assertInvalid(() -> signer.sign(BASE, ordered("device_id", invalid),
                    body, NOW, DEVICE_A));
            assertInvalid(() -> signer.sign(BASE, ordered("iid", invalid),
                    body, NOW, DEVICE_A));
            assertInvalid(() -> signer.signUrl(BASE + "?iid=" + invalid,
                    body, NOW, DEVICE_A));
        }
    }

    @Test public void branchTuningFollowsThlContractAndOptionalTwelve() throws Exception {
        byte[] body = utf8(BODY);
        PortableV5Signer.Result thl = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        assertEquals(0, thl.selector);
        assertEquals(0, thl.branch);
        assertEquals(NOW, thl.requestTicketMillis);
        assertTrue(thl.url.endsWith("&ts=1800000000&_rticket=1800000000000"));

        PortableV5Signer.Result twelve = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A, PortableV5Signer.TuningMode.SELECTOR_12);
        assertEquals(12, twelve.selector);
        assertEquals(0, twelve.branch);
        assertEquals(NOW + 24L, twelve.requestTicketMillis);
        assertEquals("1800000000024", twelve.headers.get("x-ss-req-ticket"));
        assertTrue(twelve.url.endsWith("&_rticket=1800000000024"));
        assertNotEquals(thl.url, twelve.url);

        // At NEXT the offset-0 selector is in the avoided third branch, so Ht advances by 1.
        long next = NOW + 1L;
        String rejected = "aid=8662&device_id=" + DEVICE_A
                + "&version_code=73932&ts=1800000000&_rticket=1800000000001";
        assertEquals(1, PortableV5Signer.selector(rejected, bodyHash(body), 1800000000L) % 3);
        PortableV5Signer.Result advanced = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, next, DEVICE_A);
        assertEquals(6, advanced.selector);
        assertEquals(next + 1L, advanced.requestTicketMillis);
        assertEquals("1800000000002", advanced.headers.get("x-ss-req-ticket"));
    }

    @Test public void bodyNullEmptyAndNonEmptyFollowJsTruthiness() {
        byte[] body = utf8(BODY);
        PortableV5Signer.Result withBody = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        PortableV5Signer.Result noBody = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), null, NOW, DEVICE_A);
        PortableV5Signer.Result emptyBody = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), new byte[0], NOW, DEVICE_A);

        // Both select an accepted offset-0 branch, so the signed URL is identical while
        // the body-derived digest/header/stub must change.
        assertEquals(withBody.url, noBody.url);
        assertFalse(noBody.headers.containsKey("x-ss-stub"));
        assertEquals(7, noBody.headers.size());
        assertEquals("A6EEAF80FDAD6B40946CB8756B4B08E5", withBody.headers.get("x-ss-stub"));
        assertEquals("D41D8CD98F00B204E9800998ECF8427E", emptyBody.headers.get("x-ss-stub"));
        assertEquals(8, withBody.headers.size());
        assertEquals(8, emptyBody.headers.size());
        assertEquals(withBody.headers.get("x-khronos"), noBody.headers.get("x-khronos"));
        assertEquals(withBody.headers.get("x-ladon"), noBody.headers.get("x-ladon"));
        assertEquals(withBody.headers.get("x-argus"), noBody.headers.get("x-argus"));
        assertEquals(withBody.headers.get("x-helios"), noBody.headers.get("x-helios"));
        assertNotEquals(withBody.headers.get("x-gorgon"), noBody.headers.get("x-gorgon"));
        assertNotEquals(withBody.headers.get("x-medusa"), noBody.headers.get("x-medusa"));
        assertNotEquals(withBody.headers.get("x-medusa"), emptyBody.headers.get("x-medusa"));
        assertNotEquals(noBody.headers.get("x-medusa"), emptyBody.headers.get("x-medusa"));
        assertNotEquals(withBody.headers.get("x-gorgon"), emptyBody.headers.get("x-gorgon"));
    }

    @Test public void deviceIdAndQueryInputsAreBoundIntoSignature() {
        byte[] body = utf8(BODY);
        LinkedHashMap<String, String> withoutDevice =
                ordered("aid", "8662", "version_code", "73932");
        PortableV5Signer.Result first = new PortableV5Signer(new FixedRandom())
                .sign(BASE, withoutDevice, body, NOW, DEVICE_A);
        PortableV5Signer.Result otherDevice = new PortableV5Signer(new FixedRandom())
                .sign(BASE, withoutDevice, body, NOW, DEVICE_B);

        assertEquals(first.url, otherDevice.url);
        assertEquals(first.headers.get("x-gorgon"), otherDevice.headers.get("x-gorgon"));
        assertEquals(first.headers.get("x-helios"), otherDevice.headers.get("x-helios"));
        assertEquals(first.headers.get("x-khronos"), otherDevice.headers.get("x-khronos"));
        assertNotEquals(first.headers.get("x-medusa"), otherDevice.headers.get("x-medusa"));

        LinkedHashMap<String, String> reversed =
                ordered("version_code", "73932", "aid", "8662");
        PortableV5Signer.Result reordered = new PortableV5Signer(new FixedRandom())
                .sign(BASE, reversed, body, NOW, DEVICE_A);
        assertNotEquals(first.url, reordered.url);
        assertNotEquals(first.headers.get("x-medusa"), reordered.headers.get("x-medusa"));

        LinkedHashMap<String, String> changed = ordered("aid", "8662", "version_code", "73933");
        PortableV5Signer.Result changedResult = new PortableV5Signer(new FixedRandom())
                .sign(BASE, changed, body, NOW, DEVICE_A);
        assertNotEquals(first.url, changedResult.url);
        assertNotEquals(first.headers.get("x-medusa"), changedResult.headers.get("x-medusa"));
    }

    @Test public void sequentialCallsAdvanceProfileCounterAndFreshInstancesRepeat() {
        PortableV5Signer signer = new PortableV5Signer(new FixedRandom());
        byte[] body = utf8(BODY);
        PortableV5Signer.Result first = signer.sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        PortableV5Signer.Result second = signer.sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        PortableV5Signer.Result fresh = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A);

        assertEquals(fresh.url, first.url);
        assertEquals(fresh.url, second.url);
        assertEquals(fresh.headers, first.headers);
        assertEquals(fresh.headers.get("x-gorgon"), second.headers.get("x-gorgon"));
        assertEquals(fresh.headers.get("x-helios"), second.headers.get("x-helios"));
        assertNotEquals(first.headers.get("x-medusa"), second.headers.get("x-medusa"));
    }

    @Test public void randomnessChangesNonceAndKeyedHeadersOnly() {
        byte[] body = utf8(BODY);
        PortableV5Signer.RandomSource alternative = new PortableV5Signer.RandomSource() {
            @Override public void nextBytes(byte[] target) {
                Arrays.fill(target, (byte) 0x43);
            }

            @Override public double nextDouble() {
                return 0.25d;
            }
        };
        PortableV5Signer.Result fixed = new PortableV5Signer(new FixedRandom())
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        PortableV5Signer.Result other = new PortableV5Signer(alternative)
                .sign(BASE, baseQuery(), body, NOW, DEVICE_A);
        assertEquals(fixed.url, other.url);
        assertEquals(fixed.headers.get("x-khronos"), other.headers.get("x-khronos"));
        assertEquals(fixed.headers.get("x-ladon"), other.headers.get("x-ladon"));
        assertEquals(fixed.headers.get("x-argus"), other.headers.get("x-argus"));
        assertEquals(fixed.headers.get("x-ss-stub"), other.headers.get("x-ss-stub"));
        assertNotEquals(fixed.headers.get("x-gorgon"), other.headers.get("x-gorgon"));
        assertNotEquals(fixed.headers.get("x-helios"), other.headers.get("x-helios"));
        assertNotEquals(fixed.headers.get("x-medusa"), other.headers.get("x-medusa"));
    }

    @Test public void invalidRandomDoublesAreRejected() {
        double[] invalid = {Double.NaN, Double.POSITIVE_INFINITY, -0.001d, 1.0d, 1.5d};
        for (final double value : invalid) {
            PortableV5Signer.RandomSource bad = new PortableV5Signer.RandomSource() {
                @Override public void nextBytes(byte[] target) {
                    Arrays.fill(target, (byte) 0x42);
                }

                @Override public double nextDouble() {
                    return value;
                }
            };
            try {
                new PortableV5Signer(bad).sign(BASE, baseQuery(), utf8(BODY), NOW, DEVICE_A);
                fail("accepted random double " + value);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
        PortableV5Signer.RandomSource largestValid = new PortableV5Signer.RandomSource() {
            @Override public void nextBytes(byte[] target) {
                Arrays.fill(target, (byte) 0x7f);
            }

            @Override public double nextDouble() {
                return 0.999999999999d;
            }
        };
        PortableV5Signer.Result result = new PortableV5Signer(largestValid)
                .sign(BASE, baseQuery(), utf8(BODY), NOW, DEVICE_A);
        assertEquals(52, result.headers.get("x-gorgon").length());
        assertEquals(48, result.headers.get("x-helios").length());
    }

    @Test public void malformedInputsAreRejected() {
        PortableV5Signer signer = new PortableV5Signer(new FixedRandom());
        byte[] body = utf8(BODY);
        assertInvalid(() -> signer.sign("", baseQuery(), body, NOW, DEVICE_A));
        assertInvalid(() -> signer.sign(BASE + "?x=1", baseQuery(), body, NOW, DEVICE_A));
        assertInvalid(() -> signer.sign(BASE + "#f", baseQuery(), body, NOW, DEVICE_A));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, -1L, DEVICE_A));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, 0x100000000L * 1000L, DEVICE_A));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, NOW, "0123456789"));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, NOW, "123456789"));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, NOW, "1234567890123456789012345"));
        assertInvalid(() -> signer.sign(BASE, baseQuery(), body, NOW, "1234567890abc"));

        LinkedHashMap<String, String> reservedTs = ordered("aid", "8662", "ts", "1");
        assertInvalid(() -> signer.sign(BASE, reservedTs, body, NOW, DEVICE_A));
        LinkedHashMap<String, String> reservedTicket = ordered("_rticket", "1");
        assertInvalid(() -> signer.sign(BASE, reservedTicket, body, NOW, DEVICE_A));
        List<PortableV5Signer.QueryParam> withNull =
                Collections.singletonList(new PortableV5Signer.QueryParam("a", "1"));
        withNull = new ArrayList<>(withNull);
        withNull.add(null);
        final List<PortableV5Signer.QueryParam> nullList = withNull;
        assertInvalid(() -> signer.sign(BASE, nullList, body, NOW, DEVICE_A));
        assertInvalid(() -> signer.signUrl("?aid=8662", body, NOW, DEVICE_A));
        assertInvalid(() -> signer.signUrl(BASE + "#frag", body, NOW, DEVICE_A));

        final String loneSurrogate = new String(new char[]{'\ud800'});
        assertInvalid(() -> signer.sign(BASE, ordered("q", loneSurrogate), body, NOW, DEVICE_A));
    }

    private interface Action {
        void run();
    }

    private static void assertInvalid(Action action) {
        try {
            action.run();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test public void sharedSignerIsThreadSafeAndCountersStayUnique() throws Exception {
        final PortableV5Signer signer = new PortableV5Signer(new FixedRandom());
        final byte[] body = utf8(BODY);
        final int threads = 8;
        final int callsPerThread = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<PortableV5Signer.Result>>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    List<PortableV5Signer.Result> local = new ArrayList<>();
                    for (int i = 0; i < callsPerThread; i++) {
                        local.add(signer.sign(BASE, baseQuery(), body, NOW, DEVICE_A));
                    }
                    return local;
                }));
            }
            start.countDown();
            Set<String> medusas = new HashSet<>();
            int calls = 0;
            for (Future<List<PortableV5Signer.Result>> future : futures) {
                for (PortableV5Signer.Result result : future.get(20, TimeUnit.SECONDS)) {
                    assertEquals(268, result.headers.get("x-medusa").length());
                    assertEquals(48, result.headers.get("x-helios").length());
                    assertEquals(52, result.headers.get("x-gorgon").length());
                    assertEquals(8, result.headers.size());
                    assertTrue(result.selector % 3 != 1);
                    assertTrue(medusas.add(result.headers.get("x-medusa")));
                    calls++;
                }
            }
            assertEquals(threads * callsPerThread, calls);
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static String repeat(String value, int count) {
        StringBuilder out = new StringBuilder(value.length() * count);
        for (int i = 0; i < count; i++) out.append(value);
        return out.toString();
    }
}
