package com.jstore.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small placeholder map: {key} in a text is replaced by the value. */
public final class Ph {
    private final Map<String, String> values = new LinkedHashMap<>();

    public static Ph of(String... keyValuePairs) {
        Ph ph = new Ph();
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            ph.put(keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return ph;
    }

    public Ph put(String key, Object value) {
        values.put(key, String.valueOf(value));
        return this;
    }

    public Ph putAll(Ph other) {
        values.putAll(other.values);
        return this;
    }

    public String apply(String text) {
        if (text == null) {
            return "";
        }
        String result = text;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    public List<String> apply(List<String> lines) {
        return lines.stream().map(this::apply).toList();
    }
}
