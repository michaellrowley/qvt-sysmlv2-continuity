package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.ecore.EObject;

import java.nio.file.Path;
import java.util.List;

public interface LifecycleArtifactGenerator {
    default void validate(
        Path workspaceRoot,
        EObject lifecycleWorkspace,
        LifecycleOperation operation
    ) {
    }

    void generate(
        Path workspaceRoot,
        EObject lifecycleWorkspace,
        List<String> resultEntityRefs
    );
}
