package com.relieflink.member1_resident;
// Shared internal request and event representation for the web backend.

import com.relieflink.shared.ReliefException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One internal request or event, represented as string fields:
 *
 * <pre>type=INCIDENT_CREATE&amp;reqId=R-1&amp;location=Galle&amp;description=4+people+trapped</pre>
 *
 * The legacy URL-encoding helpers remain for compatibility with the shared domain services.
 */
public final class Message {

    private final Map<String, String> fields = new LinkedHashMap<>();

    public Message(String type) {
        fields.put("type", type);
    }

    private Message() {
    }

    public static Message of(String type) {
        return new Message(type);
    }

    public String type() {
        return fields.getOrDefault("type", "");
    }

    public Message put(String key, Object value) {
        if (value != null) {
            fields.put(key, String.valueOf(value));
        }
        return this;
    }

    public boolean has(String key) {
        return fields.containsKey(key);
    }

    public String get(String key) {
        return fields.get(key);
    }

    public String get(String key, String def) {
        return fields.getOrDefault(key, def);
    }

    public int getInt(String key, int def) {
        String v = fields.get(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public long getLong(String key, long def) {
        String v = fields.get(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Returns a non-blank field or throws a validation error. */
    public String require(String key) throws ReliefException {
        String v = fields.get(key);
        if (v == null || v.isBlank()) {
            throw new ReliefException("Missing required field: " + key);
        }
        return v.trim();
    }

    public Map<String, String> fields() {
        return Collections.unmodifiableMap(fields);
    }

    /** Stores a list of nested messages as key.count, key.0, key.1 ... */
    public Message putList(String key, List<Message> items) {
        put(key + ".count", items.size());
        for (int i = 0; i < items.size(); i++) {
            put(key + "." + i, items.get(i).encode());
        }
        return this;
    }

    public List<Message> getList(String key) {
        int n = getInt(key + ".count", 0);
        List<Message> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String raw = get(key + "." + i);
            if (raw != null) {
                try {
                    out.add(decode(raw));
                } catch (ReliefException ignored) {
                    // skip malformed nested item
                }
            }
        }
        return out;
    }

    /** Encodes to one line WITHOUT the trailing newline. */
    public String encode() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
              .append('=')
              .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    public static Message decode(String line) throws ReliefException {
        if (line == null || line.isBlank()) {
            throw new ReliefException("Empty message");
        }
        Message m = new Message();
        try {
            for (String pair : line.trim().split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String k = eq < 0 ? pair : pair.substring(0, eq);
                String v = eq < 0 ? "" : pair.substring(eq + 1);
                m.fields.put(URLDecoder.decode(k, StandardCharsets.UTF_8),
                             URLDecoder.decode(v, StandardCharsets.UTF_8));
            }
        } catch (IllegalArgumentException e) {
            throw new ReliefException("Malformed message: " + e.getMessage());
        }
        if (!m.fields.containsKey("type")) {
            throw new ReliefException("Message has no type");
        }
        return m;
    }

    @Override
    public String toString() {
        return encode();
    }
}
