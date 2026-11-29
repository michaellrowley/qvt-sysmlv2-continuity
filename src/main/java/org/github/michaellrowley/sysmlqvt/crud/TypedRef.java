package org.github.michaellrowley.sysmlqvt.crud;

public record TypedRef(
    EntityKind kind,
    String id,
    int revision
) {
    public String ref() {
        return id + "@" + revision;
    }

    public static TypedRef of(CrudEntity entity) {
        return new TypedRef(entity.kind(), entity.id(), entity.revision());
    }
}
