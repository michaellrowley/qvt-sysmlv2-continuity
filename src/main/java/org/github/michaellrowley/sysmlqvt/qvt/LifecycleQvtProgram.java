package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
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
        put(properties, "concern", string(request, "concernRef"));
        put(properties, "conops", string(request, "conopsRef"));
        put(properties, "stakeholder_needs",
            String.join(",", strings(request, "stakeholderNeedRefs")));
        put(properties, "domain", string(request, "domainRef"));
        put(properties, "subsystem", string(request, "subsystemRef"));
        put(properties, "requirement", string(request, "requirementRef"));
        put(properties, "behavior", string(request, "behaviorRef"));
        put(properties, "entrypoint", string(request, "entrypointRef"));
        put(properties, "cpp_implementation",
            string(request, "cppImplementationRef"));
        put(properties, "build_target", string(request, "buildTargetRef"));
        put(properties, "test_suite", string(request, "testSuiteRef"));
        put(properties, "test_case", string(request, "testCaseRef"));
        put(properties, "verification_plan",
            string(request, "verificationPlanRef"));
        put(properties, "verification_evidence",
            string(request, "verificationEvidenceRef"));
        put(properties, "validation_scenario",
            string(request, "validationScenarioRef"));
        put(properties, "allocation", string(request, "allocationRef"));
        put(properties, "deployment", string(request, "deploymentRef"));
        put(properties, "baseline", string(request, "baselineRef"));
        put(properties, "release", string(request, "releaseRef"));
        put(properties, "change_request",
            string(request, "changeRequestRef"));
        put(properties, "statement", string(request, "statement"));
        put(properties, "constraint",
            string(request, "constraintExpression"));
        put(properties, "constraint_variables",
            string(request, "constraintVariables"));
        put(properties, "signature", string(request, "signature"));
        put(properties, "language", string(request, "language"));
        put(properties, "functionName", string(request, "functionName"));
        put(properties, "outputType", string(request, "outputType"));
        put(properties, "initialState", string(request, "initialState"));
        put(properties, "fallbackState", string(request, "fallbackState"));
        put(properties, "expected", string(request, "expected"));
        put(properties, "result", string(request, "result"));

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
            putIfAbsent(properties, "initialState",
                string(entity, "initialState"));
            putIfAbsent(properties, "language", string(entity, "language"));
            if ("StateMachine".equals(entity.eClass().getName())) {
                properties.put("inputParameters",
                    String.join("\n", list(entity, "inputs").stream()
                        .map(input -> string(input, "name") + ":"
                            + string(input, "type"))
                        .toList()));
                properties.put("outputStates",
                    String.join("\n", list(entity, "states").stream()
                        .map(state -> string(state, "name"))
                        .toList()));
                properties.put("transitionRules",
                    String.join("\n",
                        list(entity, "transitions").stream()
                            .map(transition ->
                                string(transition, "sourceState")
                                    + " -> "
                                    + string(transition, "targetState")
                                    + " when "
                                    + string(transition, "guard"))
                            .toList()));
            }
        }

        return new LifecycleOperation(
            string(request, "operator"),
            string(request, "kind"),
            string(request, "id"),
            string(request, "parentId"),
            string(request, "name"),
            properties,
            integer(request, "line")
        );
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

    @SuppressWarnings("unchecked")
    private static List<String> strings(EObject object, String featureName) {
        return List.copyOf((List<String>) object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        ));
    }
}
