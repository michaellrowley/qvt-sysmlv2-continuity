package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.m2m.qvt.oml.BasicModelExtent;
import org.eclipse.m2m.qvt.oml.ExecutionContextImpl;
import org.eclipse.m2m.qvt.oml.ExecutionDiagnostic;
import org.eclipse.m2m.qvt.oml.ModelExtent;
import org.eclipse.m2m.qvt.oml.TransformationExecutor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class LifecycleQvtEngine {
    public record Result(
        boolean successful,
        String diagnostic,
        List<String> resultEntityRefs,
        List<String> outputPaths
    ) {
    }

    public Result execute(
        LifecycleStore store,
        List<LifecycleOperation> operations
    ) {
        return execute(store, operations, false);
    }

    public Result execute(
        LifecycleStore store,
        List<LifecycleOperation> operations,
        boolean dryRun
    ) {
        if (operations.size() > 1) {
            List<String> refs = new ArrayList<>();
            for (LifecycleOperation operation : operations) {
                Result one =
                    execute(
                        store,
                        List.of(operation),
                        dryRun
                    );
                if (!one.successful()) {
                    return one;
                }
                refs.addAll(one.resultEntityRefs());
            }
            return new Result(
                true,
                "",
                List.copyOf(refs),
                List.of()
            );
        }

        if (operations.isEmpty()) {
            return new Result(
                true,
                "",
                List.of(),
                List.of()
            );
        }

        LifecycleOperation operation =
            operations.get(0);
        if ("IMPLEMENT_STATE_MACHINE".equals(operation.operator())) {
            try {
                new CppStateMachineEmitter().generate(
                    operation.property("language"),
                    "Generated.hpp",
                    operation.property("outputType"),
                    operation.property("initialState"),
                    operation.property("functionName"),
                    lines(operation.property("inputParameters")),
                    lines(operation.property("outputStates")),
                    lines(operation.property("transitionRules"))
                );
            } catch (IllegalArgumentException exception) {
                return new Result(
                    false,
                    "Invalid state machine: " + exception.getMessage(),
                    List.of(),
                    List.of()
                );
            }
        }
        Path transformation;
        try {
            transformation =
                resolveTransformation(operation);
        } catch (IOException exception) {
            return new Result(
                false,
                "Unable to route QVT-O operation: " +
                    exception.getMessage(),
                List.of(),
                List.of()
            );
        }

        EObject workspace = store.workspace();
        clear(workspace, "operations");
        list(workspace, "operations").add(
            createOperationRequest(workspace, operation)
        );

        EObject result = only(workspace, "result");
        set(result, "success", false);
        set(result, "diagnostic", "");
        setStringList(
            result,
            "resultEntityRefs",
            List.of()
        );
        setStringList(
            result,
            "outputPaths",
            List.of()
        );

        try {
            URI uri =
                URI.createFileURI(
                    transformation.toAbsolutePath().toString()
                );
            TransformationExecutor executor =
                new TransformationExecutor(
                    uri,
                    store.resourceSet().getPackageRegistry()
                );
            Diagnostic load =
                executor.loadTransformation();
            if (load.getSeverity() >= Diagnostic.ERROR) {
                StringBuilder diagnostic =
                    new StringBuilder(load.getMessage());
                for (Object child : load.getChildren()) {
                    try {
                        Object message =
                            child.getClass()
                                .getMethod("getMessage")
                                .invoke(child);
                        if (message != null) {
                            diagnostic.append("\n")
                                .append(message);
                        }
                    } catch (ReflectiveOperationException ignored) {
                    }
                }
                executor.cleanup();
                return new Result(
                    false,
                    "QVT-O load failed: " +
                        diagnostic,
                    List.of(),
                    List.of()
                );
            }

            ModelExtent extent =
                new BasicModelExtent(
                    new ArrayList<EObject>(
                        List.of(workspace)
                    )
                );
            ExecutionContextImpl context =
                new ExecutionContextImpl();
            context.setConfigProperty(
                "keepModeling",
                true
            );
            ExecutionDiagnostic execution =
                executor.execute(
                    context,
                    new ModelExtent[]{extent}
                );
            executor.cleanup();

            if (execution.getSeverity() != Diagnostic.OK) {
                return new Result(
                    false,
                    "QVT-O execution failed: " +
                        execution.getMessage(),
                    List.of(),
                    List.of()
                );
            }

            boolean successful =
                Boolean.TRUE.equals(
                    result.eGet(
                        result.eClass()
                            .getEStructuralFeature("success")
                    )
                );
            String diagnostic =
                string(result, "diagnostic");
            List<String> refs =
                stringList(
                    result,
                    "resultEntityRefs"
                );
            if (successful
                && (refs == null || refs.isEmpty())
                && !"REQUEST".equals(operation.operator())
                && operation.id() != null
                && !operation.id().isBlank()) {
                refs = List.of(operation.id());
            }

            if (!dryRun) {
                store.save();
                store.writeDerivedFiles(refs);
            }
            return new Result(
                successful,
                diagnostic,
                refs,
                List.of()
            );
        } catch (RuntimeException | LinkageError exception) {
            return new Result(
                false,
                "QVT-O execution failed: " +
                    exception.getMessage(),
                List.of(),
                List.of()
            );
        }
    }

    private static EObject createOperationRequest(
        EObject workspace,
        LifecycleOperation operation
    ) {
        EPackage pkg =
            LifecycleEcoreMetamodel.packageModel();
        EObject request =
            pkg.getEFactoryInstance()
                .create(
                    LifecycleEcoreMetamodel.classFor(
                        pkg,
                        "LifecycleOperation"
                    )
                );
        set(request, "operator", operation.operator());
        set(request, "kind", operation.kind());
        set(request, "id", operation.id());
        set(request, "parentId", operation.parentId());
        set(request, "name", operation.name());
        set(request, "concernRef",
            ref(operation.property("concern")));
        set(request, "conopsRef",
            ref(operation.property("conops")));
        setStringList(
            request,
            "stakeholderNeedRefs",
            refs(operation.property("stakeholder_needs"))
        );
        set(request, "domainRef",
            ref(operation.property("domain")));
        set(request, "subsystemRef",
            ref(operation.property("subsystem")));
        set(request, "requirementRef",
            ref(operation.property("requirement")));
        set(request, "behaviorRef",
            ref(operation.property("behavior")));
        set(request, "entrypointRef",
            ref(operation.property("entrypoint")));
        set(request, "cppImplementationRef",
            ref(operation.property("cpp_implementation")));
        set(request, "buildTargetRef",
            ref(operation.property("build_target")));
        set(request, "testSuiteRef",
            ref(operation.property("test_suite")));
        set(request, "testCaseRef",
            ref(operation.property("test_case")));
        set(request, "verificationPlanRef",
            ref(operation.property("verification_plan")));
        set(request, "verificationEvidenceRef",
            ref(operation.property("verification_evidence")));
        set(request, "validationScenarioRef",
            ref(operation.property("validation_scenario")));
        set(request, "allocationRef",
            ref(operation.property("allocation")));
        set(request, "deploymentRef",
            ref(operation.property("deployment")));
        set(request, "baselineRef",
            ref(operation.property("baseline")));
        set(request, "releaseRef",
            ref(operation.property("release")));
        set(request, "changeRequestRef",
            ref(operation.property("change_request")));
        set(request, "statement",
            operation.property("statement"));
        set(request, "constraintExpression",
            operation.property("constraint"));
        set(request, "constraintVariables",
            operation.property("constraint_variables"));
        set(request, "signature",
            operation.property("signature"));
        set(request, "language",
            operation.property("language"));
        set(request, "functionName",
            operation.property("functionName"));
        set(request, "outputType",
            operation.property("outputType"));
        set(request, "initialState",
            operation.property("initialState"));
        set(request, "fallbackState",
            operation.property("fallbackState"));
        setStringList(
            request,
            "inputParameters",
            lines(operation.property("inputParameters"))
        );
        setStringList(
            request,
            "outputStates",
            lines(operation.property("outputStates"))
        );
        setStringList(
            request,
            "transitionRules",
            lines(operation.property("transitionRules"))
        );
        set(request, "expected",
            operation.property("expected"));
        set(request, "result",
            operation.property("result"));
        set(request, "line", operation.line());
        if ("IMPLEMENT_STATE_MACHINE".equals(operation.operator())) {
            set(request, "entity",
                createStateMachinePayload(pkg, operation));
        }
        return request;
    }

    private static EObject createStateMachinePayload(
        EPackage pkg,
        LifecycleOperation operation
    ) {
        EObject machine = pkg.getEFactoryInstance().create(
            LifecycleEcoreMetamodel.classFor(pkg, "StateMachine")
        );
        set(machine, "id", operation.id());
        set(machine, "kind", "CPP_IMPLEMENTATION");
        set(machine, "activityId", "software-implementation");
        set(machine, "entrypointRef",
            ref(operation.property("entrypoint")));
        set(machine, "language", operation.property("language"));
        set(machine, "functionName",
            operation.property("functionName"));
        set(machine, "outputType", operation.property("outputType"));
        set(machine, "initialState",
            operation.property("initialState"));

        for (String declaration :
            lines(operation.property("inputParameters"))) {
            String[] parts = declaration.split(":", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException(
                    "Invalid state machine input: " + declaration
                );
            }
            EObject input = pkg.getEFactoryInstance().create(
                LifecycleEcoreMetamodel.classFor(
                    pkg,
                    "StateMachineInput"
                )
            );
            set(input, "name", parts[0]);
            set(input, "type", parts[1]);
            list(machine, "inputs").add(input);
        }
        for (String name : lines(operation.property("outputStates"))) {
            EObject state = pkg.getEFactoryInstance().create(
                LifecycleEcoreMetamodel.classFor(
                    pkg,
                    "StateMachineState"
                )
            );
            set(state, "name", name);
            list(machine, "states").add(state);
        }
        java.util.regex.Pattern transitionPattern =
            java.util.regex.Pattern.compile(
                "([A-Za-z_][A-Za-z_0-9]*)\\s*->\\s*"
                    + "([A-Za-z_][A-Za-z_0-9]*)\\s+when\\s+(.+)"
            );
        for (String rule : lines(operation.property("transitionRules"))) {
            java.util.regex.Matcher matcher =
                transitionPattern.matcher(rule);
            if (!matcher.matches()) {
                throw new IllegalArgumentException(
                    "Invalid transition rule: " + rule
                );
            }
            EObject transition = pkg.getEFactoryInstance().create(
                LifecycleEcoreMetamodel.classFor(
                    pkg,
                    "StateMachineTransition"
                )
            );
            set(transition, "sourceState", matcher.group(1));
            set(transition, "targetState", matcher.group(2));
            set(transition, "guard", matcher.group(3));
            list(machine, "transitions").add(transition);
        }
        return machine;
    }

    @SuppressWarnings("unchecked")
    private static org.eclipse.emf.common.util.EList<EObject> list(
        EObject owner,
        String featureName
    ) {
        return (org.eclipse.emf.common.util.EList<EObject>)
            owner.eGet(
                owner.eClass()
                    .getEStructuralFeature(featureName)
            );
    }

    private static void clear(
        EObject owner,
        String featureName
    ) {
        list(owner, featureName).clear();
    }

    private static EObject only(
        EObject owner,
        String featureName
    ) {
        return (EObject) owner.eGet(
            owner.eClass()
                .getEStructuralFeature(featureName)
        );
    }

    private static void set(
        EObject object,
        String featureName,
        Object value
    ) {
        if (value == null) {
            return;
        }
        object.eSet(
            object.eClass()
                .getEStructuralFeature(featureName),
            value
        );
    }

    private static void setStringList(
        EObject object,
        String featureName,
        List<String> values
    ) {
        @SuppressWarnings("unchecked")
        org.eclipse.emf.common.util.EList<String> target =
            (org.eclipse.emf.common.util.EList<String>)
                object.eGet(
                    object.eClass()
                        .getEStructuralFeature(featureName)
                );
        target.clear();
        target.addAll(values);
    }

    private static List<String> stringList(
        EObject object,
        String featureName
    ) {
        @SuppressWarnings("unchecked")
        org.eclipse.emf.common.util.EList<String> values =
            (org.eclipse.emf.common.util.EList<String>)
                object.eGet(
                    object.eClass()
                        .getEStructuralFeature(featureName)
                );
        return List.copyOf(values);
    }

    private static String string(
        EObject object,
        String featureName
    ) {
        Object value =
            object.eGet(
                object.eClass()
                    .getEStructuralFeature(featureName)
            );
        return value == null
            ? null
            : String.valueOf(value);
    }

    private static String ref(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("$")
            || trimmed.startsWith("@")) {
            return trimmed.substring(1);
        }
        return trimmed;
    }

    private static List<String> refs(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String inside = value.trim();
        if (inside.startsWith("[")
            && inside.endsWith("]")) {
            inside =
                inside.substring(1, inside.length() - 1);
        }
        List<String> result = new ArrayList<>();
        for (String item : inside.split(",")) {
            String ref = ref(item.trim());
            if (!ref.isBlank()) {
                result.add(ref);
            }
        }
        return result;
    }

    private static List<String> lines(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return value.lines()
            .map(String::trim)
            .filter(line -> !line.isEmpty())
            .toList();
    }

    private static Path resolveTransformation(
        LifecycleOperation operation
    )
        throws IOException {
        String stageName =
            stageTransformationName(operation);
            if (stageName == null) {
                throw new IOException(
                    "No stage QVT-O transformation for kind: " +
                        operation.kind()
                );
            }
        Path local =
            Path.of("qvt/operations")
                .resolve(stageName);
        if (Files.isRegularFile(local)) {
            return local.toAbsolutePath();
        }
        try (InputStream input =
                 LifecycleQvtEngine.class
                     .getResourceAsStream(
                         "/qvt/operations/" +
                             stageName
                     )) {
            if (input == null) {
                throw new IOException(
                    stageName + " not found"
                );
            }
            Path directory =
                Files.createTempDirectory(
                    "lifecycle-qvto-"
                );
            Path output =
                directory.resolve(stageName);
            Files.copy(
                input,
                output,
                StandardCopyOption.REPLACE_EXISTING
            );
            return output;
        }
    }

    private static String stageTransformationName(
        LifecycleOperation operation
    ) {
        if ("VALIDATE".equals(operation.operator())) {
            return "ReleaseValidationCrud.qvto";
        }
        String kind =
            operation.kind() == null
                ? ""
                : operation.kind();
        if (List.of(
            "STAKEHOLDER_NEED",
            "CONCERN",
            "CHANGE_REQUEST"
        ).contains(kind)) {
            return "StakeholderNeedsCrud.qvto";
        }
        if (List.of(
            "CONOPS",
            "VALIDATION_SCENARIO"
        ).contains(kind)) {
            return "ConopsValidationCrud.qvto";
        }
        if (List.of(
            "DOMAIN",
            "SUBSYSTEM",
            "COMPONENT",
            "MODULE",
            "INTERFACE",
            "PORT",
            "ALLOCATION"
        ).contains(kind)) {
            return "SystemArchitectureCrud.qvto";
        }
        if (List.of(
            "REQUIREMENT",
            "CONSTRAINT"
        ).contains(kind)) {
            return "RequirementsCrud.qvto";
        }
        if (List.of(
            "BEHAVIOR",
            "ENTRYPOINT",
            "DATA_TYPE"
        ).contains(kind)) {
            return "DetailedDesignCrud.qvto";
        }
        if (List.of(
            "CPP_IMPLEMENTATION",
            "BUILD_TARGET"
        ).contains(kind)) {
            return "SoftwareImplementationCrud.qvto";
        }
        if (List.of(
            "TEST_SUITE",
            "TEST_CASE",
            "VERIFICATION_PLAN",
            "VERIFICATION_EVIDENCE"
        ).contains(kind)) {
            return "VerificationCrud.qvto";
        }
        if (List.of(
            "DEPLOYMENT",
            "RELEASE",
            "BASELINE"
        ).contains(kind)) {
            return "ReleaseValidationCrud.qvto";
        }
        return null;
    }
}
