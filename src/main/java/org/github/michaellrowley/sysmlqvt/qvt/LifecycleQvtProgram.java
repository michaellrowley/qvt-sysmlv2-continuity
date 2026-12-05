package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.m2m.qvt.oml.BasicModelExtent;
import org.eclipse.m2m.qvt.oml.ExecutionContextImpl;
import org.eclipse.m2m.qvt.oml.ExecutionDiagnostic;
import org.eclipse.m2m.qvt.oml.ModelExtent;
import org.eclipse.m2m.qvt.oml.TransformationExecutor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LifecycleQvtProgram {
    public LifecycleQvtEngine.Result execute(
        LifecycleStore store,
        Path transformation,
        boolean dryRun
    ) {
        EObject workspace = store.workspace();
        List<EObject> requests = list(workspace, "operations");
        requests.clear();

        TransformationExecutor executor =
            new TransformationExecutor(
                org.eclipse.emf.common.util.URI.createFileURI(
                    transformation.toAbsolutePath().toString()
                ),
                store.resourceSet().getPackageRegistry()
            );
        Diagnostic load = executor.loadTransformation();
        if (load.getSeverity() >= Diagnostic.ERROR) {
            executor.cleanup();
            return failure("QVT-O load failed: " + diagnosticMessages(load));
        }

        ExecutionDiagnostic execution;
        try {
            ModelExtent extent = new BasicModelExtent(
                new ArrayList<>(List.of(workspace))
            );
            ExecutionContextImpl context = new ExecutionContextImpl();
            context.setConfigProperty("keepModeling", true);
            execution = executor.execute(context, new ModelExtent[]{extent});
        } finally {
            executor.cleanup();
        }
        if (execution.getSeverity() != Diagnostic.OK) {
            return failure(
                "QVT-O authoring program failed: "
                    + execution.getMessage()
            );
        }

        List<LifecycleOperation> operations =
            requests.stream()
                .map(LifecycleQvtProgram::toOperation)
                .toList();
        if (operations.isEmpty()) {
            return failure(
                "QVT-O authoring program produced no lifecycle operations"
            );
        }
        return new LifecycleQvtEngine().execute(
            store,
            operations,
            dryRun
        );
    }

    private static LifecycleOperation toOperation(EObject request) {
        Map<String, String> properties = new LinkedHashMap<>();
        put(properties, "statement", string(request, "statement"));
        put(properties, "constraint",
            string(request, "constraintExpression"));
        put(properties, "constraint_variables",
            string(request, "constraintVariables"));
        put(properties, "signature", string(request, "signature"));
        put(properties, "language", string(request, "language"));
        put(properties, "functionName", string(request, "functionName"));
        put(properties, "outputType", string(request, "outputType"));
        put(properties, "base_type", string(request, "baseType"));
        put(properties, "expected", string(request, "expected"));
        put(properties, "result", string(request, "result"));
        put(properties, "evidence", string(request, "evidence"));

        EObject entity = reference(request, "entity");
        if (entity != null) {
            putIfAbsent(properties, "statement", string(entity, "statement"));
            putIfAbsent(properties, "constraint",
                string(entity, "constraintExpression"));
            putIfAbsent(properties, "constraint_variables",
                string(entity, "constraintVariables"));
            putIfAbsent(properties, "functionName",
                string(entity, "functionName"));
            putIfAbsent(properties, "outputType",
                string(entity, "outputType"));
            putIfAbsent(properties, "base_type",
                string(entity, "baseType"));
            putIfAbsent(properties, "language", string(entity, "language"));
            putIfAbsent(properties, "evidence",
                string(entity, "evidence"));
        }

        return new LifecycleOperation(
            string(request, "operator"),
            string(request, "kind"),
            string(request, "id"),
            null,
            string(request, "name"),
            properties,
            integer(request, "line"),
            entity,
            references(request)
        );
    }

    private static Map<String, List<EObject>> references(EObject request) {
        Map<String, List<EObject>> references = new LinkedHashMap<>();
        for (EReference feature : request.eClass().getEAllReferences()) {
            if (feature.isContainment()) {
                continue;
            }
            Object value = request.eGet(feature);
            List<EObject> targets = new ArrayList<>();
            if (feature.isMany()) {
                if (value instanceof Iterable<?> values) {
                    for (Object target : values) {
                        if (target instanceof EObject object) {
                            targets.add(object);
                        }
                    }
                }
            } else if (value instanceof EObject target) {
                targets.add(target);
            }
            if (!targets.isEmpty()) {
                references.put(feature.getName(), targets);
            }
        }
        return references;
    }

    private static LifecycleQvtEngine.Result failure(String diagnostic) {
        return new LifecycleQvtEngine.Result(
            false,
            diagnostic,
            List.of(),
            List.of()
        );
    }

    private static String diagnosticMessages(Diagnostic diagnostic) {
        StringBuilder messages =
            new StringBuilder(diagnostic.getMessage());
        for (Diagnostic child : diagnostic.getChildren()) {
            messages.append("\n").append(child.getMessage());
        }
        return messages.toString();
    }

    private static void put(
        Map<String, String> properties,
        String key,
        String value
    ) {
        if (value != null && !value.isBlank()) {
            properties.put(key, value);
        }
    }

    private static void putIfAbsent(
        Map<String, String> properties,
        String key,
        String value
    ) {
        if ((properties.get(key) == null || properties.get(key).isBlank())
            && value != null && !value.isBlank()) {
            properties.put(key, value);
        }
    }

    private static int integer(EObject object, String featureName) {
        Object value = value(object, featureName);
        return value instanceof Integer number ? number : 1;
    }

    private static String string(EObject object, String featureName) {
        Object value = value(object, featureName);
        return value == null ? null : String.valueOf(value);
    }

    private static EObject reference(EObject object, String featureName) {
        Object value = value(object, featureName);
        return value instanceof EObject target ? target : null;
    }

    private static Object value(EObject object, String featureName) {
        var feature = object.eClass().getEStructuralFeature(featureName);
        return feature == null ? null : object.eGet(feature);
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> list(EObject object, String featureName) {
        return (List<EObject>) object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
    }

}
