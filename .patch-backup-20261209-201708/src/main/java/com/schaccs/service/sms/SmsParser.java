package com.schaccs.service.sms;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses the text produced by Fee Reminder -> "Copy SMS Template":
 *
 * <pre>
 * To: 0712345678
 * Dear Mr X, this is a reminder ...
 *
 * To: 0722...
 * ...
 * </pre>
 */
public final class SmsParser {

    private SmsParser() {
    }

    public record Entry(String rawPhone, String phone, String message) {
    }

    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String rawPhone = null;
        StringBuilder body = new StringBuilder();
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.regionMatches(true, 0, "To:", 0, 3)) {
                flush(out, rawPhone, body);
                rawPhone = trimmed.substring(3).trim();
                body.setLength(0);
            } else if (rawPhone != null) {
                if (trimmed.isEmpty()) {
                    if (body.length() > 0) {
                        flush(out, rawPhone, body);
                        rawPhone = null;
                        body.setLength(0);
                    }
                } else {
                    if (body.length() > 0) {
                        body.append(' ');
                    }
                    body.append(trimmed);
                }
            }
        }
        flush(out, rawPhone, body);
        return out;
    }

    private static void flush(List<Entry> out, String rawPhone, StringBuilder body) {
        if (rawPhone != null && body.length() > 0) {
            out.add(new Entry(rawPhone, normalizeKenyan(rawPhone), body.toString()));
        }
    }

    /** Returns +254XXXXXXXXX, or null when the number cannot be used. */
    public static String normalizeKenyan(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.replaceAll("[\\s\\-()]", "");
        if (s.startsWith("+")) {
            s = s.substring(1);
        } else if (s.startsWith("00")) {
            s = s.substring(2);
        } else if (s.startsWith("0") && s.length() == 10) {
            s = "254" + s.substring(1);
        } else if (s.length() == 9 && (s.startsWith("7") || s.startsWith("1"))) {
            s = "254" + s;
        }
        if (!s.matches("\\d{11,15}")) {
            return null;
        }
        if (s.startsWith("254") && s.length() != 12) {
            return null;
        }
        return "+" + s;
    }
}
