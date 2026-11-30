package org.github.michaellrowley.sysmlqvt.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SysMLModel {
    private final Map<String, Artifact> latest = new LinkedHashMap<>();
    private final Map<String, Artifact> revisions = new LinkedHashMap<>();

    public Artifact addArtifact(Artifact artifact) {
        String revisionKey = artifact.ref();
        Artifact existing = revisions.putIfAbsent(revisionKey, artifact);
        Artifact stored = existing == null ? artifact : existing;
        Artifact current = latest.get(artifact.id());
        if (current == null || artifact.revision() >= current.revision()) {
            latest.put(artifact.id(), stored);
        }
        return stored;
    }

    public Artifact latest(String id) {
        Artifact artifact = latest.get(id);
        if (artifact == null) {
            throw new IllegalArgumentException("Unknown artifact: " + id);
        }
        return artifact;
    }

    public Artifact get(String ref) {
        if (ref.contains("@")) {
            Artifact artifact = revisions.get(ref);
            if (artifact == null) {
                throw new IllegalArgumentException("Unknown artifact revision: " + ref);
            }
            return artifact;
        }
        return latest(ref);
    }

    public Collection<Artifact> latestArtifacts() {
        return latest.values();
    }

    public Collection<Artifact> allArtifacts() {
        return revisions.values();
    }

}
