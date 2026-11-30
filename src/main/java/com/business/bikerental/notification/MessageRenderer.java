package com.business.bikerental.notification;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure text rendering: fills {key} placeholders; unknown keys become "-" (never a raw "{key}" in front of a customer). */
public final class MessageRenderer {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z]+)}");

    private MessageRenderer() {}

    public static String render(String pattern, Map<String, String> vars) {
        Matcher m = PLACEHOLDER.matcher(pattern);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String v = vars.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(v == null || v.isBlank() ? "-" : v));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** WhatsApp template parameters: ordered, and free of newlines (the Cloud API rejects them). */
    public static List<String> whatsappParams(NotificationType type, Map<String, String> vars) {
        List<String> out = new ArrayList<>();
        for (String key : type.params()) {
            String v = vars.get(key);
            out.add(v == null || v.isBlank() ? "-" : v.replaceAll("\\s*[\\r\\n\\t]+\\s*", " ").trim());
        }
        return out;
    }

    public static List<String> placeholdersIn(String pattern) {
        Matcher m = PLACEHOLDER.matcher(pattern);
        List<String> keys = new ArrayList<>();
        while (m.find()) keys.add(m.group(1));
        return keys;
    }
}
