package org.github.michaellrowley.sysmlqvt.crud;

import java.util.LinkedHashMap;
import java.util.Map;

public record CrudScriptStatement(
    ScriptOperator operator,
    EntityKind kind,
    String id,
    String name,
    String language,
    Map<String, Object> properties,
    String sourceText,
    int line
) {
    public CrudScriptStatement {
        properties = properties == null
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(properties);
    }
}
