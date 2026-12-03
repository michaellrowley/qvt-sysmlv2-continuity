package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.ecore.EObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record LifecycleOperation(
    String operator,
    String kind,
    String id,
    String parentId,
    String name,
    Map<String, String> properties,
    int line,
    EObject entity,
    Map<String, List<EObject>> references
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
        this(
            operator,
            kind,
            id,
            parentId,
            name,
            properties,
            line,
            null,
            Map.of()
        );
    }

    public LifecycleOperation(
        String operator,
        String kind,
        String id,
        String parentId,
        String name,
        Map<String, String> properties,
        int line,
        EObject entity
    ) {
        this(
            operator,
            kind,
            id,
            parentId,
            name,
            properties,
            line,
            entity,
            Map.of()
        );
    }

    public LifecycleOperation {
        properties = properties == null
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(properties);
        Map<String, List<EObject>> referenceCopy = new LinkedHashMap<>();
        if (references != null) {
            references.forEach((feature, targets) ->
                referenceCopy.put(feature, List.copyOf(targets))
            );
        }
        references = referenceCopy;
    }

    public String property(String name) {
        return properties.get(name);
    }

    public List<EObject> references(String featureName) {
        return references.getOrDefault(featureName, List.of());
    }

    public String property(String name, String defaultValue) {
        String value = properties.get(name);
        return value == null ? defaultValue : value;
    }
}
