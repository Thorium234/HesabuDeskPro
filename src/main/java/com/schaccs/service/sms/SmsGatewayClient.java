package com.schaccs.service.sms;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.prefs.Preferences;

/**
 * Sends SMS through an Android phone running the free open-source "SMS Gateway for Android"
 * app in Local Server mode. The desktop app and the phone only need to be on the same
 * Wi-Fi / hotspot: no internet and no paid SMS provider is required. Messages are sent
 * from the phone's own SIM.
 */
public final class SmsGatewayClient {

    private static final Preferences PREFS = Preferences.userNodeForPackage(SmsGatewayClient.class);
    private static final String K_HOST = "sms.host";
    private static final String K_PORT = "sms.port";
    private static final String K_USER = "sms.user";
    private static final String K_PASS = "sms.pass";

    private static final SmsGatewayClient INSTANCE = new SmsGatewayClient();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private SmsGatewayClient() {
    }

    public static SmsGatewayClient getInstance() {
        return INSTANCE;
    }

    // ---- settings ----------------------------------------------------------------

    public String getHost() {
        return PREFS.get(K_HOST, "");
    }

    public int getPort() {
        return PREFS.getInt(K_PORT, 8080);
    }

    public String getUsername() {
        return PREFS.get(K_USER, "sms");
    }

    public String getPassword() {
        return revealPassword(PREFS.get(K_PASS, ""));
    }

    public void saveSettings(String host, int port, String username, String password) {
        PREFS.put(K_HOST, host == null ? "" : host.trim());
        PREFS.putInt(K_PORT, port);
        PREFS.put(K_USER, username == null ? "" : username.trim());
        PREFS.put(K_PASS, protectPassword(password));
    }

    /** Encrypts a gateway password before it is written to OS preferences. */
    static String protectPassword(String password) {
        if (password == null || password.isBlank()) {
            return "";
        }
        return "enc:" + com.schaccs.util.CredentialCrypto.encrypt(password.trim());
    }

    /** Reads both encrypted values and legacy plaintext values. */
    static String revealPassword(String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        if (stored.startsWith("enc:")) {
            try {
                return com.schaccs.util.CredentialCrypto.decrypt(
                        stored.substring("enc:".length()));
            } catch (RuntimeException e) {
                // A key change or damaged value must not crash the SMS screen.
                return "";
            }
        }
        return stored;
    }

    public boolean isConfigured() {
        return !getHost().isBlank();
    }

    // ---- API ---------------------------------------------------------------------

    public record Result(boolean ok, String detail) {
    }

    /** Checks that the phone is reachable and the credentials are accepted. */
    public Result testConnection() {
        if (!isConfigured()) {
            return new Result(false, "Enter the phone's IP address first.");
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + "/messages?limit=1"))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", authHeader())
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            int code = resp.statusCode();
            if (code == 401 || code == 403) {
                return new Result(false, "Phone reached, but username/password were rejected.");
            }
            return new Result(true, "Connected to the phone (HTTP " + code + ").");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, "Interrupted.");
        } catch (IOException | IllegalArgumentException e) {
            return new Result(false, "Cannot reach the phone: " + e.getMessage()
                    + ". Check the IP, that the app's Local Server is ON, and both devices share the same Wi-Fi.");
        }
    }

    /** Queues one SMS on the phone. {@code phone} must already be in +254... format. */
    public Result send(String phone, String text) {
        if (!isConfigured()) {
            return new Result(false, "Gateway not configured");
        }
        try {
            // Current API
            String modern = "{\"textMessage\":{\"text\":" + json(text) + "},\"phoneNumbers\":[" + json(phone) + "]}";
            HttpResponse<String> resp = post("/messages", modern);
            if (resp.statusCode() == 404 || resp.statusCode() == 405) {
                // Older app versions
                String legacy = "{\"message\":" + json(text) + ",\"phoneNumbers\":[" + json(phone) + "]}";
                resp = post("/message", legacy);
            }
            int code = resp.statusCode();
            if (code >= 200 && code < 300) {
                return new Result(true, "Queued on phone");
            }
            if (code == 401 || code == 403) {
                return new Result(false, "Wrong username/password");
            }
            return new Result(false, "Phone replied HTTP " + code);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, "Interrupted");
        } catch (IOException | IllegalArgumentException e) {
            return new Result(false, "Cannot reach phone");
        }
    }

    private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", authHeader())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private String baseUrl() {
        return "http://" + getHost().trim() + ":" + getPort();
    }

    private String authHeader() {
        String raw = getUsername() + ":" + getPassword();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
