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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LifecycleQvtEngine {
    private static final Map<String, String> REQUEST_REFERENCE_PROPERTIES =
        Map.ofEntries(
            Map.entry("concernRef", "concern"),
            Map.entry("conopsRef", "conops"),
            Map.entry("sourcePortRef", "source_port"),
            Map.entry("targetPortRef", "target_port"),
            Map.entry("interfaceRef", "interface"),
            Map.entry("stakeholderNeedRefs", "stakeholder_needs"),
            Map.entry("domainRef", "domain"),
            Map.entry("subsystemRef", "subsystem"),
            Map.entry("requirementRef", "requirement"),
            Map.entry("subjectRef", "subject"),
            Map.entry("baseTypeRef", "base_type_ref"),
            Map.entry("outputTypeRef", "output_type_ref"),
            Map.entry("behaviorRef", "behavior"),
            Map.entry("cppImplementationRef", "cpp_implementation"),
            Map.entry("buildTargetRef", "build_target"),
            Map.entry("testSuiteRef", "test_suite"),
            Map.entry("testCaseRef", "test_case"),
            Map.entry("verificationPlanRef", "verification_plan"),
            Map.entry("verificationEvidenceRef", "verification_evidence"),
            Map.entry("validationScenarioRef", "validation_scenario"),
            Map.entry("allocationRef", "allocation"),
            Map.entry("deploymentRef", "deployment"),
            Map.entry("baselineRef", "baseline"),
            Map.entry("releaseRef", "release"),
            Map.entry("changeRequestRef", "change_request")
        );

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
        return execute(
            store,
            operations,
            dryRun,
            new IdentityHashMap<>()
        );
    }

    private Result execute(
        LifecycleStore store,
        List<LifecycleOperation> operations,
        boolean dryRun,
        Map<EObject, EObject> referenceAliases
    ) {
        if (operations.size() > 1) {
            List<String> refs = new ArrayList<>();
            for (LifecycleOperation operation : operations) {
                Result one =
                    execute(
                        store,
                        List.of(operation),
                        dryRun,
                        referenceAliases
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
                validateStateMachine(operation, store.workspace());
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
                createOperationRequest(
                    workspace,
                    operation,
                    referenceAliases
                )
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
            if (successful) {
                registerOperationEntityAlias(
                    workspace,
                    operation,
                    referenceAliases
                );
            }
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
        LifecycleOperation operation,
        Map<EObject, EObject> referenceAliases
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
        set(request, "name", operation.name());
        for (EReference feature : request.eClass().getEAllReferences()) {
            if (feature.isContainment()) {
                continue;
            }
            String featureName = feature.getName();
            String propertyName =
                REQUEST_REFERENCE_PROPERTIES.get(featureName);
            if (feature.isMany()) {
                setReferenceList(
                    request,
                    featureName,
                    resolveRequestReferences(
                        workspace,
                        operation,
                        featureName,
                        propertyName,
                        referenceAliases
                    )
                );
            } else {
                String fallbackId = "parentRef".equals(featureName)
                    ? operation.parentId()
                    : null;
                set(
                    request,
                    featureName,
                    resolveRequestReference(
                        workspace,
                        operation,
                        featureName,
                        propertyName,
                        fallbackId,
                        referenceAliases
                    )
                );
            }
        }
        set(request, "statement",
            operation.property("statement"));
        set(request, "constraintExpression",
            operation.property("constraint"));
        set(request, "constraintVariables",
            operation.property("constraint_variables"));
        set(request, "language",
            operation.property("language"));
        set(request, "baseType",
            operation.property("base_type"));
        set(request, "expected",
            operation.property("expected"));
        set(request, "result",
            operation.property("result"));
        set(request, "evidence",
            operation.property("evidence"));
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

    private static void validateStateMachine(
        LifecycleOperation operation,
        EObject workspace
    ) {
        EObject machine = operation.entity();
        if (machine == null) {
            new CppStateMachineEmitter().generate(
                operation.property("language"),
                "Generated.hpp",
                operation.id(),
                operation.property("entrypointState"),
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
        if (reference(machine, "outputTypeRef") != null) {
            throw new IllegalArgumentException(
                "State-machine output types are inferred from declared states"
            );
        }

        List<String> inputs = list(machine, "inputs").stream()
            .map(input -> string(input, "name") + ":"
                + string(input, "type"))
            .map(input -> resolveCppInputParameter(workspace, input))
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
            string(machine, "id"),
            stateName(reference(machine, "entrypointState")),
            inputs,
            states,
            transitions
        );
    }

    static String resolveCppInputParameter(
        EObject workspace,
        String declaration
    ) {
        String[] parts = declaration.split(":", -1);
        if (parts.length != 2) {
            return declaration;
        }
        String type = parts[1].trim();
        return parts[0].trim() + ":"
            + resolveCppInputType(workspace, type, new HashSet<>());
    }

    private static String resolveCppInputType(
        EObject workspace,
        String typeName,
        Set<String> visited
    ) {
        String type = typeName == null ? "" : typeName.trim();
        if ("Real".equals(type) || "Boolean".equals(type)) {
            return type;
        }
        if ("ScalarValues::Real".equals(type)) {
            return "Real";
        }
        if ("ScalarValues::Boolean".equals(type)) {
            return "Boolean";
        }
        if (!visited.add(type)) {
            throw new IllegalArgumentException(
                "Cyclic data type base chain: " + type
            );
        }
        EObject dataType = findDataType(workspace, type);
        if (dataType == null) {
            return type;
        }

        EObject baseTypeRef = reference(dataType, "baseTypeRef");
        if (baseTypeRef != null) {
            if (!"DATA_TYPE".equals(string(baseTypeRef, "kind"))) {
                throw new IllegalArgumentException(
                    "Data type " + string(dataType, "id")
                        + " references a non-data-type base"
                );
            }
            return resolveCppInputType(
                workspace,
                string(baseTypeRef, "name"),
                visited
            );
        }
        String baseType = string(dataType, "baseType");
        return baseType == null || baseType.isBlank()
            ? type
            : resolveCppInputType(workspace, baseType, visited);
    }

    private static EObject findDataType(
        EObject workspace,
        String typeName
    ) {
        EObject match = null;
        for (EObject entity : list(workspace, "entities")) {
            if (!"DATA_TYPE".equals(string(entity, "kind"))
                || !isCurrentEntity(entity)) {
                continue;
            }
            String name = string(entity, "name");
            String normalizedName = name == null
                ? ""
                : name.replaceAll("[^A-Za-z0-9_]", "_");
            if (!typeName.equals(name)
                && !typeName.equals(normalizedName)) {
                continue;
            }
            if (match != null) {
                throw new IllegalArgumentException(
                    "Ambiguous data type for state machine input: "
                        + typeName
                );
            }
            match = entity;
        }
        return match;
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
        set(machine, "entrypointState",
            requiredState(
                statesByName,
                operation.property("entrypointState")
            ));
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

    private static EObject resolveRequestReference(
        EObject workspace,
        LifecycleOperation operation,
        String featureName,
        String propertyName,
        String fallbackId,
        Map<EObject, EObject> referenceAliases
    ) {
        List<EObject> directReferences = operation.references(featureName);
        if (directReferences.size() > 1) {
            throw new IllegalArgumentException(
                "Expected one direct reference for " + featureName
            );
        }
        if (!directReferences.isEmpty()) {
            return resolveDirectReference(
                workspace,
                directReferences.get(0),
                referenceAliases
            );
        }
        String referenceId = propertyName == null
            ? fallbackId
            : operation.property(propertyName);
        return resolveEntityRef(workspace, referenceId);
    }

    private static List<EObject> resolveRequestReferences(
        EObject workspace,
        LifecycleOperation operation,
        String featureName,
        String propertyName,
        Map<EObject, EObject> referenceAliases
    ) {
        List<EObject> directReferences = operation.references(featureName);
        if (!directReferences.isEmpty()) {
            return directReferences.stream()
                .map(target -> resolveDirectReference(
                    workspace,
                    target,
                    referenceAliases
                ))
                .toList();
        }
        return resolveEntityRefs(
            workspace,
            propertyName == null
                ? null
                : operation.property(propertyName)
        );
    }

    private static EObject resolveDirectReference(
        EObject workspace,
        EObject target,
        Map<EObject, EObject> referenceAliases
    ) {
        EObject alias = referenceAliases.get(target);
        if (alias != null) {
            return alias;
        }
        for (EObject entity : list(workspace, "entities")) {
            if (entity == target) {
                if (isCurrentEntity(entity)) {
                    return entity;
                }
                return resolveEntityRef(workspace, string(entity, "id"));
            }
        }
        if (target.eIsProxy()) {
            throw new IllegalArgumentException(
                "Direct lifecycle reference is unresolved"
            );
        }
        String id = string(target, "id");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(
                "Direct lifecycle reference has no active target identity"
            );
        }
        return resolveEntityRef(workspace, id);
    }

    private static void registerOperationEntityAlias(
        EObject workspace,
        LifecycleOperation operation,
        Map<EObject, EObject> referenceAliases
    ) {
        if (!"CREATE".equals(operation.operator())
            && !"UPDATE".equals(operation.operator())
            && !"IMPLEMENT_STATE_MACHINE".equals(operation.operator())) {
            return;
        }
        EObject payload = operation.entity();
        if (payload == null) {
            return;
        }
        String id = string(payload, "id");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(
                "Lifecycle entity payload must have an ID"
            );
        }
        EObject activeEntity = resolveEntityRef(workspace, id);
        if (payload != activeEntity) {
            referenceAliases.put(payload, activeEntity);
        }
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
        rebindDetachedEntityReferences(workspace);
    }

    private static void rebindDetachedEntityReferences(EObject workspace) {
        Set<EObject> workspaceEntities =
            Collections.newSetFromMap(new IdentityHashMap<>());
        workspaceEntities.addAll(list(workspace, "entities"));
        var entityType = LifecycleEcoreMetamodel.classFor(
            LifecycleEcoreMetamodel.packageModel(),
            "LifecycleEntity"
        );
        rebindDetachedEntityReferences(
            workspace, workspace, workspaceEntities, entityType
        );
        var contents = workspace.eAllContents();
        while (contents.hasNext()) {
            EObject object = contents.next();
            rebindDetachedEntityReferences(
                workspace, object, workspaceEntities, entityType
            );
        }
    }

    private static void rebindDetachedEntityReferences(
        EObject workspace,
        EObject owner,
        Set<EObject> workspaceEntities,
        org.eclipse.emf.ecore.EClass entityType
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
                    EObject target = targets.get(index);
                    if (target != null
                        && entityType.isSuperTypeOf(target.eClass())
                        && !workspaceEntities.contains(target)) {
                        targets.set(
                            index,
                            resolveEntityRef(workspace, string(target, "id"))
                        );
                    }
                }
            } else {
                EObject target = (EObject) owner.eGet(reference);
                if (target != null
                    && entityType.isSuperTypeOf(target.eClass())
                    && !workspaceEntities.contains(target)) {
                    owner.eSet(
                        reference,
                        resolveEntityRef(workspace, string(target, "id"))
                    );
                }
            }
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
            "CONNECTION",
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
