package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.ecore.EObject;

import java.util.LinkedHashMap;
import java.util.Map;

public record LifecycleOperation(
    String operator,
    String kind,
    String id,
    String parentId,
    String name,
    Map<String, String> properties,
    int line,
    EObject entity
) {
    public LifecycleOperation(
        String operator,
        String kind,
        String id,
        String parentId,
        String name,
        Map<String, String> properties,
        int line
    ) {
        this(operator, kind, id, parentId, name, properties, line, null);
    }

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
