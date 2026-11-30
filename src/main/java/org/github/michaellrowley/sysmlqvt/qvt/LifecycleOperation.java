package org.github.michaellrowley.sysmlqvt.qvt;

import java.util.LinkedHashMap;
import java.util.Map;

public record LifecycleOperation(
    String operator,
    String kind,
    String id,
    String parentId,
    String name,
    Map<String, String> properties,
    int line
) {
    public LifecycleOperation {
        properties = properties == null
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(properties);
    }

    public String property(String name) {
        return properties.get(name);
    }

    public String property(String name, String defaultValue) {
        String value = properties.get(name);
        return value == null ? defaultValue : value;
    }
}
