/*
 * SPDX-License-Identifier: GPL-3.0-only
 * Part of the V5 playback signing component derived from the THL portable
 * reference implementation; modified for this project on 2026-12-15.
 * See LICENSES/GPL-3.0-only.txt for the license text.
 */
package cn.hongguo.tv.api;

import cn.hongguo.tv.account.ContentBody;
import cn.hongguo.tv.account.DeviceRegistration;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verified THL portable-v5 playback request contract.
 *
 * <p>The signer receives the exact ordered query and raw body bytes and returns
 * the branch-tuned URL plus the eight signer-owned headers. Validation below
 * runs before transport so a mismatched URL/body/ticket can never be sent.</p>
 */
final class PlaybackV5 {
    private static final String HOST_NAME = "api5-normal-sinfonlineb.fqnovel.com";
    static final String HOST = "https://" + HOST_NAME;
    static final String PATH = "/novel/player/multi_video_model/v1/";
    static final String BASE_URL = HOST + PATH;

    private static final String[] SIGNED_HEADERS = {
            "x-gorgon", "x-khronos", "x-ladon", "x-argus",
            "x-helios", "x-medusa", "x-ss-req-ticket", "x-ss-stub"
    };
    private static final Pattern TAIL = Pattern.compile(
            "ts=(0|[1-9][0-9]{0,11})&_rticket=(0|[1-9][0-9]{0,15})");
    private static final Pattern HEX52 = Pattern.compile("[0-9A-Fa-f]{52}");
    private static final Pattern REGISTERED_ID = Pattern.compile("[1-9][0-9]{9,23}");
    private static final Pattern VIDEO_ID = Pattern.compile("[1-9][0-9]{0,29}");

    private PlaybackV5() { }

    static final class Query {
        final String name;
        final String value;

        Query(String name, String value) {
            if (name == null || name.isEmpty() || value == null
                    || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
                throw new IllegalArgumentException("Invalid playback query");
            this.name = name;
            this.value = value;
        }
    }

    static final class Result {
        final String finalUrl;
        final Map<String, String> headers;

        Result(String finalUrl, Map<String, String> headers) {
            this.finalUrl = finalUrl;
            this.headers = headers == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    interface Signer {
        Result sign(String baseUrl, List<Query> orderedQuery, byte[] body,
                    long nowMillis, String deviceId) throws IOException;
    }

    static final class SigningException extends IOException {
        private final String code;

        SigningException(String code) {
            super(message(code));
            this.code = code;
        }

        String code() { return code; }

        private static String message(String code) {
            if ("REQUEST".equals(code)) return "播放签名请求格式异常";
            if ("VERIFY".equals(code)) return "播放签名校验失败";
            return "播放签名暂不可用";
        }
    }

    static final class Request {
        final String url;
        final Map<String, String> headers;
        final byte[] body;
        final long epochSeconds;
        final long requestTicketMillis;

        Request(String url, Map<String, String> headers, byte[] body,
                long epochSeconds, long requestTicketMillis) {
            this.url = url;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.body = body.clone();
            this.epochSeconds = epochSeconds;
            this.requestTicketMillis = requestTicketMillis;
        }
    }

    static String rawMultiBody(String vid) {
        if (!isVideoId(vid)) throw new IllegalArgumentException("Invalid video id");
        return "{\"biz_param\":{"
                + "\"detail_page_version\":0,"
                + "\"device_level\":3,"
                + "\"disable_digg_stat\":false,"
                + "\"need_all_video_definition\":true,"
                + "\"need_mp4_align\":false,"
                + "\"use_os_player\":false,"
                + "\"use_server_dns\":false,"
                + "\"video_platform\":1024"
                + "},\"mixed_video_id_map\":{\"1004\":["
                + org.json.JSONObject.quote(vid)
                + "]}}";
    }

    static boolean isVideoId(String value) {
        return value != null && VIDEO_ID.matcher(value).matches();
    }

    static byte[] body(String vid) {
        return rawMultiBody(vid).getBytes(StandardCharsets.UTF_8);
    }

    static List<Query> query(String[] identity) {
        if (identity == null || identity.length < 3
                || !isRegisteredId(identity[0])
                || !isRegisteredId(identity[1])
                || !isOpaqueId(identity[2]))
            throw new IllegalArgumentException("Invalid identity");
        List<Query> values = new ArrayList<>();
        for (Map.Entry<String, String> entry : DeviceRegistration.profile(null).entrySet()) {
            if ("iid".equals(entry.getKey()) || "device_id".equals(entry.getKey())
                    || "cdid".equals(entry.getKey())) continue;
            values.add(new Query(entry.getKey(), entry.getValue()));
        }
        // Order is part of the signed query and the golden vector.
        values.add(new Query("iid", identity[1]));
        values.add(new Query("device_id", identity[0]));
        values.add(new Query("cdid", identity[2]));
        return Collections.unmodifiableList(values);
    }

    static Map<String, String> baseHeaders(String accountCookie, String accountToken, String installId)
            throws SigningException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DeviceRegistration.userAgent(null));
        headers.put("Accept", "application/json; charset=utf-8,application/x-protobuf");
        headers.put("Content-Type", "application/json; charset=UTF-8");
        headers.put("x-xs-from-web", "0");
        headers.put("x-tt-request-tag", "t=0;n=0");
        headers.put("sdk-version", "2");
        headers.put("passport-sdk-version", DeviceRegistration.passportSdkVersion());
        headers.put("x-vc-bdturing-sdk-version", "3.7.2.cn");
        headers.put("x-tt-dt", "");
        String cookie = playbackCookie(accountCookie, installId);
        if (!cookie.isEmpty()) headers.put("cookie", cookie);
        if (accountToken != null && !accountToken.isEmpty()) {
            if (accountToken.indexOf('\r') >= 0 || accountToken.indexOf('\n') >= 0)
                throw new SigningException("REQUEST");
            headers.put("x-tt-token", accountToken);
        }
        return headers;
    }

    /**
     * Keep every account cookie, replace only a stale install_id with this
     * installation's identity, and keep a guest request anonymous.
     */
    static String playbackCookie(String accountCookie, String installId) throws SigningException {
        List<String> parts = new ArrayList<>();
        if (accountCookie != null && !accountCookie.isEmpty()) {
            if (accountCookie.indexOf('\r') >= 0 || accountCookie.indexOf('\n') >= 0)
                throw new SigningException("REQUEST");
            for (String part : accountCookie.split(";")) {
                String one = part.trim();
                if (one.isEmpty()) continue;
                int equals = one.indexOf('=');
                String name = equals < 0 ? one : one.substring(0, equals).trim();
                if ("install_id".equalsIgnoreCase(name)) continue;
                parts.add(one);
            }
        }
        if (installId != null && !installId.isEmpty()) {
            if (installId.indexOf('\r') >= 0 || installId.indexOf('\n') >= 0
                    || installId.indexOf(';') >= 0)
                throw new SigningException("REQUEST");
            parts.add("install_id=" + installId);
        }
        StringBuilder joined = new StringBuilder();
        for (String part : parts) {
            if (joined.length() > 0) joined.append("; ");
            joined.append(part);
        }
        return joined.toString();
    }

    static String encodeQuery(List<Query> orderedQuery) throws SigningException {
        if (orderedQuery == null || orderedQuery.isEmpty()) throw new SigningException("REQUEST");
        StringBuilder out = new StringBuilder();
        for (Query pair : orderedQuery) {
            if (pair == null) throw new SigningException("REQUEST");
            if (out.length() > 0) out.append('&');
            out.append(encode(pair.name)).append('=').append(encode(pair.value));
        }
        return out.toString();
    }

    private static String encode(String value) throws SigningException {
        try {
            return URLEncoder.encode(value, "UTF-8")
                    .replace("+", "%20").replace("%7E", "~");
        } catch (java.io.UnsupportedEncodingException failure) {
            throw new SigningException("REQUEST");
        }
    }

    static Request signAndVerify(Signer signer, String[] identity, String accountCookie,
                                 String accountToken, long nowMillis, byte[] body)
            throws IOException {
        if (signer == null || identity == null || body == null || body.length == 0
                || nowMillis <= 0)
            throw new SigningException("REQUEST");
        List<Query> orderedQuery;
        Map<String, String> base;
        try {
            orderedQuery = query(identity);
            base = baseHeaders(accountCookie, accountToken, identity[1]);
        } catch (IllegalArgumentException error) {
            throw new SigningException("REQUEST");
        }
        Result result;
        try {
            result = signer.sign(BASE_URL, orderedQuery, body.clone(), nowMillis, identity[0]);
        } catch (SigningException error) {
            throw error;
        } catch (IOException | RuntimeException error) {
            throw new SigningException("SIGN");
        }
        return verify(result, orderedQuery, base, body, nowMillis);
    }

    static Request verify(Result result, List<Query> orderedQuery, Map<String, String> baseHeaders,
                          byte[] body, long nowMillis) throws SigningException {
        if (result == null || result.finalUrl == null || result.headers == null
                || orderedQuery == null || baseHeaders == null
                || body == null || nowMillis <= 0)
            throw new SigningException("VERIFY");
        URI uri;
        try {
            uri = new URI(result.finalUrl);
        } catch (URISyntaxException error) {
            throw new SigningException("VERIFY");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null || uri.getRawQuery() == null
                || !(uri.getPort() == -1 || uri.getPort() == 443)
                || !HOST_NAME.equalsIgnoreCase(uri.getHost())
                || !(HOST_NAME.equalsIgnoreCase(uri.getRawAuthority())
                || (HOST_NAME + ":443").equalsIgnoreCase(uri.getRawAuthority()))
                || !PATH.equals(uri.getRawPath()) || !PATH.equals(uri.getPath()))
            throw new SigningException("VERIFY");

        String prefix;
        try {
            prefix = encodeQuery(orderedQuery) + "&";
        } catch (SigningException error) {
            throw new SigningException("VERIFY");
        }
        String query = uri.getRawQuery();
        if (!query.startsWith(prefix)) throw new SigningException("VERIFY");
        String tail = query.substring(prefix.length());
        Matcher tuned = TAIL.matcher(tail);
        if (!tuned.matches()) throw new SigningException("VERIFY");
        long timestamp, ticket;
        try {
            timestamp = Long.parseLong(tuned.group(1));
            ticket = Long.parseLong(tuned.group(2));
        } catch (NumberFormatException error) {
            throw new SigningException("VERIFY");
        }
        if (timestamp != nowMillis / 1000L
                || !tuned.group(1).equals(Long.toString(timestamp))
                || !tuned.group(2).equals(Long.toString(ticket))
                || ticket < nowMillis || ticket - nowMillis > 1023L)
            throw new SigningException("VERIFY");

        Map<String, String> canonical = new LinkedHashMap<>();
        for (String name : SIGNED_HEADERS) {
            String value = null;
            for (Map.Entry<String, String> entry : result.headers.entrySet()) {
                if (entry.getKey() != null && name.equalsIgnoreCase(entry.getKey())) {
                    if (value != null) throw new SigningException("VERIFY");
                    value = entry.getValue();
                }
            }
            if (!safeHeaderValue(value)) throw new SigningException("VERIFY");
            canonical.put(name, value);
        }
        if (!String.valueOf(timestamp).equals(canonical.get("x-khronos"))
                || !String.valueOf(ticket).equals(canonical.get("x-ss-req-ticket")))
            throw new SigningException("VERIFY");
        String stub;
        try { stub = ContentBody.digest(body); }
        catch (IOException error) { throw new SigningException("VERIFY"); }
        if (!stub.equals(canonical.get("x-ss-stub"))) throw new SigningException("VERIFY");
        if (!HEX52.matcher(canonical.get("x-gorgon")).matches()) throw new SigningException("VERIFY");

        byte[] argus = decodeBase64(canonical.get("x-argus"));
        byte[] ladon = decodeBase64(canonical.get("x-ladon"));
        if (argus == null || argus.length != 4 || littleEndian(argus) != timestamp)
            throw new SigningException("VERIFY");
        if (ladon == null || ladon.length != 4 || bigEndian(ladon) != timestamp)
            throw new SigningException("VERIFY");
        byte[] helios = decodeBase64(canonical.get("x-helios"));
        byte[] medusa = decodeBase64(canonical.get("x-medusa"));
        if (helios == null || helios.length < 36
                || medusa == null || medusa.length < 100)
            throw new SigningException("VERIFY");
        // API 23 没有 java.util.stream（API 24+），用循环等价实现
        for (String key : result.headers.keySet()) {
            if (key == null || !containsIgnoreCase(SIGNED_HEADERS, key))
                throw new SigningException("VERIFY");
        }

        Map<String, String> headers = new LinkedHashMap<>(baseHeaders);
        headers.putAll(canonical);
        return new Request(result.finalUrl, headers, body, timestamp, ticket);
    }

    private static boolean safeHeaderValue(String value) {
        if (value == null || value.length() > 8192) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x1f || c == 0x7f) return false;
        }
        return true;
    }

    private static boolean containsIgnoreCase(String[] values, String value) {
        for (String candidate : values)
            if (candidate.equalsIgnoreCase(value)) return true;
        return false;
    }

    private static long littleEndian(byte[] value) {
        return (value[0] & 0xffL) | ((value[1] & 0xffL) << 8)
                | ((value[2] & 0xffL) << 16) | ((value[3] & 0xffL) << 24);
    }

    private static long bigEndian(byte[] value) {
        return ((value[0] & 0xffL) << 24) | ((value[1] & 0xffL) << 16)
                | ((value[2] & 0xffL) << 8) | (value[3] & 0xffL);
    }

    static byte[] decodeBase64(String value) {
        if (value == null || value.isEmpty() || (value.length() & 3) != 0) return null;
        int length = value.length();
        int padding = 0;
        if (value.charAt(length - 1) == '=') {
            padding++;
            if (value.charAt(length - 2) == '=') padding++;
        }
        int dataLength = length - padding;
        if (dataLength == 0) return null;
        for (int i = 0; i < dataLength; i++) {
            if (b64(value.charAt(i)) < 0) return null;
        }
        for (int i = dataLength; i < length; i++) {
            if (value.charAt(i) != '=') return null;
        }
        int last = b64(value.charAt(dataLength - 1));
        if ((padding == 2 && (last & 0x0f) != 0)
                || (padding == 1 && (last & 0x03) != 0))
            return null;

        byte[] out = new byte[length / 4 * 3 - padding];
        int at = 0;
        for (int i = 0; i < length; i += 4) {
            int a = b64(value.charAt(i)), b = b64(value.charAt(i + 1));
            int c = value.charAt(i + 2) == '=' ? 0 : b64(value.charAt(i + 2));
            int d = value.charAt(i + 3) == '=' ? 0 : b64(value.charAt(i + 3));
            if (a < 0 || b < 0 || c < 0 || d < 0) return null;
            out[at++] = (byte) ((a << 2) | (b >> 4));
            if (i + 2 < dataLength) out[at++] = (byte) ((b << 4) | (c >> 2));
            if (i + 3 < dataLength) out[at++] = (byte) ((c << 6) | d);
        }
        return at == out.length ? out : null;
    }

    private static boolean isRegisteredId(String value) {
        return value != null && REGISTERED_ID.matcher(value).matches();
    }

    private static boolean isOpaqueId(String value) {
        if (value == null || value.isEmpty() || value.length() > 128) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x21 || c > 0x7e) return false;
        }
        return true;
    }

    private static int b64(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        return -1;
    }
}
