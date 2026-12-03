package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
                validateStateMachine(operation);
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
        try {
            clear(workspace, "operations");
            list(workspace, "operations").add(
                createOperationRequest(workspace, operation)
            );
        } catch (IllegalArgumentException exception) {
            return new Result(
                false,
                "Invalid lifecycle reference: " + exception.getMessage(),
                List.of(),
                List.of()
            );
        }

        EObject result = only(workspace, "result");
        set(result, "success", false);
        set(result, "diagnostic", "");
        setReferenceList(result, "resultEntityRefs", List.of());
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
            List<String> refs = referenceIds(result, "resultEntityRefs");
            if (successful
                && (refs == null || refs.isEmpty())
                && !"REQUEST".equals(operation.operator())
                && operation.id() != null
                && !operation.id().isBlank()) {
                refs = List.of(operation.id());
            }

            rebindRevisionReferences(workspace);
            validateActiveReferences(workspace);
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
                        "LifecycleRequest"
                    )
                );
        set(request, "operator", operation.operator());
        set(request, "kind", operation.kind());
        set(request, "id", operation.id());
        set(request, "parentRef",
            resolveEntityRef(workspace, operation.parentId()));
        set(request, "name", operation.name());
        set(request, "concernRef",
            resolveEntityRef(workspace, operation.property("concern")));
        set(request, "conopsRef",
            resolveEntityRef(workspace, operation.property("conops")));
        setReferenceList(
            request,
            "stakeholderNeedRefs",
            resolveEntityRefs(
                workspace,
                operation.property("stakeholder_needs")
            )
        );
        set(request, "domainRef",
            resolveEntityRef(workspace, operation.property("domain")));
        set(request, "subsystemRef",
            resolveEntityRef(workspace, operation.property("subsystem")));
        set(request, "requirementRef",
            resolveEntityRef(workspace, operation.property("requirement")));
        set(request, "behaviorRef",
            resolveEntityRef(workspace, operation.property("behavior")));
        set(request, "entrypointRef",
            resolveEntityRef(workspace, operation.property("entrypoint")));
        set(request, "cppImplementationRef",
            resolveEntityRef(
                workspace,
                operation.property("cpp_implementation")
            ));
        set(request, "buildTargetRef",
            resolveEntityRef(workspace, operation.property("build_target")));
        set(request, "testSuiteRef",
            resolveEntityRef(workspace, operation.property("test_suite")));
        set(request, "testCaseRef",
            resolveEntityRef(workspace, operation.property("test_case")));
        set(request, "verificationPlanRef",
            resolveEntityRef(
                workspace,
                operation.property("verification_plan")
            ));
        set(request, "verificationEvidenceRef",
            resolveEntityRef(
                workspace,
                operation.property("verification_evidence")
            ));
        set(request, "validationScenarioRef",
            resolveEntityRef(
                workspace,
                operation.property("validation_scenario")
            ));
        set(request, "allocationRef",
            resolveEntityRef(workspace, operation.property("allocation")));
        set(request, "deploymentRef",
            resolveEntityRef(workspace, operation.property("deployment")));
        set(request, "baselineRef",
            resolveEntityRef(workspace, operation.property("baseline")));
        set(request, "releaseRef",
            resolveEntityRef(workspace, operation.property("release")));
        set(request, "changeRequestRef",
            resolveEntityRef(
                workspace,
                operation.property("change_request")
            ));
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
        set(request, "expected",
            operation.property("expected"));
        set(request, "result",
            operation.property("result"));
        set(request, "line", operation.line());
        EObject entity = operation.entity();
        if (entity == null
            && ("IMPLEMENT_STATE_MACHINE".equals(operation.operator())
                || ("UPDATE".equals(operation.operator())
                    && "CPP_IMPLEMENTATION".equals(operation.kind())))) {
            entity = createStateMachinePayload(pkg, operation);
        }
        if (entity != null) {
            set(request, "entity", entity);
        }
        return request;
    }

    private static void validateStateMachine(LifecycleOperation operation) {
        EObject machine = operation.entity();
        if (machine == null) {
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
            return;
        }
        if (!"StateMachine".equals(machine.eClass().getName())) {
            throw new IllegalArgumentException(
                "Expected a StateMachine payload"
            );
        }

        List<String> inputs = list(machine, "inputs").stream()
            .map(input -> string(input, "name") + ":"
                + string(input, "type"))
            .toList();
        List<String> states = list(machine, "states").stream()
            .map(state -> string(state, "name"))
            .toList();
        List<String> transitions = list(machine, "transitions").stream()
            .map(transition -> stateName(reference(transition, "sourceState"))
                + " -> "
                + stateName(reference(transition, "targetState"))
                + " when " + string(transition, "guard"))
            .toList();
        new CppStateMachineEmitter().generate(
            operation.property("language", string(machine, "language")),
            "Generated.hpp",
            operation.property("outputType", string(machine, "outputType")),
            stateName(reference(machine, "initialState")),
            operation.property(
                "functionName",
                string(machine, "functionName")
            ),
            inputs,
            states,
            transitions
        );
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
        set(machine, "language", operation.property("language"));
        set(machine, "functionName",
            operation.property("functionName"));
        set(machine, "outputType", operation.property("outputType"));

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
            set(input, "name", parts[0].trim());
            set(input, "type", parts[1].trim());
            list(machine, "inputs").add(input);
        }
        Map<String, EObject> statesByName = new HashMap<>();
        for (String name : lines(operation.property("outputStates"))) {
            EObject state = pkg.getEFactoryInstance().create(
                LifecycleEcoreMetamodel.classFor(
                    pkg,
                    "StateMachineState"
                )
            );
            set(state, "name", name);
            if (statesByName.putIfAbsent(name, state) != null) {
                throw new IllegalArgumentException(
                    "Duplicate state: " + name
                );
            }
            list(machine, "states").add(state);
        }
        set(machine, "initialState",
            requiredState(statesByName, operation.property("initialState")));
        set(machine, "fallbackState",
            requiredState(statesByName, operation.property("fallbackState")));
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
            EObject sourceState =
                requiredState(statesByName, matcher.group(1));
            EObject targetState =
                requiredState(statesByName, matcher.group(2));
            EObject transition = pkg.getEFactoryInstance().create(
                LifecycleEcoreMetamodel.classFor(
                    pkg,
                    "StateMachineTransition"
                )
            );
            set(transition, "sourceState", sourceState);
            set(transition, "targetState", targetState);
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

    private static void setReferenceList(
        EObject object,
        String featureName,
        List<EObject> values
    ) {
        list(object, featureName).clear();
        list(object, featureName).addAll(values);
    }

    private static List<String> referenceIds(
        EObject object,
        String featureName
    ) {
        return list(object, featureName).stream()
            .map(entity -> string(entity, "id"))
            .filter(id -> id != null && !id.isBlank())
            .toList();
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

    private static EObject reference(
        EObject object,
        String featureName
    ) {
        Object value =
            object.eGet(
                object.eClass()
                    .getEStructuralFeature(featureName)
            );
        return value instanceof EObject target ? target : null;
    }

    private static String stateName(EObject state) {
        return state == null ? "" : string(state, "name");
    }

    private static EObject requiredState(
        Map<String, EObject> statesByName,
        String stateName
    ) {
        String name = ref(stateName);
        if (name == null || name.isBlank()) {
            return null;
        }
        EObject state = statesByName.get(name);
        if (state == null) {
            throw new IllegalArgumentException(
                "Unknown state: " + name
            );
        }
        return state;
    }

    private static EObject resolveEntityRef(
        EObject workspace,
        String reference
    ) {
        String id = ref(reference);
        if (id == null || id.isBlank()) {
            return null;
        }
        EObject match = null;
        for (EObject entity : list(workspace, "entities")) {
            if (!id.equals(string(entity, "id"))
                || !isCurrentEntity(entity)) {
                continue;
            }
            if (match != null) {
                throw new IllegalArgumentException(
                    "Multiple active lifecycle elements have ID " + id
                );
            }
            match = entity;
        }
        if (match == null) {
            throw new IllegalArgumentException(
                "Unknown or inactive lifecycle element ID " + id
            );
        }
        return match;
    }

    private static List<EObject> resolveEntityRefs(
        EObject workspace,
        String references
    ) {
        return refs(references).stream()
            .map(id -> resolveEntityRef(workspace, id))
            .toList();
    }

    private static boolean isCurrentEntity(EObject entity) {
        String status = string(entity, "status");
        return !"deleted".equalsIgnoreCase(status)
            && !"superseded".equalsIgnoreCase(status);
    }

    private static void rebindRevisionReferences(EObject workspace) {
        Map<String, EObject> currentEntities = new HashMap<>();
        Map<EObject, EObject> replacements = new IdentityHashMap<>();
        List<EObject> entities = list(workspace, "entities");
        for (EObject entity : entities) {
            if (isCurrentEntity(entity)) {
                String id = string(entity, "id");
                if (id != null && !id.isBlank()) {
                    EObject previous = currentEntities.putIfAbsent(id, entity);
                    if (previous != null) {
                        throw new IllegalStateException(
                            "Multiple current lifecycle elements share ID "
                                + id
                        );
                    }
                }
            }
        }
        for (EObject entity : entities) {
            if (!"superseded".equalsIgnoreCase(string(entity, "status"))) {
                continue;
            }
            EObject replacement = currentEntities.get(string(entity, "id"));
            if (replacement != null) {
                replacements.put(entity, replacement);
            }
        }

        for (EObject entity : entities) {
            if (isCurrentEntity(entity)) {
                rebindReferences(entity, replacements);
            }
        }
        for (EObject trace : list(workspace, "traces")) {
            if (isCurrentEntity(trace)) {
                rebindReferences(trace, replacements);
            }
        }
        for (EObject artifact : list(workspace, "cppArtifacts")) {
            rebindReferences(artifact, replacements);
        }
        for (EObject request : list(workspace, "operations")) {
            rebindReferences(request, replacements);
        }
    }

    private static void rebindReferences(
        EObject owner,
        Map<EObject, EObject> replacements
    ) {
        for (EReference reference : owner.eClass().getEAllReferences()) {
            if (reference.isContainment()) {
                continue;
            }
            if (reference.isMany()) {
                @SuppressWarnings("unchecked")
                List<EObject> targets =
                    (List<EObject>) owner.eGet(reference);
                for (int index = 0; index < targets.size(); index++) {
                    EObject replacement =
                        replacements.get(targets.get(index));
                    if (replacement != null) {
                        targets.set(index, replacement);
                    }
                }
            } else {
                EObject target = (EObject) owner.eGet(reference);
                EObject replacement = replacements.get(target);
                if (replacement != null) {
                    owner.eSet(reference, replacement);
                }
            }
        }
    }

    private static void validateActiveReferences(EObject workspace) {
        var entityType = LifecycleEcoreMetamodel.classFor(
            LifecycleEcoreMetamodel.packageModel(),
            "LifecycleEntity"
        );
        for (EObject entity : list(workspace, "entities")) {
            if (isCurrentEntity(entity)) {
                validateReferences(entity, entityType);
            }
        }
        for (EObject trace : list(workspace, "traces")) {
            if (isCurrentEntity(trace)) {
                validateReferences(trace, entityType);
            }
        }
        for (EObject artifact : list(workspace, "cppArtifacts")) {
            validateReferences(artifact, entityType);
        }
        for (EObject request : list(workspace, "operations")) {
            validateReferences(request, entityType);
        }
    }

    private static void validateReferences(
        EObject owner,
        org.eclipse.emf.ecore.EClass entityType
    ) {
        for (EReference reference : owner.eClass().getEAllReferences()) {
            if (reference.isContainment()) {
                continue;
            }
            if (reference.isMany()) {
                for (Object value : (List<?>) owner.eGet(reference)) {
                    validateReference(owner, reference, value, entityType);
                }
            } else {
                validateReference(
                    owner,
                    reference,
                    owner.eGet(reference),
                    entityType
                );
            }
        }
    }

    private static void validateReference(
        EObject owner,
        EReference reference,
        Object value,
        org.eclipse.emf.ecore.EClass entityType
    ) {
        if (!(value instanceof EObject target)
            || !entityType.isSuperTypeOf(target.eClass())
            || (!target.eIsProxy() && isCurrentEntity(target))) {
            return;
        }
        throw new IllegalStateException(
            "Current lifecycle element "
                + string(owner, "id")
                + "." + reference.getName()
                + (target.eIsProxy()
                    ? " references an unresolved lifecycle element"
                    : " references inactive element " + string(target, "id"))
        );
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
