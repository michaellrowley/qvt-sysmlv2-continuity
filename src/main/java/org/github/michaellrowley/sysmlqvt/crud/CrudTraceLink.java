package org.github.michaellrowley.sysmlqvt.crud;

public record CrudTraceLink(
    String id,
    String kind,
    String sourceRef,
    String targetRef,
    String status
) {
    public String key() {
        return kind + "|" + sourceRef + "|" + targetRef;
    }
}
