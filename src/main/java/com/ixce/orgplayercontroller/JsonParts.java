package com.ixce.orgplayercontroller;

import java.util.function.BiConsumer;

/** One ordered response per request sequence. Bounds include all fragments. */
public final class JsonParts {
    public static final int LIMIT = 262_144;
    private static final int MAX_TOTAL = 32 * 1024 * 1024;
    private final StringBuilder data = new StringBuilder();

    public static String fingerprint(String json) {
        try {
            var sha = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(sha.digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static void send(String json, BiConsumer<String, String> sink) {
        if (json.length() > MAX_TOTAL) {
            sink.accept("too_large", "");
        } else if (json.length() <= LIMIT) {
            sink.accept("ok", json);
        } else {
            for (int start = 0; start < json.length();) {
                int end = Math.min(json.length(), start + LIMIT);
                if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) end--;
                sink.accept("part", json.substring(start, end));
                start = end;
            }
            sink.accept("complete", Integer.toString(json.length()));
        }
    }

    public void append(String part) {
        if (part.isEmpty() || part.length() > LIMIT || part.length() > MAX_TOTAL - data.length()) {
            throw new IllegalArgumentException("Invalid response size");
        }
        data.append(part);
    }

    public String finish(String length) {
        if (data.isEmpty() || !Integer.toString(data.length()).equals(length)) {
            throw new IllegalArgumentException("Incomplete response");
        }
        return data.toString();
    }
}
