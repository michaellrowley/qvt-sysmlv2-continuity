package org.github.michaellrowley.sysmlqvt.crud;

public record ScriptRef(
    String name
) {
    public static ScriptRef parse(String value) {
        return new ScriptRef(value.startsWith("$")
            ? value.substring(1)
            : value);
    }
}
