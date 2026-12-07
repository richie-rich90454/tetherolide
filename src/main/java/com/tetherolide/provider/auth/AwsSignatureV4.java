package com.tetherolide.provider.auth;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * AWS Signature Version 4 for header-based signing. The signer is
 * deterministic for a given timestamp and header set, so the official AWS
 * example vectors can be asserted exactly. It never logs the secret key.
 */
public final class AwsSignatureV4 {

    public static final String ALGORITHM = "AWS4-HMAC-SHA256";
    public static final String TERMINATOR = "aws4_request";
    public static final String EMPTY_PAYLOAD_HASH =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final DateTimeFormatter AMZ_DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SHA_ALGORITHM = "SHA-256";

    private final String accessKeyId;
    private final String secretAccessKey;
    private final String sessionToken;
    private final String region;
    private final String service;

    public AwsSignatureV4(String accessKeyId, String secretAccessKey, String sessionToken,
            String region, String service) {
        if (isEmpty(accessKeyId) || isEmpty(secretAccessKey) || isEmpty(region)
                || isEmpty(service)) {
            throw new IllegalArgumentException(
                    "Access key, secret key, region and service are required");
        }
        this.accessKeyId = accessKeyId;
        this.secretAccessKey = secretAccessKey;
        this.sessionToken = sessionToken == null ? "" : sessionToken;
        this.region = region;
        this.service = service;
    }

    /**
     * Signs one request and returns the headers to add: Authorization,
     * x-amz-date, x-amz-content-sha256 and, when present, x-amz-security-token.
     */
    public Map<String, String> sign(String method, String url, Map<String, String> headers,
            byte[] payload, long timestampMillis) {
        if (isEmpty(method)) {
            throw new IllegalArgumentException("HTTP method is required");
        }
        URI target;
        try {
            target = new URI(url);
        } catch (URISyntaxException invalid) {
            throw new IllegalArgumentException("Invalid request URL", invalid);
        }
        if (target.getHost() == null) {
            throw new IllegalArgumentException("Request URL has no host");
        }
        String payloadHash = payload == null ? EMPTY_PAYLOAD_HASH : sha256Hex(payload);
        Map<String, String> merged = new TreeMap<String, String>();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().trim().length() > 0) {
                    merged.put(entry.getKey().trim().toLowerCase(java.util.Locale.ROOT),
                            entry.getValue() == null ? "" : entry.getValue());
                }
            }
        }
        if (!merged.containsKey("host")) {
            merged.put("host", hostHeader(target));
        }
        if (!merged.containsKey("x-amz-date")) {
            merged.put("x-amz-date", AMZ_DATE.format(Instant.ofEpochMilli(timestampMillis)));
        }
        if (this.sessionToken.length() > 0 && !merged.containsKey("x-amz-security-token")) {
            merged.put("x-amz-security-token", this.sessionToken);
        }
        String amzDate = merged.get("x-amz-date");
        if (amzDate.length() < 8) {
            throw new IllegalArgumentException("x-amz-date must be an ISO 8601 basic timestamp");
        }
        String dateStamp = amzDate.substring(0, 8);

        StringBuilder canonicalHeaders = new StringBuilder();
        StringBuilder signedHeaders = new StringBuilder();
        for (Map.Entry<String, String> entry : merged.entrySet()) {
            String name = entry.getKey();
            if (signedHeaders.length() > 0) {
                signedHeaders.append(';');
            }
            signedHeaders.append(name);
            canonicalHeaders.append(name).append(':').append(trimAll(entry.getValue()))
                    .append('\n');
        }

        String canonicalRequest = method + "\n"
                + canonicalUri(target) + "\n"
                + canonicalQuery(target) + "\n"
                + canonicalHeaders.toString() + "\n"
                + signedHeaders.toString() + "\n"
                + payloadHash;
        String scope = dateStamp + "/" + this.region + "/" + this.service + "/" + TERMINATOR;
        String stringToSign = ALGORITHM + "\n"
                + amzDate + "\n"
                + scope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));
        byte[] signingKey = signingKey(dateStamp);
        String signature = hex(hmac(signingKey, stringToSign));

        Map<String, String> result = new LinkedHashMap<String, String>();
        result.put("Authorization", ALGORITHM + " Credential=" + this.accessKeyId + "/" + scope
                + ", SignedHeaders=" + signedHeaders.toString()
                + ", Signature=" + signature);
        result.put("x-amz-date", amzDate);
        result.put("x-amz-content-sha256", payloadHash);
        if (merged.containsKey("x-amz-security-token")) {
            result.put("x-amz-security-token", merged.get("x-amz-security-token"));
        }
        return result;
    }

    private byte[] signingKey(String dateStamp) {
        byte[] dateKey = hmac(("AWS4" + this.secretAccessKey)
                .getBytes(StandardCharsets.UTF_8), dateStamp);
        byte[] regionKey = hmac(dateKey, this.region);
        byte[] serviceKey = hmac(regionKey, this.service);
        return hmac(serviceKey, TERMINATOR);
    }

    private static String hostHeader(URI target) {
        String host = target.getHost();
        int port = target.getPort();
        if (port < 0 || isDefaultPort(target.getScheme(), port)) {
            return host;
        }
        return host + ":" + port;
    }

    private static boolean isDefaultPort(String scheme, int port) {
        return ("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443);
    }

    // shortcut: the raw path is signed as supplied; upgrade to segment
    // normalization if a provider endpoint starts sending dot segments.
    private static String canonicalUri(URI target) {
        String path = target.getRawPath();
        if (path == null || path.length() == 0) {
            return "/";
        }
        return path;
    }

    // shortcut: the query is sorted as supplied; callers pass a percent-encoded
    // URL, upgrade to decode-and-re-encode if an endpoint sends raw spaces.
    private static String canonicalQuery(URI target) {
        String query = target.getRawQuery();
        if (query == null || query.length() == 0) {
            return "";
        }
        String[] parts = query.split("&");
        List<String> pairs = new ArrayList<String>();
        for (int index = 0; index < parts.length; index++) {
            if (parts[index].length() == 0) {
                continue;
            }
            if (parts[index].indexOf('=') < 0) {
                pairs.add(parts[index] + "=");
            } else {
                pairs.add(parts[index]);
            }
        }
        Collections.sort(pairs);
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < pairs.size(); index++) {
            if (index > 0) {
                result.append('&');
            }
            result.append(pairs.get(index));
        }
        return result.toString();
    }

    private static String trimAll(String value) {
        String text = value == null ? "" : value.trim();
        StringBuilder result = new StringBuilder(text.length());
        boolean previousSpace = false;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == ' ') {
                if (!previousSpace) {
                    result.append(' ');
                }
                previousSpace = true;
            } else {
                result.append(current);
                previousSpace = false;
            }
        }
        return result.toString();
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException unavailable) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", unavailable);
        }
    }

    private static String sha256Hex(byte[] value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(SHA_ALGORITHM);
            return hex(digest.digest(value));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static String hex(byte[] value) {
        char[] digits = "0123456789abcdef".toCharArray();
        StringBuilder result = new StringBuilder(value.length * 2);
        for (int index = 0; index < value.length; index++) {
            int current = value[index] & 0xFF;
            result.append(digits[current >> 4]);
            result.append(digits[current & 0x0F]);
        }
        return result.toString();
    }

    private static boolean isEmpty(String value) {
        return value == null || value.length() == 0;
    }
}
