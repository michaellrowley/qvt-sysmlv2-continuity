package org.github.michaellrowley.sysmlqvt.qvt;

import java.util.List;

public record LifecycleScript(
    String name,
    List<LifecycleOperation> operations,
    List<String> diagnostics
) {
}
