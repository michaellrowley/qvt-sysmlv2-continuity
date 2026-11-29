package org.github.michaellrowley.sysmlqvt.crud;

import java.util.List;

public record CrudScriptResult(
    boolean successful,
    List<CrudResult> operations,
    List<String> diagnostics,
    List<String> outputPaths
) {
}
