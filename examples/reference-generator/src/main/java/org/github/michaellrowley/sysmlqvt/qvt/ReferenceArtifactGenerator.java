package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


public final class ReferenceArtifactGenerator implements LifecycleArtifactGenerator {
    @Override
    public void validate(
        Path workspaceRoot,
        EObject lifecycleWorkspace,
        LifecycleOperation operation
    ) {
        new Generation(workspaceRoot, lifecycleWorkspace)
            .validateStateMachine(operation);
    }

    @Override
    public void generate(
        Path workspaceRoot,
        EObject lifecycleWorkspace,
        List<String> resultEntityRefs
    ) {
        new Generation(workspaceRoot, lifecycleWorkspace)
            .writeDerivedFiles(resultEntityRefs);
    }

    private static final class Generation {
        private static final Pattern CONSTRAINT_VARIABLE =
            Pattern.compile(
                "([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*"
                    + "([A-Za-z_][A-Za-z0-9_]*"
                    + "(?:::[A-Za-z_][A-Za-z0-9_]*)*)"
            );
        private static final Pattern SYSML_TYPE_REFERENCE =
            Pattern.compile(
                "[A-Za-z_][A-Za-z0-9_]*"
                    + "(?:::[A-Za-z_][A-Za-z0-9_]*)*"
            );
        private static final Pattern ACTION_SIGNATURE =
            Pattern.compile(
                "[A-Za-z_][A-Za-z0-9_]*\\s*\\(([^()]*)\\)"
                    + "\\s*(?:(?::|->)\\s*"
                    + "([A-Za-z_][A-Za-z0-9_]*"
                    + "(?:::[A-Za-z_][A-Za-z0-9_]*)*|void))?"
            );
        private static final Pattern ACTION_PARAMETER =
            Pattern.compile(
                "(?:(in|out|inout)\\s+)?"
                    + "([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*"
                    + "([A-Za-z_][A-Za-z0-9_]*"
                    + "(?:::[A-Za-z_][A-Za-z0-9_]*)*)"
            );

        private final Path root;
        private final EObject workspace;

        private Generation(Path root, EObject workspace) {
            this.root = root;
            this.workspace = workspace;
        }

        private void validateStateMachine(LifecycleOperation operation) {
            if (!"IMPLEMENT_STATE_MACHINE".equals(operation.operator())
                && !("UPDATE".equals(operation.operator())
                    && "CPP_IMPLEMENTATION".equals(operation.kind()))) {
                return;
            }
            EObject machine = operation.entity();
            if (machine == null) {
                new CppStateMachineEmitter().generate(
                    operation.property("language"),
                    "Generated.hpp",
                    operation.id(),
                    operation.property("entrypointState"),
                    inputLines(operation.property("inputParameters")),
                    inputLines(operation.property("outputStates")),
                    inputLines(operation.property("transitionRules"))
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
            List<CppStateMachineEmitter.VariableDeclaration> variables =
                list(machine, "variables").stream()
                    .map(variable ->
                        new CppStateMachineEmitter.VariableDeclaration(
                            string(variable, "name"),
                            string(variable, "type"),
                            string(variable, "initialValue")
                        ))
                    .toList();
            List<CppStateMachineEmitter.Transition> transitions =
                list(machine, "transitions").stream()
                    .map(transition -> new CppStateMachineEmitter.Transition(
                        referenceName(transition, "sourceState"),
                        referenceName(transition, "targetState"),
                        string(transition, "guard"),
                        list(transition, "assignments").stream()
                            .map(assignment ->
                                new CppStateMachineEmitter.Assignment(
                                    referenceName(assignment, "variableRef"),
                                    string(assignment, "value")
                                ))
                            .toList()
                    ))
                    .toList();
            new CppStateMachineEmitter().generate(
                operation.property("language", string(machine, "language")),
                "Generated.hpp",
                string(machine, "id"),
                referenceName(machine, "entrypointState"),
                inputs,
                states,
                variables,
                transitions
            );
        }

        private static String resolveCppInputParameter(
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
                    || !isCurrentEntity(string(entity, "status"))) {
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

        private static List<String> inputLines(String value) {
            if (value == null || value.isBlank()) {
                return List.of();
            }
            return value.lines().map(String::trim)
                .filter(line -> !line.isEmpty()).toList();
        }

        private void writeDerivedFiles(List<String> resultEntityRefs) {
            try {
                var entities = list(workspace, "entities");
                Map<String, List<String>> declarationsByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> rootPartUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> rootImplementationUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> rootVerificationUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, Map<String, String>> outputTypesByActivity =
                    new LinkedHashMap<>();
                Map<String, Map<String, String>> roleNamesByActivity =
                    new LinkedHashMap<>();
                Map<String, Map<String, String>>
                    relationshipRoleNamesByActivity =
                        new LinkedHashMap<>();
                Map<String, List<String>> roleDefinitionsByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> roleAnnotationsByActivity =
                    new LinkedHashMap<>();
                Map<String, EObject> currentEntitiesById =
                    new LinkedHashMap<>();
                Map<String, String> declarationNamesById =
                    new LinkedHashMap<>();
                Map<String, String> partUsageNamesById =
                    new LinkedHashMap<>();
                Map<String, String> portUsageNamesById =
                    new LinkedHashMap<>();
                Map<String, String> verificationUsageNamesById =
                    new LinkedHashMap<>();
                // Cross-activity references use unqualified imported names.
                Set<String> usedDefinitionNames = new HashSet<>();
                List<EObject> currentEntities = new ArrayList<>();
                Set<Path> legacyDirectories = new HashSet<>();
                for (EObject entity : entities) {
                    String id = string(entity, "id");
                    if (id == null || id.isBlank()) {
                        continue;
                    }
                    String kind = string(entity, "kind");
                    String status = string(entity, "status");
                    String activityId = activityId(entity);
                    Path legacyDirectory =
                        root.resolve(activityId)
                            .resolve(kind == null
                                ? "entity"
                                : kind.toLowerCase());
                    legacyDirectories.add(legacyDirectory);
                    Files.deleteIfExists(legacyDirectory.resolve(
                        safeFileName(id) + ".sysml"
                    ));
                    declarationsByActivity.computeIfAbsent(
                        activityId,
                        ignored -> new ArrayList<>()
                    );
                    if (!isCurrentEntity(status)) {
                        continue;
                    }
                    EObject duplicate = currentEntitiesById.putIfAbsent(
                        id,
                        entity
                    );
                    if (duplicate != null) {
                        throw new IllegalStateException(
                            "Multiple current lifecycle elements share id " + id
                        );
                    }
                    String declarationName = uniqueDefinitionName(
                        string(entity, "name"),
                        id,
                        usedDefinitionNames
                    );
                    declarationNamesById.put(id, declarationName);
                    currentEntities.add(entity);
                    if (isPartDefinitionKind(kind)) {
                        String usageName = uniqueSysmlIdentifier(
                            declarationName + "_instance",
                            usedDefinitionNames
                        );
                        partUsageNamesById.put(id, usageName);
                        rootPartUsagesByActivity
                            .computeIfAbsent(
                                activityId,
                                ignored -> new ArrayList<>()
                            )
                            .add(
                                "part " + usageName + " : "
                                    + declarationName + ";"
                            );
                    }
                    if ("PORT".equals(kind)) {
                        portUsageNamesById.put(
                            id,
                            uniqueSysmlIdentifier(
                                declarationName + "_usage",
                                usedDefinitionNames
                            )
                        );
                    }
                    if (isVerificationDefinitionKind(kind)) {
                        verificationUsageNamesById.put(
                            id,
                            uniqueSysmlIdentifier(
                                declarationName + "_usage",
                                usedDefinitionNames
                            )
                        );
                    }
                    String lifecycleRole = lifecycleRole(kind);
                    if (lifecycleRole != null) {
                        Map<String, String> roleNames =
                            roleNamesByActivity.computeIfAbsent(
                                activityId,
                                ignored -> new LinkedHashMap<>()
                            );
                        String roleName = roleNames.computeIfAbsent(
                            lifecycleRole,
                            role -> uniqueSysmlIdentifier(
                                "Lifecycle" + role + "Role",
                                usedDefinitionNames
                            )
                        );
                        List<String> roleDefinitions =
                            roleDefinitionsByActivity.computeIfAbsent(
                                activityId,
                                ignored -> new ArrayList<>()
                            );
                        if (!roleDefinitions.contains(
                            "metadata def " + roleName + ";")) {
                            roleDefinitions.add(
                                "metadata def " + roleName + ";"
                            );
                        }
                        roleAnnotationsByActivity
                            .computeIfAbsent(
                                activityId,
                                ignored -> new ArrayList<>()
                            )
                            .add(
                                "metadata " + roleName + " about "
                                    + declarationName + ";"
                            );
                    }
                }

                Map<String, List<String>> nestedPartUsagesByParentId =
                    nestedPartUsagesByParentId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        partUsageNamesById
                    );
                Map<String, List<String>> nestedPortUsagesByParentId =
                    nestedPortUsagesByParentId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        portUsageNamesById
                    );
                Map<String, String> portUsagePathsById =
                    portUsagePathsById(
                        currentEntities,
                        currentEntitiesById,
                        partUsageNamesById,
                        portUsageNamesById
                    );
                Map<String, List<String>> nestedVerificationUsagesBySuiteId =
                    nestedVerificationUsagesBySuiteId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        usedDefinitionNames
                    );
                Map<String, List<String>> requiredConstraintsByRequirementId =
                    requiredConstraintsByRequirementId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        usedDefinitionNames
                    );
                PerformedActions performedActions =
                    performedActionsByOwnerId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        usedDefinitionNames
                    );
                Map<String, RequirementSubject> requirementSubjectsByRequirementId =
                    requirementSubjectsByRequirementId(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        usedDefinitionNames
                    );

                Map<String, EObject> dataTypesByName = new LinkedHashMap<>();
                for (EObject entity : currentEntities) {
                    if (!"DATA_TYPE".equals(string(entity, "kind"))) {
                        continue;
                    }
                    dataTypesByName.put(
                        declarationNamesById.get(string(entity, "id")),
                        entity
                    );
                }
                Map<String, String> outputTypeActivitiesByName =
                    new LinkedHashMap<>();
                for (EObject entity : currentEntities) {
                    if (!"StateMachine".equals(entity.eClass().getName())) {
                        continue;
                    }
                    String activityId = activityId(entity);
                    String outputType = stateMachineOutputTypeName(
                        entity,
                        declarationNamesById,
                        currentEntitiesById
                    );
                    String outputTypeDefinition =
                        stateMachineOutputTypeDefinition(
                            entity,
                            declarationNamesById,
                            currentEntitiesById
                        );
                    if (outputType != null && outputTypeDefinition != null) {
                        if (dataTypesByName.containsKey(outputType)) {
                            throw new IllegalStateException(
                                "State-machine output type conflicts with "
                                    + "lifecycle data type " + outputType
                            );
                        }
                        String previousActivityId =
                            outputTypeActivitiesByName.putIfAbsent(
                                outputType,
                                activityId
                            );
                        if (previousActivityId != null
                            && !previousActivityId.equals(activityId)) {
                            throw new IllegalStateException(
                                "State machines in multiple activities define "
                                    + "output type " + outputType
                            );
                        }
                        Map<String, String> outputTypes =
                            outputTypesByActivity.computeIfAbsent(
                                activityId,
                                ignored -> new LinkedHashMap<>()
                            );
                        String previous = outputTypes.putIfAbsent(
                            outputType,
                            outputTypeDefinition
                        );
                        if (previous != null
                            && !previous.equals(outputTypeDefinition)) {
                            throw new IllegalStateException(
                                "State machines in activity " + activityId
                                    + " define conflicting output type "
                                    + outputType
                            );
                        }
                    }
                }

                for (EObject entity : currentEntities) {
                    String id = string(entity, "id");
                    String kind = string(entity, "kind");
                    String subjectType = null;
                    String requirementType = null;
                    EObject subject = reference(entity, "subjectRef");
                    if (subject != null) {
                        String subjectId = string(subject, "id");
                        subjectType = declarationNamesById.get(subjectId);
                        if (!isVerificationDefinitionKind(kind)) {
                            throw new IllegalStateException(
                                "Cannot render SysML subject "
                                    + id + ".subjectRef -> " + subjectId
                                    + ": source is not a verification definition"
                            );
                        }
                        if (subjectType == null
                            || !isPartDefinitionKind(string(subject, "kind"))) {
                            throw new IllegalStateException(
                                "Cannot render SysML subject "
                                    + id + ".subjectRef -> " + subjectId
                                    + ": target must be an active part definition"
                            );
                        }
                    }
                    EObject requirement = reference(entity, "requirementRef");
                    if (requirement != null) {
                        VerificationObjective objective =
                            verificationObjective(
                                entity,
                                "requirementRef",
                                requirement
                            );
                        if (objective != null) {
                            String requirementId =
                                string(objective.requirement(), "id");
                            if (currentEntitiesById.get(requirementId)
                                    != objective.requirement()
                                || !isCurrentEntity(
                                    string(objective.requirement(), "status")
                                )) {
                                throw new IllegalStateException(
                                    "Cannot render SysML verification objective "
                                        + id + ".requirementRef -> "
                                        + requirementId
                                        + ": target is missing or inactive"
                                );
                            }
                            requirementType =
                                declarationNamesById.get(requirementId);
                            if (requirementType == null) {
                                throw new IllegalStateException(
                                    "Cannot render SysML verification objective "
                                        + id + ".requirementRef -> "
                                        + requirementId
                                        + ": target has no requirement definition"
                                );
                            }
                        }
                    }
                    declarationsByActivity
                        .computeIfAbsent(
                            activityId(entity),
                            ignored -> new ArrayList<>()
                        )
                        .add(
                            entitySysml(
                                entity,
                                kind,
                                string(entity, "status"),
                                declarationNamesById.get(id),
                                subjectType,
                                requirementType,
                                nestedPartUsagesByParentId.getOrDefault(
                                    id,
                                    List.of()
                                ),
                                nestedPortUsagesByParentId.getOrDefault(
                                    id,
                                    List.of()
                                ),
                                requiredConstraintsByRequirementId.getOrDefault(
                                    id,
                                    List.of()
                                ),
                                requirementSubjectsByRequirementId.get(id),
                                performedActions.usagesByOwnerId().getOrDefault(
                                    id,
                                    List.of()
                                ),
                                nestedVerificationUsagesBySuiteId.getOrDefault(
                                    id,
                                    List.of()
                                ),
                                declarationNamesById,
                                currentEntitiesById
                            )
                        );
                    if (isVerificationDefinitionKind(kind)) {
                        String usageName =
                            verificationUsageNamesById.get(id);
                        StringBuilder usage =
                            new StringBuilder("verification ")
                                .append(usageName)
                                .append(" : ")
                                .append(declarationNamesById.get(id));
                        if (subject != null) {
                            String subjectUsage =
                                partUsageNamesById.get(string(subject, "id"));
                            if (subjectUsage == null) {
                                throw new IllegalStateException(
                                    "Cannot bind SysML verification subject "
                                        + id + ".subjectRef -> "
                                        + string(subject, "id")
                                        + ": target has no part usage"
                                );
                            }
                            usage.append(" {\n")
                                .append("    subject underTest = ")
                                .append(subjectUsage)
                                .append(";\n}");
                        } else {
                            usage.append(';');
                        }
                        rootVerificationUsagesByActivity
                            .computeIfAbsent(
                                activityId(entity),
                                ignored -> new ArrayList<>()
                            )
                            .add(usage.toString());
                    }
                }

                for (Path legacyDirectory : legacyDirectories) {
                    if (!Files.isDirectory(legacyDirectory)) {
                        continue;
                    }
                    try (var contents = Files.list(legacyDirectory)) {
                        if (contents.findAny().isEmpty()) {
                            Files.delete(legacyDirectory);
                        }
                    }
                }

                Map<String, Set<String>> importsByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> derivationsByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> derivationUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, String> derivationUsageNamesById =
                    new LinkedHashMap<>();
                Map<String, List<String>> satisfactionUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> satisfactionsByActivity =
                    new LinkedHashMap<>();
                Map<String, String> satisfactionUsageNamesByActionId =
                    new LinkedHashMap<>();
                Map<String, List<String>> metadataUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> allocationUsagesByActivity =
                    new LinkedHashMap<>();
                Map<String, List<String>> evidenceUsagesByActivity =
                    new LinkedHashMap<>();
                Set<String> usedSysmlNames =
                    new HashSet<>(usedDefinitionNames);
                for (EObject entity : currentEntities) {
                    String sourceId = string(entity, "id");
                    String sourceActivityId = activityId(entity);
                    String sourceName = declarationNamesById.get(sourceId);
                    for (String typeName : sysmlTypeReferences(entity)) {
                        EObject target = dataTypesByName.get(typeName);
                        String targetActivityId = target == null
                            ? outputTypeActivitiesByName.get(typeName)
                            : activityId(target);
                        if (targetActivityId == null) {
                            continue;
                        }
                        String targetPackageName =
                            sysmlActivityName(targetActivityId);
                        if (!sysmlActivityName(sourceActivityId)
                            .equals(targetPackageName)) {
                            importsByActivity
                                .computeIfAbsent(
                                    sourceActivityId,
                                    ignored -> new LinkedHashSet<>()
                                )
                                .add(
                                    "private import '"
                                        + escapeSysmlString(targetPackageName)
                                        + "'::*;"
                                );
                        }
                    }
                    for (EReference reference
                        : entity.eClass().getEAllReferences()) {
                        if (!isLifecycleRelationshipReference(reference)) {
                            continue;
                        }
                        for (EObject target : referenceValues(entity, reference)) {
                            String targetId = string(target, "id");
                            if (targetId == null || targetId.isBlank()) {
                                continue;
                            }
                            EObject currentTarget =
                                currentEntitiesById.get(targetId);
                            String targetName =
                                declarationNamesById.get(targetId);
                            if (currentTarget != target
                                || targetName == null
                                || !isCurrentEntity(string(target, "status"))) {
                                throw new IllegalStateException(
                                    "Cannot render SysML dependency "
                                        + sourceId + "." + reference.getName()
                                        + " -> " + targetId
                                        + ": target is missing or inactive"
                                );
                            }

                            PartComposition composition =
                                partComposition(entity, reference, target);
                            PortOwnership portOwnership =
                                portOwnership(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean connectionReference =
                                validateConnectionRelationshipReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean allocationReference =
                                validateAllocationRelationshipReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean implementationReference =
                                validateImplementationRelationshipReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean lifecycleMetadataReference =
                                validateLifecycleMetadataReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            String typedLifecycleRelationshipRole =
                                typedLifecycleRelationshipRole(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            RequirementSubject requirementSubject =
                                requirementSubjectsByRequirementId.get(sourceId);
                            if (typedLifecycleRelationshipRole != null
                                && requirementSubject != null
                                && targetId.equals(
                                    requirementSubject.targetId()
                                )) {
                                typedLifecycleRelationshipRole = null;
                            }
                            boolean requirementSubjectReference =
                                validateRequirementSubjectReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            VerificationHierarchy verificationHierarchy =
                                verificationHierarchy(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            VerificationObjective objective =
                                verificationObjective(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean evidenceAssociation =
                                validateVerificationEvidenceAssociation(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            RequirementDerivation derivation =
                                requirementDerivation(entity, reference, target);
                            RequirementConstraint requirementConstraint =
                                requirementConstraint(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean performedActionReference =
                                validatePerformedActionReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean actionSubsystemReference =
                                validateActionSubsystemReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            boolean typeRelationship =
                                validateSysmlTypeRelationshipReference(
                                    entity,
                                    reference.getName(),
                                    target
                                );
                            RequirementSatisfaction satisfaction =
                                requirementSatisfaction(entity, reference, target);
                            String importActivityId = sourceActivityId;
                            String importedActivityId = activityId(target);
                            if (actionSubsystemReference) {
                                importActivityId = activityId(target);
                                importedActivityId = sourceActivityId;
                            } else if (composition != null) {
                                importActivityId =
                                    activityId(composition.parent());
                                importedActivityId =
                                    activityId(composition.child());
                            } else if (verificationHierarchy != null) {
                                importActivityId = activityId(
                                    verificationHierarchy.suite()
                                );
                                importedActivityId = activityId(
                                    verificationHierarchy.testCase()
                                );
                            } else if (portOwnership != null) {
                                importActivityId =
                                    activityId(portOwnership.owner());
                                importedActivityId =
                                    activityId(portOwnership.port());
                            } else if (requirementConstraint != null) {
                                importActivityId = activityId(
                                    requirementConstraint.requirement()
                                );
                                importedActivityId = activityId(
                                    requirementConstraint.constraint()
                                );
                            }
                            String importedPackageName =
                                sysmlActivityName(importedActivityId);
                            if (!sysmlActivityName(importActivityId)
                                .equals(importedPackageName)) {
                                importsByActivity
                                    .computeIfAbsent(
                                        importActivityId,
                                        ignored -> new LinkedHashSet<>()
                                    )
                                    .add(
                                        "private import '"
                                            + escapeSysmlString(
                                                importedPackageName
                                            )
                                            + "'::*;"
                                    );
                            }

                            if (satisfaction != null) {
                                String actionUsageName =
                                    addSatisfactionActionUsage(
                                        satisfaction.action(),
                                        declarationNamesById,
                                        satisfactionUsageNamesByActionId,
                                        satisfactionUsagesByActivity,
                                        usedSysmlNames
                                    );
                                String requirementId = string(
                                    satisfaction.requirement(),
                                    "id"
                                );
                                String requirementName =
                                    declarationNamesById.get(requirementId);
                                String satisfactionName =
                                    uniqueSysmlIdentifier(
                                        sourceId + "_satisfies_" + targetId,
                                        usedSysmlNames
                                    );
                                satisfactionsByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    )
                                    .add(
                                        "satisfy requirement "
                                            + satisfactionName + " : "
                                            + requirementName + " by "
                                            + actionUsageName + ";"
                                    );
                            } else if (derivation != null) {
                                String originalUsageName = addDerivationUsage(
                                    derivation.original(),
                                    declarationNamesById,
                                    derivationUsageNamesById,
                                    derivationUsagesByActivity,
                                    usedSysmlNames
                                );
                                String derivedUsageName = addDerivationUsage(
                                    derivation.derived(),
                                    declarationNamesById,
                                    derivationUsageNamesById,
                                    derivationUsagesByActivity,
                                    usedSysmlNames
                                );
                                importsByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new LinkedHashSet<>()
                                    )
                                    .add(
                                        "private import RequirementDerivation::*;"
                                    );
                                String relationshipName =
                                    uniqueSysmlIdentifier(
                                        sourceId + "_derivedFrom_" + targetId,
                                        usedSysmlNames
                                    );
                                derivationsByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    )
                                    .add(
                                        "#derivation connection "
                                            + sysmlIdentityTag(
                                                sourceId
                                                    + "_" + derivation.featureName()
                                                    + "_"
                                                    + targetId
                                            )
                                            + " " + relationshipName + " {\n"
                                            + "    end #original ::> "
                                            + originalUsageName + ";\n"
                                            + "    end #derive ::> "
                                            + derivedUsageName + ";\n}"
                                    );
                            } else if (evidenceAssociation) {
                                String verificationUsageName =
                                    verificationUsageNamesById.get(targetId);
                                if (verificationUsageName == null) {
                                    throw new IllegalStateException(
                                        "Cannot render SysML verification evidence "
                                            + sourceId + "."
                                            + reference.getName() + " -> "
                                            + targetId
                                            + ": target has no verification usage"
                                    );
                                }
                                String evidenceUsageName =
                                    uniqueSysmlIdentifier(
                                        sourceId + "_" + reference.getName()
                                            + "_" + targetId,
                                        usedSysmlNames
                                    );
                                evidenceUsagesByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    )
                                    .add(
                                        "metadata " + evidenceUsageName + " : "
                                            + sourceName + " about "
                                            + verificationUsageName + ";"
                                    );
                            } else if (lifecycleMetadataReference) {
                                String metadataTargetName;
                                if ("buildTargetRef".equals(
                                    reference.getName()
                                )) {
                                    metadataTargetName =
                                        partUsageNamesById.get(targetId);
                                    if (metadataTargetName == null) {
                                        throw new IllegalStateException(
                                            "Cannot render SysML release metadata "
                                                + sourceId + "."
                                                + reference.getName() + " -> "
                                                + targetId
                                                + ": target has no part usage"
                                        );
                                    }
                                } else {
                                    metadataTargetName = targetName;
                                }
                                String metadataUsageName =
                                    uniqueSysmlIdentifier(
                                        sourceId + "_" + reference.getName()
                                            + "_" + targetId,
                                        usedSysmlNames
                                    );
                                metadataUsagesByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    )
                                    .add(
                                        "metadata " + metadataUsageName + " : "
                                            + sourceName + " about "
                                            + metadataTargetName + ";"
                                    );
                            } else if (typedLifecycleRelationshipRole != null) {
                                Map<String, String> relationshipRoleNames =
                                    relationshipRoleNamesByActivity
                                        .computeIfAbsent(
                                            sourceActivityId,
                                            ignored -> new LinkedHashMap<>()
                                        );
                                String relationshipRoleName =
                                    relationshipRoleNames.computeIfAbsent(
                                        typedLifecycleRelationshipRole,
                                        role -> uniqueSysmlIdentifier(
                                            role,
                                            usedDefinitionNames
                                        )
                                    );
                                usedSysmlNames.add(relationshipRoleName);
                                String relationshipRoleDefinition =
                                    "metadata def " + relationshipRoleName + ";";
                                List<String> roleDefinitions =
                                    roleDefinitionsByActivity.computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    );
                                if (!roleDefinitions.contains(
                                    relationshipRoleDefinition
                                )) {
                                    roleDefinitions.add(
                                        relationshipRoleDefinition
                                    );
                                }
                                String relationshipId =
                                    sourceId + "_" + reference.getName()
                                        + "_" + targetId;
                                String relationshipUsageName =
                                    uniqueSysmlIdentifier(
                                        relationshipId,
                                        usedSysmlNames
                                    );
                                metadataUsagesByActivity
                                    .computeIfAbsent(
                                        sourceActivityId,
                                        ignored -> new ArrayList<>()
                                    )
                                    .add(
                                        "metadata "
                                            + sysmlIdentityTag(relationshipId)
                                            + " " + relationshipUsageName + " : "
                                            + relationshipRoleName + " about "
                                            + sourceName + ", " + targetName + ";"
                                    );
                            } else if (composition == null
                                && portOwnership == null
                                && !connectionReference
                                && !allocationReference
                                && !implementationReference
                                && !lifecycleMetadataReference
                                && verificationHierarchy == null
                                && derivation == null
                                && requirementConstraint == null
                                && !performedActionReference
                                && objective == null
                                && !evidenceAssociation
                                && !requirementSubjectReference
                                && !actionSubsystemReference
                                && !"subjectRef".equals(reference.getName())
                                && !typeRelationship) {
                                throw new IllegalStateException(
                                    "Cannot render SysML lifecycle relationship "
                                        + sourceId + "." + reference.getName()
                                        + " -> " + targetId + " ("
                                        + string(entity, "kind") + " to "
                                        + string(target, "kind")
                                        + "): no native mapping is defined"
                                );
                            }
                        }
                    }
                }

                appendLifecycleTraceUsages(
                    list(workspace, "traces"),
                    currentEntitiesById,
                    declarationNamesById,
                    relationshipRoleNamesByActivity,
                    roleDefinitionsByActivity,
                    metadataUsagesByActivity,
                    importsByActivity,
                    usedDefinitionNames,
                    usedSysmlNames
                );

                allocationUsagesByActivity(
                    currentEntities,
                    currentEntitiesById,
                    declarationNamesById,
                    partUsageNamesById,
                    performedActions.usageNamesByOwnerAndTargetId(),
                    rootImplementationUsagesByActivity,
                    allocationUsagesByActivity,
                    importsByActivity,
                    usedSysmlNames
                );

                Map<String, List<String>> connectionUsagesByActivity =
                    connectionUsagesByActivity(
                        currentEntities,
                        currentEntitiesById,
                        declarationNamesById,
                        portUsagePathsById,
                        usedSysmlNames
                    );

                for (Map.Entry<String, List<String>> activity
                    : declarationsByActivity.entrySet()) {
                    Path activityDirectory = root.resolve(activity.getKey());
                    Files.createDirectories(activityDirectory);
                    Path sysml =
                        activityDirectory.resolve("definitions.sysml");
                    List<String> packageDeclarations = new ArrayList<>();
                    Set<String> imports =
                        importsByActivity.get(activity.getKey());
                    if (imports != null) {
                        packageDeclarations.addAll(imports);
                    }
                    Map<String, String> outputTypes =
                        outputTypesByActivity.get(activity.getKey());
                    if (outputTypes != null) {
                        packageDeclarations.addAll(outputTypes.values());
                    }
                    List<String> roleDefinitions =
                        roleDefinitionsByActivity.get(activity.getKey());
                    if (roleDefinitions != null) {
                        packageDeclarations.addAll(roleDefinitions);
                    }
                    packageDeclarations.addAll(activity.getValue());
                    List<String> rootPartUsages =
                        rootPartUsagesByActivity.get(activity.getKey());
                    if (rootPartUsages != null) {
                        packageDeclarations.addAll(rootPartUsages);
                    }
                    List<String> rootImplementationUsages =
                        rootImplementationUsagesByActivity.get(activity.getKey());
                    if (rootImplementationUsages != null) {
                        packageDeclarations.addAll(rootImplementationUsages);
                    }
                    List<String> connectionUsages =
                        connectionUsagesByActivity.get(activity.getKey());
                    if (connectionUsages != null) {
                        packageDeclarations.addAll(connectionUsages);
                    }
                    List<String> rootVerificationUsages =
                        rootVerificationUsagesByActivity.get(activity.getKey());
                    if (rootVerificationUsages != null) {
                        packageDeclarations.addAll(rootVerificationUsages);
                    }
                    List<String> evidenceUsages =
                        evidenceUsagesByActivity.get(activity.getKey());
                    if (evidenceUsages != null) {
                        packageDeclarations.addAll(evidenceUsages);
                    }
                    List<String> metadataUsages =
                        metadataUsagesByActivity.get(activity.getKey());
                    if (metadataUsages != null) {
                        packageDeclarations.addAll(metadataUsages);
                    }
                    List<String> allocationUsages =
                        allocationUsagesByActivity.get(activity.getKey());
                    if (allocationUsages != null) {
                        packageDeclarations.addAll(allocationUsages);
                    }
                    List<String> derivationUsages =
                        derivationUsagesByActivity.get(activity.getKey());
                    if (derivationUsages != null) {
                        packageDeclarations.addAll(derivationUsages);
                    }
                    List<String> satisfactionUsages =
                        satisfactionUsagesByActivity.get(activity.getKey());
                    if (satisfactionUsages != null) {
                        packageDeclarations.addAll(satisfactionUsages);
                    }
                    List<String> roleAnnotations =
                        roleAnnotationsByActivity.get(activity.getKey());
                    if (roleAnnotations != null) {
                        packageDeclarations.addAll(roleAnnotations);
                    }
                    List<String> derivations =
                        derivationsByActivity.get(activity.getKey());
                    if (derivations != null) {
                        packageDeclarations.addAll(derivations);
                    }
                    List<String> satisfactions =
                        satisfactionsByActivity.get(activity.getKey());
                    if (satisfactions != null) {
                        packageDeclarations.addAll(satisfactions);
                    }
                    String packageText =
                        renderSysmlPackage(
                            sysmlActivityName(activity.getKey()),
                            String.join("\n\n", packageDeclarations)
                        );
                    Files.writeString(
                        sysml,
                        packageText,
                        StandardCharsets.UTF_8
                    );
                }

                Set<String> generatedMachines = new HashSet<>();
                for (EObject entity : entities) {
                    if (!"StateMachine".equals(entity.eClass().getName())) {
                        continue;
                    }
                    String id = string(entity, "id");
                    if (id == null || id.isBlank()
                        || !isCurrentEntity(string(entity, "status"))) {
                        continue;
                    }
                    writeStateMachineCpp(entity, id);
                    generatedMachines.add(id);
                }

                for (EObject artifact : list(workspace, "cppArtifacts")) {
                    String id = string(artifact, "id");
                    if (id == null || id.isBlank()) {
                        continue;
                    }
                    EObject stateMachine = reference(artifact, "stateMachine");
                    if (stateMachine == null) {
                        throw new IllegalStateException(
                            "C++ artifact has no state machine: " + id
                        );
                    }
                    if (generatedMachines.add(id)) {
                        writeStateMachineCpp(stateMachine, id);
                    }
                }
            } catch (IOException exception) {
                throw new IllegalStateException(
                    "Unable to write lifecycle derived files",
                    exception
                );
            }
        }

        private void writeStateMachineCpp(EObject machine, String id)
            throws IOException {
            List<String> inputs = list(machine, "inputs").stream()
                .map(input -> string(input, "name") + ":"
                    + string(input, "type"))
                .map(input -> resolveCppInputParameter(
                    workspace,
                    input
                ))
                .toList();
            List<String> states = list(machine, "states").stream()
                .map(state -> string(state, "name"))
                .toList();
            List<CppStateMachineEmitter.VariableDeclaration> variables =
                list(machine, "variables").stream()
                    .map(variable ->
                        new CppStateMachineEmitter.VariableDeclaration(
                            string(variable, "name"),
                            string(variable, "type"),
                            string(variable, "initialValue")
                        ))
                    .toList();
            List<CppStateMachineEmitter.Transition> transitions =
                list(machine, "transitions").stream()
                    .map(transition -> new CppStateMachineEmitter.Transition(
                        referenceName(transition, "sourceState"),
                        referenceName(transition, "targetState"),
                        string(transition, "guard"),
                        list(transition, "assignments").stream()
                            .map(assignment ->
                                new CppStateMachineEmitter.Assignment(
                                    referenceName(assignment, "variableRef"),
                                    string(assignment, "value")
                                ))
                            .toList()
                    ))
                    .toList();
            Path directory =
                root.resolve("software-implementation")
                    .resolve("cpp_implementation");
            Files.createDirectories(directory);
            CppStateMachineEmitter.GeneratedFiles generated =
                new CppStateMachineEmitter().generate(
                    string(machine, "language"),
                    safeFileName(id) + ".hpp",
                    id,
                    referenceName(machine, "entrypointState"),
                    inputs,
                    states,
                    variables,
                    transitions
                );
            Files.writeString(
                directory.resolve(safeFileName(id) + ".hpp"),
                generated.header(),
                StandardCharsets.UTF_8
            );
            Files.writeString(
                directory.resolve(safeFileName(id) + ".cpp"),
                generated.source(),
                StandardCharsets.UTF_8
            );
        }

        @SuppressWarnings("unchecked")
        private static org.eclipse.emf.common.util.EList<EObject> list(
            EObject owner,
            String featureName
        ) {
            return (org.eclipse.emf.common.util.EList<EObject>) owner.eGet(
                owner.eClass().getEStructuralFeature(featureName)
            );
        }

        private static String string(EObject object, String featureName) {
            var feature = object.eClass().getEStructuralFeature(featureName);
            if (feature == null) {
                return null;
            }
            Object value = object.eGet(feature);
            return value == null ? null : String.valueOf(value);
        }

        private static EObject reference(EObject object, String featureName) {
            var feature = object.eClass().getEStructuralFeature(featureName);
            if (feature == null) {
                return null;
            }
            Object value = object.eGet(feature);
            return value instanceof EObject target ? target : null;
        }

        private static String referenceName(
            EObject owner,
            String featureName
        ) {
            EObject target = reference(owner, featureName);
            return target == null ? null : string(target, "name");
        }

        private static void set(
            EObject object,
            String featureName,
            Object value
        ) {
            object.eSet(
                object.eClass().getEStructuralFeature(featureName),
                value
            );
        }

        private static Map<String, List<String>> nestedPartUsagesByParentId(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Map<String, String> partUsageNamesById
        ) {
            Map<String, LinkedHashSet<String>> childIdsByParentId =
                new LinkedHashMap<>();
            for (EObject source : entities) {
                for (EReference reference : source.eClass().getEAllReferences()) {
                    if (!isLifecycleRelationshipReference(reference)) {
                        continue;
                    }
                    for (EObject target : referenceValues(source, reference)) {
                        PartComposition composition =
                            partComposition(source, reference, target);
                        if (composition == null) {
                            continue;
                        }
                        String parentId =
                            string(composition.parent(), "id");
                        String childId = string(composition.child(), "id");
                        if (currentEntitiesById.get(parentId)
                                != composition.parent()
                            || currentEntitiesById.get(childId)
                                != composition.child()) {
                            continue;
                        }
                        if (parentId.equals(childId)) {
                            throw new IllegalStateException(
                                "Cannot render self-owned SysML part "
                                    + parentId
                            );
                        }
                        childIdsByParentId
                            .computeIfAbsent(
                                parentId,
                                ignored -> new LinkedHashSet<>()
                            )
                            .add(childId);
                    }
                }
            }

            Map<String, List<String>> usagesByParentId =
                new LinkedHashMap<>();
            for (Map.Entry<String, LinkedHashSet<String>> parent
                : childIdsByParentId.entrySet()) {
                List<String> usages = new ArrayList<>();
                for (String childId : parent.getValue()) {
                    String usageName = partUsageNamesById.get(childId);
                    String definitionName = declarationNamesById.get(childId);
                    if (usageName == null || definitionName == null) {
                        throw new IllegalStateException(
                            "Cannot render nested SysML part "
                                + parent.getKey() + " -> " + childId
                                + ": target has no part definition"
                        );
                    }
                    usages.add(
                        "part " + usageName + " : " + definitionName + ";"
                    );
                }
                usagesByParentId.put(parent.getKey(), List.copyOf(usages));
            }
            return usagesByParentId;
        }

        private static Map<String, List<String>> nestedPortUsagesByParentId(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Map<String, String> portUsageNamesById
        ) {
            Map<String, List<String>> usagesByParentId = new LinkedHashMap<>();
            for (EObject port : entities) {
                if (!"PORT".equals(string(port, "kind"))) {
                    continue;
                }
                EObject owner = reference(port, "parentRef");
                if (owner == null) {
                    continue;
                }
                PortOwnership ownership =
                    portOwnership(port, "parentRef", owner);
                String ownerId = string(ownership.owner(), "id");
                if (currentEntitiesById.get(ownerId) != ownership.owner()
                    || !isCurrentEntity(
                        string(ownership.owner(), "status")
                    )) {
                    throw new IllegalStateException(
                        "Cannot render SysML port ownership "
                            + string(port, "id") + ".parentRef -> " + ownerId
                            + ": target is missing or inactive"
                    );
                }
                String portId = string(port, "id");
                String usageName = portUsageNamesById.get(portId);
                String definitionName = declarationNamesById.get(portId);
                if (usageName == null || definitionName == null) {
                    throw new IllegalStateException(
                        "Cannot render nested SysML port "
                            + ownerId + " -> " + portId
                            + ": target has no port definition"
                    );
                }
                usagesByParentId
                    .computeIfAbsent(ownerId, ignored -> new ArrayList<>())
                    .add(
                        "port " + usageName + " : " + definitionName + ";"
                    );
            }
            Map<String, List<String>> result = new LinkedHashMap<>();
            usagesByParentId.forEach(
                (ownerId, usages) ->
                    result.put(ownerId, List.copyOf(usages))
            );
            return result;
        }

        private static Map<String, String> portUsagePathsById(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> partUsageNamesById,
            Map<String, String> portUsageNamesById
        ) {
            Map<String, String> pathsByPortId = new LinkedHashMap<>();
            for (EObject port : entities) {
                if (!"PORT".equals(string(port, "kind"))) {
                    continue;
                }
                EObject owner = reference(port, "parentRef");
                if (owner == null) {
                    continue;
                }
                PortOwnership ownership =
                    portOwnership(port, "parentRef", owner);
                String ownerId = string(ownership.owner(), "id");
                if (currentEntitiesById.get(ownerId) != ownership.owner()
                    || !isCurrentEntity(
                        string(ownership.owner(), "status")
                    )) {
                    throw new IllegalStateException(
                        "Cannot render SysML port ownership "
                            + string(port, "id") + ".parentRef -> " + ownerId
                            + ": target is missing or inactive"
                    );
                }
                String ownerUsageName = partUsageNamesById.get(ownerId);
                String portUsageName =
                    portUsageNamesById.get(string(port, "id"));
                if (ownerUsageName == null || portUsageName == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML port usage path for "
                            + string(port, "id")
                            + ": target part has no part usage"
                    );
                }
                pathsByPortId.put(
                    string(port, "id"),
                    ownerUsageName + "." + portUsageName
                );
            }
            return pathsByPortId;
        }

        private static Map<String, List<String>> connectionUsagesByActivity(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Map<String, String> portUsagePathsById,
            Set<String> usedNames
        ) {
            Map<String, List<String>> usagesByActivity =
                new LinkedHashMap<>();
            for (EObject connection : entities) {
                if (!"CONNECTION".equals(string(connection, "kind"))) {
                    continue;
                }
                EObject sourcePort = reference(connection, "sourcePortRef");
                EObject targetPort = reference(connection, "targetPortRef");
                EObject interfaceType = reference(connection, "interfaceRef");
                if (sourcePort == null && targetPort == null
                    && interfaceType == null) {
                    continue;
                }
                if (sourcePort == null || targetPort == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML connection "
                            + string(connection, "id")
                            + ": both sourcePortRef and targetPortRef are required"
                    );
                }
                portDefinitionName(
                    connection,
                    "sourcePortRef",
                    sourcePort,
                    declarationNamesById,
                    currentEntitiesById
                );
                portDefinitionName(
                    connection,
                    "targetPortRef",
                    targetPort,
                    declarationNamesById,
                    currentEntitiesById
                );
                String sourcePortId = string(sourcePort, "id");
                String targetPortId = string(targetPort, "id");
                String sourcePath = portUsagePathsById.get(sourcePortId);
                String targetPath = portUsagePathsById.get(targetPortId);
                if (sourcePath == null || targetPath == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML connection "
                            + string(connection, "id")
                            + ": both endpoint ports must belong to part definitions"
                    );
                }

                String usageKeyword = "connection";
                String usageType =
                    declarationNamesById.get(string(connection, "id"));
                if (interfaceType != null) {
                    validateConnectionRelationshipReference(
                        connection,
                        "interfaceRef",
                        interfaceType
                    );
                    String interfaceId = string(interfaceType, "id");
                    if (currentEntitiesById.get(interfaceId) != interfaceType
                        || !isCurrentEntity(
                            string(interfaceType, "status")
                        )) {
                        throw new IllegalStateException(
                            "Cannot render SysML interface contract "
                                + string(connection, "id")
                                + ".interfaceRef -> " + interfaceId
                                + ": target is missing or inactive"
                        );
                    }
                    usageType = declarationNamesById.get(interfaceId);
                    if (usageType == null) {
                        throw new IllegalStateException(
                            "Cannot render SysML interface contract "
                                + string(connection, "id")
                                + ".interfaceRef -> " + interfaceId
                                + ": target has no interface definition"
                        );
                    }
                    EObject interfaceSourcePort =
                        reference(interfaceType, "sourcePortRef");
                    EObject interfaceTargetPort =
                        reference(interfaceType, "targetPortRef");
                    if (interfaceSourcePort == null
                        || interfaceTargetPort == null) {
                        throw new IllegalStateException(
                            "Cannot render SysML interface contract "
                                + interfaceId
                                + ": both typed port ends are required"
                        );
                    }
                    portDefinitionName(
                        interfaceType,
                        "sourcePortRef",
                        interfaceSourcePort,
                        declarationNamesById,
                        currentEntitiesById
                    );
                    portDefinitionName(
                        interfaceType,
                        "targetPortRef",
                        interfaceTargetPort,
                        declarationNamesById,
                        currentEntitiesById
                    );
                    if (!sourcePortId.equals(
                            string(interfaceSourcePort, "id")
                        )
                        || !targetPortId.equals(
                            string(interfaceTargetPort, "id")
                        )) {
                        throw new IllegalStateException(
                            "Cannot render SysML interface usage "
                                + string(connection, "id")
                                + ": endpoint ports must match the interface's "
                                + "typed ends"
                        );
                    }
                    usageKeyword = "interface";
                }
                if (usageType == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML connection "
                            + string(connection, "id")
                            + ": connection has no definition"
                    );
                }
                String usageName = uniqueSysmlIdentifier(
                    declarationNamesById.get(string(connection, "id"))
                        + "_usage",
                    usedNames
                );
                usagesByActivity
                    .computeIfAbsent(
                        activityId(connection),
                        ignored -> new ArrayList<>()
                    )
                    .add(
                        usageKeyword + " " + usageName + " : " + usageType
                            + " connect " + sourcePath + " to " + targetPath
                            + ";"
                    );
            }
            Map<String, List<String>> result = new LinkedHashMap<>();
            usagesByActivity.forEach(
                (activityId, usages) ->
                    result.put(activityId, List.copyOf(usages))
            );
            return result;
        }

        private static void allocationUsagesByActivity(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Map<String, String> partUsageNamesById,
            Map<String, Map<String, String>> actionUsageNamesByOwnerAndTargetId,
            Map<String, List<String>> rootImplementationUsagesByActivity,
            Map<String, List<String>> allocationsByActivity,
            Map<String, Set<String>> importsByActivity,
            Set<String> usedNames
        ) {
            for (EObject owner : entities) {
                EObject allocation = reference(owner, "allocationRef");
                String ownerKind = string(owner, "kind");
                EObject implementation =
                    "BUILD_TARGET".equals(ownerKind)
                        ? reference(owner, "cppImplementationRef")
                        : null;
                if (allocation == null && implementation == null) {
                    continue;
                }
                String ownerId = string(owner, "id");
                String allocationId = null;
                String allocationName = null;
                if (allocation != null) {
                    allocationId = string(allocation, "id");
                    if (currentEntitiesById.get(allocationId) != allocation
                        || !isCurrentEntity(
                            string(allocation, "status")
                        )) {
                        throw new IllegalStateException(
                            "Cannot render SysML allocation "
                                + ownerId + ".allocationRef -> " + allocationId
                                + ": target is missing or inactive"
                        );
                    }
                    allocationName =
                        declarationNamesById.get(allocationId);
                    if (allocationName == null) {
                        throw new IllegalStateException(
                            "Cannot render SysML allocation "
                                + ownerId + ".allocationRef -> " + allocationId
                                + ": target has no allocation definition"
                        );
                    }
                }

                EObject actionOwner;
                EObject allocatedAction;
                if ("DOMAIN".equals(ownerKind)) {
                    actionOwner = owner;
                    allocatedAction = reference(owner, "conopsRef");
                } else if ("SUBSYSTEM".equals(ownerKind)) {
                    actionOwner = reference(owner, "domainRef");
                    if (actionOwner == null
                        || !"DOMAIN".equals(string(actionOwner, "kind"))) {
                        throw new IllegalStateException(
                            "Cannot render SysML allocation "
                                + ownerId + ".allocationRef"
                                + ": a SUBSYSTEM must belong to a DOMAIN"
                        );
                    }
                    allocatedAction = reference(actionOwner, "conopsRef");
                } else if ("BUILD_TARGET".equals(ownerKind)) {
                    actionOwner = owner;
                    allocatedAction = implementation;
                } else {
                    throw new IllegalStateException(
                        "Cannot render SysML allocation "
                            + ownerId + ".allocationRef"
                            + ": owner must be a DOMAIN, SUBSYSTEM, or "
                            + "BUILD_TARGET"
                    );
                }

                if (allocatedAction == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML allocation "
                            + ownerId + ".allocationRef"
                            + ": an action endpoint is required"
                    );
                }
                String actionId = string(allocatedAction, "id");
                String expectedActionKind = "BUILD_TARGET".equals(ownerKind)
                    ? "CPP_IMPLEMENTATION"
                    : "CONOPS";
                if (!expectedActionKind.equals(
                    string(allocatedAction, "kind")
                )) {
                    throw new IllegalStateException(
                        "Cannot render SysML allocation "
                            + ownerId + ".allocationRef -> " + allocationId
                            + ": action endpoint must be "
                            + expectedActionKind
                    );
                }
                if (currentEntitiesById.get(actionId) != allocatedAction
                    || !isCurrentEntity(
                        string(allocatedAction, "status")
                    )) {
                    throw new IllegalStateException(
                        "Cannot render SysML allocation "
                            + ownerId + ".allocationRef"
                            + ": action endpoint is missing or inactive"
                    );
                }
                String actionName = declarationNamesById.get(actionId);
                String actionOwnerId = string(actionOwner, "id");
                String actionOwnerUsage =
                    partUsageNamesById.get(actionOwnerId);
                String targetPartUsage = partUsageNamesById.get(ownerId);
                if (actionName == null || actionOwnerUsage == null
                    || targetPartUsage == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML allocation "
                            + ownerId + ".allocationRef"
                            + ": action or part endpoint has no generated usage"
                    );
                }

                String allocatedSource;
                if ("BUILD_TARGET".equals(ownerKind)) {
                    String implementationUsageName =
                        uniqueSysmlIdentifier(
                            actionName + "_allocation_source_" + ownerId,
                            usedNames
                        );
                    rootImplementationUsagesByActivity
                        .computeIfAbsent(
                            activityId(owner),
                            ignored -> new ArrayList<>()
                        )
                        .add(
                            "state " + implementationUsageName + " : "
                                + actionName + ";"
                        );
                    allocatedSource = implementationUsageName;
                } else {
                    Map<String, String> actionUsageNames =
                        actionUsageNamesByOwnerAndTargetId.get(actionOwnerId);
                    String actionUsageName = actionUsageNames == null
                        ? null
                        : actionUsageNames.get(actionId);
                    if (actionUsageName == null) {
                        throw new IllegalStateException(
                            "Cannot render SysML allocation "
                                + ownerId + ".allocationRef"
                                + ": action endpoint has no performed usage"
                        );
                    }
                    allocatedSource =
                        actionOwnerUsage + "." + actionUsageName;
                }

                String targetPath = "SUBSYSTEM".equals(ownerKind)
                    ? actionOwnerUsage + "." + targetPartUsage
                    : targetPartUsage;
                String allocationUsageName = uniqueSysmlIdentifier(
                    ownerId + "_allocation_" + actionId + "_to_" + ownerId,
                    usedNames
                );
                String allocationUsage = "allocation " + allocationUsageName;
                if (allocationName != null) {
                    allocationUsage += " : " + allocationName;
                }
                allocationsByActivity
                    .computeIfAbsent(
                        activityId(owner),
                        ignored -> new ArrayList<>()
                    )
                    .add(
                        allocationUsage + " allocate " + allocatedSource
                            + " to " + targetPath + ";"
                    );
                if (allocation != null) {
                    addSysmlImport(
                        importsByActivity,
                        activityId(owner),
                        activityId(allocation)
                    );
                }
                addSysmlImport(
                    importsByActivity,
                    activityId(owner),
                    activityId(actionOwner)
                );
                addSysmlImport(
                    importsByActivity,
                    activityId(owner),
                    activityId(allocatedAction)
                );
            }
        }

        private static void addSysmlImport(
            Map<String, Set<String>> importsByActivity,
            String sourceActivityId,
            String importedActivityId
        ) {
            String sourcePackageName = sysmlActivityName(sourceActivityId);
            String importedPackageName = sysmlActivityName(importedActivityId);
            if (sourcePackageName.equals(importedPackageName)) {
                return;
            }
            importsByActivity
                .computeIfAbsent(
                    sourceActivityId,
                    ignored -> new LinkedHashSet<>()
                )
                .add(
                    "private import '"
                        + escapeSysmlString(importedPackageName)
                        + "'::*;"
                );
        }

        private static Map<String, List<String>> requiredConstraintsByRequirementId(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Set<String> usedNames
        ) {
            Map<String, List<String>> constraintsByRequirementId =
                new LinkedHashMap<>();
            for (EObject constraint : entities) {
                EObject requirement = reference(constraint, "requirementRef");
                if (requirement == null) {
                    continue;
                }
                RequirementConstraint association = requirementConstraint(
                    constraint,
                    "requirementRef",
                    requirement
                );
                if (association == null) {
                    continue;
                }
                String requirementId = string(
                    association.requirement(),
                    "id"
                );
                if (currentEntitiesById.get(requirementId)
                        != association.requirement()
                    || !isCurrentEntity(
                        string(association.requirement(), "status")
                    )) {
                    throw new IllegalStateException(
                        "Cannot render SysML requirement constraint "
                            + string(constraint, "id") + ".requirementRef -> "
                            + requirementId
                            + ": target is missing or inactive"
                    );
                }
                String constraintId = string(association.constraint(), "id");
                String constraintName = declarationNamesById.get(constraintId);
                if (constraintName == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML requirement constraint "
                            + constraintId + ": constraint has no definition"
                    );
                }
                String usageName = uniqueSysmlIdentifier(
                    constraintName + "_required",
                    usedNames
                );
                constraintsByRequirementId
                    .computeIfAbsent(
                        requirementId,
                        ignored -> new ArrayList<>()
                    )
                    .add(
                        "require constraint " + usageName + " : "
                            + constraintName + ";"
                    );
            }
            Map<String, List<String>> result = new LinkedHashMap<>();
            constraintsByRequirementId.forEach(
                (requirementId, constraints) ->
                    result.put(requirementId, List.copyOf(constraints))
            );
            return result;
        }

        private static Map<String, List<String>>
            nestedVerificationUsagesBySuiteId(
                List<EObject> entities,
                Map<String, EObject> currentEntitiesById,
                Map<String, String> declarationNamesById,
                Set<String> usedNames
            ) {
            Map<String, List<String>> usagesBySuiteId = new LinkedHashMap<>();
            for (EObject testCase : entities) {
                for (EReference reference
                    : testCase.eClass().getEAllReferences()) {
                    if (!isLifecycleRelationshipReference(reference)) {
                        continue;
                    }
                    for (EObject target : referenceValues(testCase, reference)) {
                        VerificationHierarchy hierarchy =
                            verificationHierarchy(
                                testCase,
                                reference.getName(),
                                target
                            );
                        if (hierarchy == null) {
                            continue;
                        }
                        String suiteId = string(hierarchy.suite(), "id");
                        if (currentEntitiesById.get(suiteId)
                                != hierarchy.suite()
                            || !isCurrentEntity(
                                string(hierarchy.suite(), "status")
                            )) {
                            throw new IllegalStateException(
                                "Cannot render SysML verification hierarchy "
                                    + string(testCase, "id")
                                    + ".testSuiteRef -> " + suiteId
                                    + ": target is missing or inactive"
                            );
                        }
                        String testCaseId = string(hierarchy.testCase(), "id");
                        String testCaseName =
                            declarationNamesById.get(testCaseId);
                        if (testCaseName == null) {
                            throw new IllegalStateException(
                                "Cannot render SysML verification hierarchy "
                                    + testCaseId
                                    + ": test case has no verification definition"
                            );
                        }
                        String usageName = uniqueSysmlIdentifier(
                            testCaseName + "_in_suite",
                            usedNames
                        );
                        usagesBySuiteId
                            .computeIfAbsent(
                                suiteId,
                                ignored -> new ArrayList<>()
                            )
                            .add(
                                "verification " + usageName + " : "
                                    + testCaseName + ";"
                            );
                    }
                }
            }
            Map<String, List<String>> result = new LinkedHashMap<>();
            usagesBySuiteId.forEach(
                (suiteId, usages) -> result.put(suiteId, List.copyOf(usages))
            );
            return result;
        }

        private static PerformedActions performedActionsByOwnerId(
            List<EObject> entities,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Set<String> usedNames
        ) {
            Map<String, List<String>> actionsByOwnerId = new LinkedHashMap<>();
            Map<String, Map<String, String>> usageNamesByOwnerAndTargetId =
                new LinkedHashMap<>();
            for (EObject owner : entities) {
                for (EReference reference : owner.eClass().getEAllReferences()) {
                    if (!isLifecycleRelationshipReference(reference)) {
                        continue;
                    }
                    for (EObject target : referenceValues(owner, reference)) {
                        if (validateActionSubsystemReference(
                            owner,
                            reference.getName(),
                            target
                        )) {
                            String targetId = string(target, "id");
                            if (currentEntitiesById.get(targetId) != target
                                || !isCurrentEntity(
                                    string(target, "status")
                                )) {
                                throw new IllegalStateException(
                                    "Cannot render SysML performed action "
                                        + string(owner, "id") + "."
                                        + reference.getName() + " -> " + targetId
                                        + ": target is missing or inactive"
                                );
                            }
                            String actionId = string(owner, "id");
                            String actionName =
                                declarationNamesById.get(actionId);
                            if (actionName == null) {
                                throw new IllegalStateException(
                                    "Cannot render SysML performed action "
                                        + actionId
                                        + ": action has no definition"
                                );
                            }
                            String usageName = uniqueSysmlIdentifier(
                                actionName + "_performed_by_" + targetId,
                                usedNames
                            );
                            usageNamesByOwnerAndTargetId
                                .computeIfAbsent(
                                    targetId,
                                    ignored -> new LinkedHashMap<>()
                                )
                                .put(actionId, usageName);
                            actionsByOwnerId
                                .computeIfAbsent(
                                    targetId,
                                    ignored -> new ArrayList<>()
                                )
                                .add(
                                    "perform action " + usageName + " : "
                                        + actionName + ";"
                                );
                            continue;
                        }
                        if (!validatePerformedActionReference(
                            owner,
                            reference.getName(),
                            target
                        )) {
                            continue;
                        }
                        String targetId = string(target, "id");
                        if (currentEntitiesById.get(targetId) != target
                            || !isCurrentEntity(
                                string(target, "status")
                            )) {
                            throw new IllegalStateException(
                                "Cannot render SysML performed action "
                                    + string(owner, "id") + "."
                                    + reference.getName() + " -> " + targetId
                                    + ": target is missing or inactive"
                            );
                        }
                        String actionName = declarationNamesById.get(targetId);
                        if (actionName == null) {
                            throw new IllegalStateException(
                                "Cannot render SysML performed action "
                                    + string(owner, "id") + "."
                                    + reference.getName() + " -> " + targetId
                                    + ": target has no action definition"
                            );
                        }
                        String usageName = uniqueSysmlIdentifier(
                            actionName + "_performed",
                            usedNames
                        );
                        usageNamesByOwnerAndTargetId
                            .computeIfAbsent(
                                string(owner, "id"),
                                ignored -> new LinkedHashMap<>()
                            )
                            .put(targetId, usageName);
                        actionsByOwnerId
                            .computeIfAbsent(
                                string(owner, "id"),
                                ignored -> new ArrayList<>()
                            )
                            .add(
                                "perform action " + usageName + " : "
                                    + actionName + ";"
                            );
                    }
                }
            }
            Map<String, List<String>> result = new LinkedHashMap<>();
            actionsByOwnerId.forEach(
                (ownerId, actions) -> result.put(ownerId, List.copyOf(actions))
            );
            return new PerformedActions(result, usageNamesByOwnerAndTargetId);
        }

        private static String entitySysml(
            EObject entity,
            String kind,
            String status,
            String declarationName,
            String subjectType,
            String requirementType,
            List<String> nestedPartUsages,
            List<String> nestedPortUsages,
            List<String> requiredConstraints,
            RequirementSubject requirementSubject,
            List<String> performedActions,
            List<String> nestedVerificationUsages,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String id = string(entity, "id");
            String name = string(entity, "name");
            StringBuilder body = new StringBuilder();
            appendDocumentation(body, name);
            appendDocumentation(body, string(entity, "statement"));

            Set<String> excludedAttributes =
                new HashSet<>(List.of(
                    "id",
                    "name",
                    "kind",
                    "activityId",
                    "status",
                    "constraintExpression",
                    "constraintVariables",
                    "baseType"
                ));
            if (isVerificationDefinitionKind(kind)) {
                excludedAttributes.add("expected");
            }
            if ("VERIFICATION_EVIDENCE".equals(kind)) {
                excludedAttributes.add("result");
            }
            if ("StateMachine".equals(entity.eClass().getName())) {
                excludedAttributes.add("outputType");
            } else if (reference(entity, "outputTypeRef") != null) {
                throw new IllegalStateException(
                    "Cannot render outputTypeRef on non-state-machine "
                        + string(entity, "id")
                );
            }
            if (!"DATA_TYPE".equals(kind)
                && ((string(entity, "baseType") != null
                        && !string(entity, "baseType").isBlank())
                    || reference(entity, "baseTypeRef") != null)) {
                throw new IllegalStateException(
                    "Cannot render a base type on non-data-type "
                        + string(entity, "id")
                );
            }
            boolean actionDefinition = isActionDefinitionKind(kind)
                && !"StateMachine".equals(entity.eClass().getName());
            if (actionDefinition) {
                excludedAttributes.add("signature");
            }
            appendAttributes(entity, body, excludedAttributes);
            if (actionDefinition) {
                appendActionSignature(entity, body);
            }
            appendVerificationContent(
                entity,
                kind,
                subjectType,
                requirementType,
                body
            );
            appendPortEndpoints(
                entity,
                kind,
                body,
                declarationNamesById,
                currentEntitiesById
            );
            appendAttribute(
                body,
                "status",
                "String",
                status == null ? "active" : status
            );
            for (String usage : nestedPartUsages) {
                body.append("    ").append(usage).append("\n");
            }
            for (String usage : nestedPortUsages) {
                body.append("    ").append(usage).append("\n");
            }
            for (String performedAction : performedActions) {
                body.append("    ").append(performedAction).append("\n");
            }
            for (String verificationUsage : nestedVerificationUsages) {
                body.append("    ").append(verificationUsage).append("\n");
            }
            if ("REQUIREMENT".equals(kind)) {
                if (requirementSubject != null) {
                    body.append("    ")
                        .append(requirementSubject.declaration())
                        .append("\n");
                }
                appendConstraintClause(entity, body, true);
                for (String requiredConstraint : requiredConstraints) {
                    body.append("    ")
                        .append(requiredConstraint)
                        .append("\n");
                }
            }
            if ("CONSTRAINT".equals(kind)) {
                appendConstraintClause(entity, body, false);
            }
            if ("StateMachine".equals(entity.eClass().getName())) {
                appendStateMachineSysml(
                    entity,
                    body,
                    declarationNamesById,
                    currentEntitiesById
                );
            }

            String typeSpecialization = "";
            if ("DATA_TYPE".equals(kind)) {
                String baseType = dataTypeBaseType(
                    entity,
                    declarationNamesById,
                    currentEntitiesById
                );
                if (baseType != null) {
                    typeSpecialization = " :> " + baseType;
                }
            }
            return sysmlKeyword(entity, kind) +
                " " + sysmlIdentityTag(id) + " " + declarationName
                    + typeSpecialization + " {\n" + body + "}";
        }

        private static void appendPortEndpoints(
            EObject entity,
            String kind,
            StringBuilder body,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            if (!"CONNECTION".equals(kind) && !"INTERFACE".equals(kind)) {
                return;
            }
            EObject sourcePort = reference(entity, "sourcePortRef");
            EObject targetPort = reference(entity, "targetPortRef");
            if (sourcePort == null && targetPort == null) {
                if ("CONNECTION".equals(kind)) {
                    body.append("    end source : Ports::Port;\n")
                        .append("    end target : Ports::Port;\n");
                }
                return;
            }
            if (sourcePort == null || targetPort == null) {
                throw new IllegalStateException(
                    "Cannot render SysML " + kind.toLowerCase(Locale.ROOT) + " "
                        + string(entity, "id")
                        + ": both sourcePortRef and targetPortRef are required"
                );
            }
            String sourcePortName = portDefinitionName(
                entity,
                "sourcePortRef",
                sourcePort,
                declarationNamesById,
                currentEntitiesById
            );
            String targetPortName = portDefinitionName(
                entity,
                "targetPortRef",
                targetPort,
                declarationNamesById,
                currentEntitiesById
            );
            if ("INTERFACE".equals(kind)) {
                body.append("    end port source : ")
                    .append(sourcePortName)
                    .append(";\n")
                    .append("    end port target : ")
                    .append(targetPortName)
                    .append(";\n");
            } else {
                body.append("    end source : ")
                    .append(sourcePortName)
                    .append(";\n")
                    .append("    end target : ")
                    .append(targetPortName)
                    .append(";\n");
            }
        }

        private static String portDefinitionName(
            EObject relationship,
            String featureName,
            EObject port,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String portId = string(port, "id");
            if (!"PORT".equals(string(port, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML port endpoint "
                        + string(relationship, "id") + "." + featureName
                        + " -> " + portId + ": target must be a PORT"
                );
            }
            if (portId == null || currentEntitiesById.get(portId) != port
                || !isCurrentEntity(string(port, "status"))) {
                throw new IllegalStateException(
                    "Cannot render SysML port endpoint "
                        + string(relationship, "id") + "." + featureName
                        + " -> " + portId + ": target is missing or inactive"
                );
            }
            String declarationName = declarationNamesById.get(portId);
            if (declarationName == null) {
                throw new IllegalStateException(
                    "Cannot render SysML port endpoint "
                        + string(relationship, "id") + "." + featureName
                        + " -> " + portId + ": target has no port definition"
                );
            }
            return declarationName;
        }

        private static void appendAttributes(
            EObject entity,
            StringBuilder body,
            Set<String> excludedAttributes
        ) {
            for (EAttribute attribute : entity.eClass().getEAllAttributes()) {
                if (excludedAttributes.contains(attribute.getName())
                    || !entity.eIsSet(attribute)) {
                    continue;
                }

                Object value = entity.eGet(attribute);
                String type = sysmlAttributeType(attribute);
                if (attribute.isMany()) {
                    if (!(value instanceof List<?> values)) {
                        throw new IllegalStateException(
                            "Expected a list for lifecycle attribute "
                                + attribute.getName()
                        );
                    }
                    for (int index = 0; index < values.size(); index++) {
                        Object item = values.get(index);
                        if (item != null) {
                            appendAttribute(
                                body,
                                attribute.getName() + "_" + (index + 1),
                                type,
                                item
                            );
                        }
                    }
                } else if (value != null) {
                    appendAttribute(
                        body,
                        attribute.getName(),
                        type,
                        value
                    );
                }
            }
        }

        private static boolean isLifecycleRelationshipReference(
            EReference reference
        ) {
            String name = reference.getName();
            return "parentRef".equals(name)
                || name.endsWith("Ref")
                || name.endsWith("Refs");
        }

        private record LifecycleTraceDefinition(
            String sourceKind,
            List<String> targetKinds
        ) {
        }

        private static void appendLifecycleTraceUsages(
            List<EObject> traces,
            Map<String, EObject> currentEntitiesById,
            Map<String, String> declarationNamesById,
            Map<String, Map<String, String>> relationshipRoleNamesByActivity,
            Map<String, List<String>> roleDefinitionsByActivity,
            Map<String, List<String>> metadataUsagesByActivity,
            Map<String, Set<String>> importsByActivity,
            Set<String> usedDefinitionNames,
            Set<String> usedSysmlNames
        ) {
            Set<String> traceIds = new HashSet<>();
            for (EObject trace : traces) {
                if (!isCurrentEntity(string(trace, "status"))) {
                    continue;
                }
                String traceId = string(trace, "id");
                if (traceId == null || traceId.isBlank()) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace without an id"
                    );
                }
                if (!traceIds.add(traceId)) {
                    throw new IllegalStateException(
                        "Multiple current lifecycle traces share id " + traceId
                    );
                }

                String kind = string(trace, "kind");
                LifecycleTraceDefinition definition =
                    lifecycleTraceDefinition(traceId, kind);
                EObject source = reference(trace, "sourceRef");
                EObject target = reference(trace, "targetRef");
                if (source == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + ": sourceRef is missing"
                    );
                }
                if (target == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + ": targetRef is missing"
                    );
                }

                String sourceId = string(source, "id");
                String targetId = string(target, "id");
                if (sourceId == null
                    || currentEntitiesById.get(sourceId) != source) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + " sourceRef -> " + sourceId
                            + ": source is missing or inactive"
                    );
                }
                if (targetId == null
                    || currentEntitiesById.get(targetId) != target) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + " targetRef -> " + targetId
                            + ": target is missing or inactive"
                    );
                }

                String sourceKind = string(source, "kind");
                String targetKind = string(target, "kind");
                if (sourceKind == null || sourceKind.isBlank()
                    || targetKind == null || targetKind.isBlank()) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + ": source and target must have lifecycle kinds"
                    );
                }
                if (definition.sourceKind() != null
                    && !definition.sourceKind().equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + " (" + kind + "): source kind must be "
                            + definition.sourceKind() + " but was " + sourceKind
                    );
                }
                if (!definition.targetKinds().isEmpty()
                    && !definition.targetKinds().contains(targetKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + " (" + kind + "): target kind must be "
                            + String.join(" or ", definition.targetKinds())
                            + " but was " + targetKind
                    );
                }

                String sourceName = declarationNamesById.get(sourceId);
                String targetName = declarationNamesById.get(targetId);
                if (sourceName == null || targetName == null) {
                    throw new IllegalStateException(
                        "Cannot render SysML lifecycle trace " + traceId
                            + ": source or target has no definition"
                    );
                }
                String sourceActivityId = activityId(source);
                String targetActivityId = activityId(target);
                addSysmlImport(
                    importsByActivity,
                    sourceActivityId,
                    targetActivityId
                );

                String roleKey = "LifecycleTrace"
                    + kind.substring(0, 1).toUpperCase(Locale.ROOT)
                    + kind.substring(1);
                Map<String, String> relationshipRoleNames =
                    relationshipRoleNamesByActivity.computeIfAbsent(
                        sourceActivityId,
                        ignored -> new LinkedHashMap<>()
                    );
                String roleName = relationshipRoleNames.computeIfAbsent(
                    roleKey,
                    role -> uniqueSysmlIdentifier(
                        role,
                        usedDefinitionNames
                    )
                );
                usedSysmlNames.add(roleName);
                String roleDefinition = "metadata def " + roleName + ";";
                List<String> roleDefinitions =
                    roleDefinitionsByActivity.computeIfAbsent(
                        sourceActivityId,
                        ignored -> new ArrayList<>()
                    );
                if (!roleDefinitions.contains(roleDefinition)) {
                    roleDefinitions.add(roleDefinition);
                }

                String usageName = uniqueSysmlIdentifier(
                    traceId,
                    usedSysmlNames
                );
                metadataUsagesByActivity
                    .computeIfAbsent(
                        sourceActivityId,
                        ignored -> new ArrayList<>()
                    )
                    .add(
                        "metadata " + sysmlIdentityTag(traceId) + " "
                            + usageName + " : " + roleName + " about "
                            + sourceName + ", " + targetName + ";"
                    );
            }
        }

        private static LifecycleTraceDefinition lifecycleTraceDefinition(
            String traceId,
            String kind
        ) {
            return switch (kind == null ? "" : kind) {
                case "test" -> new LifecycleTraceDefinition(null, List.of());
                case "StakeholderNeedToConcern" ->
                    new LifecycleTraceDefinition(
                        "STAKEHOLDER_NEED",
                        List.of("CONCERN")
                    );
                case "ChangeRequestLineage" ->
                    new LifecycleTraceDefinition(
                        "CHANGE_REQUEST",
                        List.of("CONCERN")
                    );
                case "ConopsToStakeholderNeeds" ->
                    new LifecycleTraceDefinition(
                        "CONOPS",
                        List.of("STAKEHOLDER_NEED")
                    );
                case "ValidationScenarioToConops" ->
                    new LifecycleTraceDefinition(
                        "VALIDATION_SCENARIO",
                        List.of("CONOPS")
                    );
                case "RequirementToStakeholderNeed" ->
                    new LifecycleTraceDefinition(
                        "REQUIREMENT",
                        List.of("STAKEHOLDER_NEED")
                    );
                case "RequirementToDomainOrSubsystem" ->
                    new LifecycleTraceDefinition(
                        "REQUIREMENT",
                        List.of("DOMAIN", "SUBSYSTEM")
                    );
                case "ConstraintToRequirement" ->
                    new LifecycleTraceDefinition(
                        "CONSTRAINT",
                        List.of("REQUIREMENT")
                    );
                case "BehaviorToRequirement" ->
                    new LifecycleTraceDefinition(
                        "BEHAVIOR",
                        List.of("REQUIREMENT")
                    );
                case "EntrypointToBehaviorAndRequirement" ->
                    new LifecycleTraceDefinition(
                        "ENTRYPOINT",
                        List.of("BEHAVIOR", "REQUIREMENT")
                    );
                case "DomainToConops" ->
                    new LifecycleTraceDefinition(
                        "DOMAIN",
                        List.of("CONOPS")
                    );
                case "SubsystemToDomain" ->
                    new LifecycleTraceDefinition(
                        "SUBSYSTEM",
                        List.of("DOMAIN")
                    );
                case "CppImplementationToEntrypoint" ->
                    new LifecycleTraceDefinition(
                        "CPP_IMPLEMENTATION",
                        List.of("ENTRYPOINT")
                    );
                case "BuildTargetToCppImplementation" ->
                    new LifecycleTraceDefinition(
                        "BUILD_TARGET",
                        List.of("CPP_IMPLEMENTATION")
                    );
                case "VerificationEvidenceToPlanAndTest" ->
                    new LifecycleTraceDefinition(
                        "VERIFICATION_EVIDENCE",
                        List.of("VERIFICATION_PLAN", "TEST_CASE")
                    );
                case "ReleaseToBuildTarget" ->
                    new LifecycleTraceDefinition(
                        "RELEASE",
                        List.of("BUILD_TARGET")
                    );
                default -> throw new IllegalStateException(
                    "Cannot render SysML lifecycle trace " + traceId
                        + ": unsupported trace kind "
                        + (kind == null ? "<missing>" : kind)
                );
            };
        }

        private record PartComposition(EObject parent, EObject child) {
        }

        private record PortOwnership(EObject owner, EObject port) {
        }

        private record PerformedActions(
            Map<String, List<String>> usagesByOwnerId,
            Map<String, Map<String, String>> usageNamesByOwnerAndTargetId
        ) {
        }

        private record RequirementDerivation(
            EObject original,
            EObject derived,
            String featureName
        ) {
        }

        private record RequirementSubject(
            String targetId,
            String declaration
        ) {
        }

        private record RequirementSatisfaction(
            EObject action,
            EObject requirement
        ) {
        }

        private record RequirementConstraint(
            EObject constraint,
            EObject requirement
        ) {
        }

        private record VerificationHierarchy(
            EObject suite,
            EObject testCase
        ) {
        }

        private record VerificationObjective(EObject requirement) {
        }

        private static PartComposition partComposition(
            EObject source,
            EReference reference,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            String targetKind = string(target, "kind");
            String featureName = reference.getName();
            if ("parentRef".equals(featureName)
                && isPartDefinitionKind(sourceKind)) {
                if (!isPartDefinitionKind(targetKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML composition "
                            + string(source, "id") + "." + featureName
                            + " -> " + string(target, "id")
                            + ": target must be a part definition"
                    );
                }
                return new PartComposition(target, source);
            }
            if ("SUBSYSTEM".equals(sourceKind)
                && "domainRef".equals(featureName)) {
                if (!"DOMAIN".equals(targetKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML composition "
                            + string(source, "id") + "." + featureName
                            + " -> " + string(target, "id")
                            + ": target must be a DOMAIN"
                    );
                }
                return new PartComposition(target, source);
            }
            if ("DOMAIN".equals(sourceKind)
                && "subsystemRefs".equals(featureName)) {
                if (!"SUBSYSTEM".equals(targetKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML composition "
                            + string(source, "id") + "." + featureName
                            + " -> " + string(target, "id")
                            + ": target must be a SUBSYSTEM"
                    );
                }
                return new PartComposition(source, target);
            }
            return null;
        }

        private static PortOwnership portOwnership(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"PORT".equals(string(source, "kind"))
                || !"parentRef".equals(featureName)) {
                return null;
            }
            if (!isPartDefinitionKind(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML port ownership "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a part definition"
                );
            }
            return new PortOwnership(target, source);
        }

        private static boolean validateConnectionRelationshipReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            String expectedKind = null;
            String relationship = "connection endpoint";
            if ("sourcePortRef".equals(featureName)
                || "targetPortRef".equals(featureName)) {
                if (!"CONNECTION".equals(sourceKind)
                    && !"INTERFACE".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML connection endpoint "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a CONNECTION or INTERFACE"
                    );
                }
                expectedKind = "PORT";
            } else if ("interfaceRef".equals(featureName)) {
                if (!"CONNECTION".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML interface contract "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a CONNECTION"
                    );
                }
                expectedKind = "INTERFACE";
                relationship = "interface contract";
            }
            if (expectedKind == null) {
                return false;
            }
            if (!expectedKind.equals(string(target, "kind"))) {
                String article = "INTERFACE".equals(expectedKind) ? "an " : "a ";
                throw new IllegalStateException(
                    "Cannot render SysML " + relationship + " "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be " + article + expectedKind
                );
            }
            return true;
        }

        private static boolean validateAllocationRelationshipReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"allocationRef".equals(featureName)) {
                return false;
            }
            String sourceKind = string(source, "kind");
            if (!"DOMAIN".equals(sourceKind)
                && !"SUBSYSTEM".equals(sourceKind)
                && !"BUILD_TARGET".equals(sourceKind)) {
                throw new IllegalStateException(
                    "Cannot render SysML allocation "
                        + string(source, "id") + "." + featureName
                        + ": owner must be a DOMAIN, SUBSYSTEM, or BUILD_TARGET"
                );
            }
            if (!"ALLOCATION".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML allocation "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be an ALLOCATION"
                );
            }
            return true;
        }

        private static boolean validateImplementationRelationshipReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"cppImplementationRef".equals(featureName)) {
                return false;
            }
            String sourceKind = string(source, "kind");
            if (!"BUILD_TARGET".equals(sourceKind)
                && !"TEST_SUITE".equals(sourceKind)
                && !"TEST_CASE".equals(sourceKind)) {
                throw new IllegalStateException(
                    "Cannot render SysML implementation allocation "
                        + string(source, "id") + "." + featureName
                        + ": owner must be a BUILD_TARGET, TEST_SUITE, or "
                        + "TEST_CASE"
                );
            }
            if (!"CPP_IMPLEMENTATION".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML implementation allocation "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a CPP_IMPLEMENTATION"
                );
            }
            return true;
        }

        private static boolean validateLifecycleMetadataReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            String expectedKind;
            String relationship;
            if ("buildTargetRef".equals(featureName)) {
                expectedKind = "BUILD_TARGET";
                relationship = "release build target";
            } else if ("deploymentRef".equals(featureName)) {
                expectedKind = "DEPLOYMENT";
                relationship = "release deployment";
            } else {
                return false;
            }
            String sourceKind = string(source, "kind");
            if (!"RELEASE".equals(sourceKind)
                && !"VALIDATION_SCENARIO".equals(sourceKind)) {
                throw new IllegalStateException(
                    "Cannot render SysML " + relationship + " "
                        + string(source, "id") + "." + featureName
                        + ": owner must be a RELEASE or VALIDATION_SCENARIO"
                );
            }
            if (!expectedKind.equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML " + relationship + " "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a " + expectedKind
                );
            }
            return true;
        }

        private static String typedLifecycleRelationshipRole(
            EObject source,
            String featureName,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            String expectedKind;
            String roleName;
            if ("StateMachine".equals(source.eClass().getName())
                && "behaviorRef".equals(featureName)) {
                expectedKind = "BEHAVIOR";
                roleName = "LifecycleStateMachineBehaviorReference";
            } else if ("concernRef".equals(featureName)) {
                if (!"STAKEHOLDER_NEED".equals(sourceKind)
                    && !"CHANGE_REQUEST".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML concern reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a STAKEHOLDER_NEED or "
                            + "CHANGE_REQUEST"
                    );
                }
                expectedKind = "CONCERN";
                roleName = "LifecycleConcernReference";
            } else if ("stakeholderNeedRefs".equals(featureName)) {
                if ("REQUIREMENT".equals(sourceKind)) {
                    return null;
                }
                if (!"CONOPS".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML stakeholder-need reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a CONOPS"
                    );
                }
                expectedKind = "STAKEHOLDER_NEED";
                roleName = "LifecycleConopsStakeholderNeed";
            } else if ("subsystemRefs".equals(featureName)
                && "REQUIREMENT".equals(sourceKind)) {
                expectedKind = "SUBSYSTEM";
                roleName = "LifecycleRequirementSubsystemSubject";
            } else if ("conopsRef".equals(featureName)) {
                if ("DOMAIN".equals(sourceKind)
                    || "SUBSYSTEM".equals(sourceKind)
                    || "VALIDATION_SCENARIO".equals(sourceKind)) {
                    return null;
                }
                if (!"REQUIREMENT".equals(sourceKind)
                    && !"RELEASE".equals(sourceKind)
                    && !"BASELINE".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML CONOPS reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a REQUIREMENT, RELEASE, or "
                            + "BASELINE"
                    );
                }
                expectedKind = "CONOPS";
                roleName = "LifecycleOperationalContext";
            } else if ("baselineRef".equals(featureName)) {
                if (!"RELEASE".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML baseline reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a RELEASE"
                    );
                }
                expectedKind = "BASELINE";
                roleName = "LifecycleReleaseBaselineReference";
            } else if ("cppImplementationRef".equals(featureName)
                && ("TEST_SUITE".equals(sourceKind)
                    || "TEST_CASE".equals(sourceKind))) {
                expectedKind = "CPP_IMPLEMENTATION";
                roleName = "LifecycleVerificationImplementationReference";
            } else if ("releaseRef".equals(featureName)) {
                if (!"BASELINE".equals(sourceKind)) {
                    throw new IllegalStateException(
                        "Cannot render SysML release reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a BASELINE"
                    );
                }
                expectedKind = "RELEASE";
                roleName = "LifecycleBaselineReleaseReference";
            } else if ("requirementRef".equals(featureName)
                && ("RELEASE".equals(sourceKind)
                    || "BASELINE".equals(sourceKind))) {
                expectedKind = "REQUIREMENT";
                roleName = "RELEASE".equals(sourceKind)
                    ? "LifecycleReleaseRequirementReference"
                    : "LifecycleBaselineRequirementReference";
            } else if ("changeRequestRef".equals(featureName)) {
                if ("STAKEHOLDER_NEED".equals(sourceKind)) {
                    expectedKind = "CHANGE_REQUEST";
                    roleName = "LifecycleNeedChangeRequestReference";
                } else if ("CHANGE_REQUEST".equals(sourceKind)) {
                    expectedKind = "CHANGE_REQUEST";
                    roleName = "LifecycleChangeRequestLineage";
                } else {
                    throw new IllegalStateException(
                        "Cannot render SysML change-request reference "
                            + string(source, "id") + "." + featureName
                            + ": owner must be a STAKEHOLDER_NEED or "
                            + "CHANGE_REQUEST"
                    );
                }
            } else {
                return null;
            }

            if (!expectedKind.equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML relationship "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a " + expectedKind
                );
            }
            return roleName;
        }

        private static VerificationHierarchy verificationHierarchy(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"TEST_CASE".equals(string(source, "kind"))
                || !"testSuiteRef".equals(featureName)) {
                return null;
            }
            if (!"TEST_SUITE".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML verification hierarchy "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a TEST_SUITE"
                );
            }
            return new VerificationHierarchy(target, source);
        }

        private static RequirementDerivation requirementDerivation(
            EObject source,
            EReference reference,
            EObject target
        ) {
            if (!"REQUIREMENT".equals(string(source, "kind"))) {
                return null;
            }
            String expectedTargetKind = switch (reference.getName()) {
                case "stakeholderNeedRefs" -> "STAKEHOLDER_NEED";
                case "requirementRef" -> "REQUIREMENT";
                default -> null;
            };
            if (expectedTargetKind == null) {
                return null;
            }
            if (!expectedTargetKind.equals(string(target, "kind"))) {
                String expectedTarget = "STAKEHOLDER_NEED".equals(
                    expectedTargetKind
                ) ? "a stakeholder need" : "a requirement";
                throw new IllegalStateException(
                    "Cannot render SysML derivation "
                        + string(source, "id") + "."
                        + reference.getName() + " -> " + string(target, "id")
                        + ": target must be " + expectedTarget
                );
            }
            return new RequirementDerivation(
                target,
                source,
                reference.getName()
            );
        }

        private static Map<String, RequirementSubject>
            requirementSubjectsByRequirementId(
                List<EObject> entities,
                Map<String, EObject> currentEntitiesById,
                Map<String, String> declarationNamesById,
                Set<String> usedSysmlNames
            ) {
            Map<String, RequirementSubject> subjectsByRequirementId =
                new LinkedHashMap<>();
            for (EObject requirement : entities) {
                if (!"REQUIREMENT".equals(string(requirement, "kind"))) {
                    continue;
                }
                String requirementId = string(requirement, "id");
                EObject domain = reference(requirement, "domainRef");
                EObject primaryTarget = domain;
                List<EObject> subsystemTargets = referenceValues(
                    requirement,
                    (EReference) requirement.eClass()
                        .getEStructuralFeature("subsystemRefs")
                );
                if (primaryTarget == null && !subsystemTargets.isEmpty()) {
                    primaryTarget = subsystemTargets.get(0);
                }
                if (primaryTarget == null) {
                    continue;
                }
                List<EObject> targets = new ArrayList<>();
                if (domain != null) {
                    targets.add(domain);
                }
                targets.addAll(subsystemTargets);
                for (EObject target : targets) {
                    String featureName = target == domain
                        ? "domainRef"
                        : "subsystemRefs";
                    validateRequirementSubjectReference(
                        requirement,
                        featureName,
                        target
                    );
                    String targetId = string(target, "id");
                    if (currentEntitiesById.get(targetId) != target
                        || !isCurrentEntity(string(target, "status"))) {
                        throw new IllegalStateException(
                            "Cannot render SysML requirement subject "
                                + requirementId + "." + featureName + " -> "
                                + targetId + ": target is missing or inactive"
                        );
                    }
                    if (declarationNamesById.get(targetId) == null) {
                        throw new IllegalStateException(
                            "Cannot render SysML requirement subject "
                                + requirementId + "." + featureName + " -> "
                                + targetId + ": target has no definition"
                        );
                    }
                }
                String primaryTargetId = string(primaryTarget, "id");
                String primaryTargetName =
                    declarationNamesById.get(primaryTargetId);
                String roleName = "DOMAIN".equals(string(primaryTarget, "kind"))
                    ? "domainSubject"
                    : "subsystemSubject";
                String subjectName = uniqueSysmlIdentifier(
                    roleName + "_" + primaryTargetId,
                    usedSysmlNames
                );
                subjectsByRequirementId.put(
                    requirementId,
                    new RequirementSubject(
                        primaryTargetId,
                        "subject " + subjectName + " : "
                            + primaryTargetName + ";"
                    )
                );
            }
            return subjectsByRequirementId;
        }

        private static boolean validateRequirementSubjectReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"REQUIREMENT".equals(string(source, "kind"))) {
                return false;
            }
            String expectedTargetKind = switch (featureName) {
                case "domainRef" -> "DOMAIN";
                case "subsystemRefs" -> "SUBSYSTEM";
                default -> null;
            };
            if (expectedTargetKind == null) {
                return false;
            }
            if (!expectedTargetKind.equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML requirement subject "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id") + ": target must be a "
                        + expectedTargetKind
                );
            }
            return true;
        }

        private static RequirementSatisfaction requirementSatisfaction(
            EObject source,
            EReference reference,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            String feature = reference.getName();
            if (!("BEHAVIOR".equals(sourceKind)
                    && ("requirementRefs".equals(feature) || "requirementRef".equals(feature)))
                && !("ENTRYPOINT".equals(sourceKind) && "requirementRef".equals(feature))) {
                return null;
            }
            if (!"REQUIREMENT".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML satisfaction "
                        + string(source, "id") + "."
                        + reference.getName() + " -> " + string(target, "id")
                        + ": target must be a requirement"
                );
            }
            return new RequirementSatisfaction(source, target);
        }

        private static RequirementConstraint requirementConstraint(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"CONSTRAINT".equals(string(source, "kind"))
                || !"requirementRef".equals(featureName)) {
                return null;
            }
            if (!"REQUIREMENT".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML requirement constraint "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a requirement"
                );
            }
            return new RequirementConstraint(source, target);
        }

        private static boolean validateVerificationEvidenceAssociation(
            EObject source,
            String featureName,
            EObject target
        ) {
            if (!"VERIFICATION_EVIDENCE".equals(string(source, "kind"))) {
                return false;
            }
            String targetKind = switch (featureName) {
                case "verificationPlanRef" -> "VERIFICATION_PLAN";
                case "testCaseRef" -> "TEST_CASE";
                default -> null;
            };
            if (targetKind == null) {
                return false;
            }
            if (!targetKind.equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML verification evidence "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be a " + targetKind
                );
            }
            return true;
        }

        private static boolean validatePerformedActionReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            String targetKind;
            if (("DOMAIN".equals(string(source, "kind"))
                    || "SUBSYSTEM".equals(string(source, "kind")))
                && "conopsRef".equals(featureName)) {
                targetKind = "CONOPS";
            } else if ("ENTRYPOINT".equals(string(source, "kind"))
                && "behaviorRef".equals(featureName)) {
                targetKind = "BEHAVIOR";
            } else if ("StateMachine".equals(source.eClass().getName())
                && "entrypointRef".equals(featureName)) {
                targetKind = "ENTRYPOINT";
            } else if (("TEST_SUITE".equals(string(source, "kind"))
                    || "TEST_CASE".equals(string(source, "kind")))
                && "entrypointRef".equals(featureName)) {
                targetKind = "ENTRYPOINT";
            } else if ("VALIDATION_SCENARIO".equals(string(source, "kind"))
                && "conopsRef".equals(featureName)) {
                targetKind = "CONOPS";
            } else {
                return false;
            }
            if (!targetKind.equals(string(target, "kind"))) {
                String article = "ENTRYPOINT".equals(targetKind) ? "an " : "a ";
                throw new IllegalStateException(
                    "Cannot render SysML performed action "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id")
                        + ": target must be " + article + targetKind
                );
            }
            return true;
        }

        private static boolean validateActionSubsystemReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            if (!"subsystemRefs".equals(featureName)
                || !("BEHAVIOR".equals(sourceKind)
                    || "ENTRYPOINT".equals(sourceKind))) {
                return false;
            }
            if (!"SUBSYSTEM".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML action subsystem "
                        + string(source, "id") + "." + featureName + " -> "
                        + string(target, "id") + ": target must be a SUBSYSTEM"
                );
            }
            return true;
        }

        private static VerificationObjective verificationObjective(
            EObject source,
            String featureName,
            EObject target
        ) {
            String sourceKind = string(source, "kind");
            if (!"requirementRef".equals(featureName)
                || !("TEST_SUITE".equals(sourceKind)
                    || "TEST_CASE".equals(sourceKind)
                    || "VERIFICATION_PLAN".equals(sourceKind)
                    || "VALIDATION_SCENARIO".equals(sourceKind))) {
                return null;
            }
            if (!"REQUIREMENT".equals(string(target, "kind"))) {
                throw new IllegalStateException(
                    "Cannot render SysML verification objective "
                        + string(source, "id") + "." + featureName
                        + " -> " + string(target, "id")
                        + ": target must be a requirement"
                );
            }
            return new VerificationObjective(target);
        }

        private static String addDerivationUsage(
            EObject entity,
            Map<String, String> declarationNamesById,
            Map<String, String> derivationUsageNamesById,
            Map<String, List<String>> derivationUsagesByActivity,
            Set<String> usedSysmlNames
        ) {
            String id = string(entity, "id");
            String existingUsageName = derivationUsageNamesById.get(id);
            if (existingUsageName != null) {
                return existingUsageName;
            }
            String kind = string(entity, "kind");
            String usageKeyword = switch (kind == null ? "" : kind) {
                case "STAKEHOLDER_NEED" -> "concern";
                case "REQUIREMENT" -> "requirement";
                default -> throw new IllegalStateException(
                    "Cannot render a derivation usage for " + kind + " " + id
                );
            };
            String definitionName = declarationNamesById.get(id);
            if (definitionName == null) {
                throw new IllegalStateException(
                    "Cannot render a derivation usage for " + id
                        + ": target has no definition"
                );
            }
            String usageName = uniqueSysmlIdentifier(
                definitionName + "_usage",
                usedSysmlNames
            );
            derivationUsageNamesById.put(id, usageName);
            derivationUsagesByActivity
                .computeIfAbsent(
                    activityId(entity),
                    ignored -> new ArrayList<>()
                )
                .add(
                    usageKeyword + " " + usageName + " : " + definitionName + ";"
                );
            return usageName;
        }

        private static String addSatisfactionActionUsage(
            EObject entity,
            Map<String, String> declarationNamesById,
            Map<String, String> usageNamesByActionId,
            Map<String, List<String>> usagesByActivity,
            Set<String> usedSysmlNames
        ) {
            String id = string(entity, "id");
            String existingUsageName = usageNamesByActionId.get(id);
            if (existingUsageName != null) {
                return existingUsageName;
            }
            String kind = string(entity, "kind");
            if (!"BEHAVIOR".equals(kind) && !"ENTRYPOINT".equals(kind)) {
                throw new IllegalStateException(
                    "Cannot render a satisfaction action usage for "
                        + kind + " " + id
                );
            }
            String definitionName = declarationNamesById.get(id);
            if (definitionName == null) {
                throw new IllegalStateException(
                    "Cannot render a satisfaction action usage for " + id
                        + ": target has no action definition"
                );
            }
            String usageName = uniqueSysmlIdentifier(
                definitionName + "_usage",
                usedSysmlNames
            );
            usageNamesByActionId.put(id, usageName);
            usagesByActivity
                .computeIfAbsent(
                    activityId(entity),
                    ignored -> new ArrayList<>()
                )
                .add("action " + usageName + " : " + definitionName + ";");
            return usageName;
        }

        private static boolean validateSysmlTypeRelationshipReference(
            EObject source,
            String featureName,
            EObject target
        ) {
            String sourceId = string(source, "id");
            String targetId = string(target, "id");
            if ("baseTypeRef".equals(featureName)) {
                if (!"DATA_TYPE".equals(string(source, "kind"))) {
                    throw new IllegalStateException(
                        "Cannot render SysML data-type base "
                            + sourceId + "." + featureName
                            + ": owner must be a DATA_TYPE"
                    );
                }
                if (!"DATA_TYPE".equals(string(target, "kind"))) {
                    throw new IllegalStateException(
                        "Cannot render SysML data-type base "
                            + sourceId + "." + featureName + " -> " + targetId
                            + ": target must be a DATA_TYPE"
                    );
                }
                return true;
            }
            if ("outputTypeRef".equals(featureName)) {
                if (!"StateMachine".equals(source.eClass().getName())) {
                    throw new IllegalStateException(
                        "Cannot render SysML state-machine output type "
                            + sourceId + "." + featureName
                            + ": owner must be a StateMachine"
                    );
                }
                if (!"DATA_TYPE".equals(string(target, "kind"))) {
                    throw new IllegalStateException(
                        "Cannot render SysML state-machine output type "
                            + sourceId + "." + featureName + " -> " + targetId
                            + ": target must be a DATA_TYPE"
                    );
                }
                return true;
            }
            return false;
        }

        private static List<EObject> referenceValues(
            EObject entity,
            EReference reference
        ) {
            Object value = entity.eGet(reference);
            if (value instanceof Iterable<?> values) {
                List<EObject> references = new ArrayList<>();
                for (Object item : values) {
                    if (item instanceof EObject target) {
                        references.add(target);
                    }
                }
                return references;
            }
            return value instanceof EObject target
                ? List.of(target)
                : List.of();
        }

        private static boolean isCurrentEntity(String status) {
            return !"deleted".equalsIgnoreCase(status)
                && !"superseded".equalsIgnoreCase(status);
        }

        private static String activityId(EObject entity) {
            String activityId = string(entity, "activityId");
            return activityId == null || activityId.isBlank()
                ? "lifecycle"
                : activityId;
        }

        private static String uniqueDefinitionName(
            String name,
            String id,
            Set<String> usedNames
        ) {
            String base = sysmlIdentifier(
                name == null || name.isBlank() ? id : name
            );
            if (usedNames.add(base)) {
                return base;
            }
            return uniqueSysmlIdentifier(base + "_" + id, usedNames);
        }

        private static String uniqueSysmlIdentifier(
            String value,
            Set<String> usedNames
        ) {
            String base = sysmlIdentifier(value);
            String candidate = base;
            int suffix = 2;
            while (!usedNames.add(candidate)) {
                candidate = base + "_" + suffix++;
            }
            return candidate;
        }

        private static String sysmlIdentityTag(String id) {
            if (id == null || id.isBlank()
                || id.contains("\n") || id.contains("\r")) {
                throw new IllegalArgumentException(
                    "Lifecycle IDs must be non-empty single-line values"
                );
            }
            String escaped = id.replace("\\", "\\\\").replace("'", "\\'");
            return "<'" + escaped + "'>";
        }

        private static void appendConstraintClause(
            EObject entity,
            StringBuilder body,
            boolean requirement
        ) {
            String expression = string(entity, "constraintExpression");
            String variables = string(entity, "constraintVariables");
            if (expression == null || expression.isBlank()) {
                if (variables != null && !variables.isBlank()) {
                    throw new IllegalStateException(
                        "Constraint variables require an expression: "
                            + string(entity, "id")
                    );
                }
                return;
            }

            String normalizedExpression = expression.trim();
            if (normalizedExpression.contains("\n")
                || normalizedExpression.contains("\r")
                || normalizedExpression.contains("{")
                || normalizedExpression.contains("}")
                || normalizedExpression.contains(";")
                || normalizedExpression.contains("//")
                || normalizedExpression.contains("/*")) {
                throw new IllegalArgumentException(
                    "Constraint must be a single SysML expression: "
                        + string(entity, "id")
                );
            }

            Set<String> variableNames = new HashSet<>();
            if (variables != null && !variables.isBlank()) {
                for (String declaration : variables.split(",", -1)) {
                    Matcher matcher =
                        CONSTRAINT_VARIABLE.matcher(declaration.trim());
                    if (!matcher.matches()) {
                        throw new IllegalArgumentException(
                            "Invalid typed constraint variable for "
                                + string(entity, "id") + ": " + declaration
                        );
                    }
                    String name = matcher.group(1);
                    if (!variableNames.add(name)) {
                        throw new IllegalArgumentException(
                            "Duplicate constraint variable for "
                                + string(entity, "id") + ": " + name
                        );
                    }
                    body.append("    attribute ")
                        .append(sysmlAttributeName(name))
                        .append(" : ")
                        .append(matcher.group(2))
                        .append(";\n");
                }
            }

            body.append(requirement
                    ? "    require constraint {\n        "
                    : "    constraint {\n        ")
                .append(normalizedExpression)
                .append("\n    }\n");
        }

        private static String sysmlAttributeType(EAttribute attribute) {
            return switch (attribute.getEAttributeType().getName()) {
                case "EString" -> "String";
                case "EInt" -> "Integer";
                case "EBoolean" -> "Boolean";
                case "EDouble", "EFloat" -> "Real";
                default -> throw new IllegalArgumentException(
                    "Unsupported lifecycle attribute type: "
                        + attribute.getEAttributeType().getName()
                );
            };
        }

        private static void appendAttribute(
            StringBuilder body,
            String name,
            String type,
            Object value
        ) {
            body.append("    attribute ")
                .append(sysmlAttributeName(name))
                .append(" : ")
                .append(type)
                .append(" = ")
                .append(sysmlAttributeValue(value))
                .append(";\n");
        }

        private static String sysmlAttributeValue(Object value) {
            if (value instanceof String text) {
                return "\"" + escapeSysmlValue(text) + "\"";
            }
            if (value instanceof Number || value instanceof Boolean) {
                return String.valueOf(value);
            }
            throw new IllegalArgumentException(
                "Unsupported lifecycle attribute value: "
                    + value.getClass().getName()
            );
        }

        private static String sysmlAttributeName(String name) {
            return switch (name) {
                    case "language" -> "implementationLanguage";
                    default -> sysmlIdentifier(name);
            };
        }

        private static String escapeSysmlValue(String value) {
            return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t");
        }

        private static void appendDocumentation(
            StringBuilder body,
            String text
        ) {
            if (text == null || text.isBlank()) {
                return;
            }
            body.append("    doc /* ")
                .append(
                    text.replace("*/", "* /")
                        .replace("\r\n", "\n")
                        .replace('\r', '\n')
                        .replace('\n', ' ')
                )
                .append(" */\n");
        }

        private static void appendStateMachineSysml(
            EObject entity,
            StringBuilder body,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            for (EObject input : list(entity, "inputs")) {
                body.append("    in attribute ")
                    .append(sysmlAttributeName(string(input, "name")))
                    .append(" : ")
                    .append(requireSysmlTypeReference(
                        string(input, "type"),
                        "state-machine input",
                        string(entity, "id")
                    ))
                    .append(";\n");
            }

            String outputType = stateMachineOutputTypeName(
                entity,
                declarationNamesById,
                currentEntitiesById
            );
            if (outputType != null) {
                body.append("    out attribute result : ")
                    .append(outputType)
                    .append(";\n");
            }

            for (EObject state : list(entity, "states")) {
                body.append("    state ")
                    .append(sysmlIdentifier(string(state, "name")))
                    .append(";\n");
            }

            String entrypointState = referenceName(entity, "entrypointState");
            if (entrypointState != null && !entrypointState.isBlank()) {
                boolean declared = false;
                for (EObject state : list(entity, "states")) {
                    if (entrypointState.equals(string(state, "name"))) {
                        declared = true;
                        break;
                    }
                }
                if (!declared) {
                    throw new IllegalStateException(
                        "State machine entrypoint state is not declared: "
                            + string(entity, "id") + " -> " + entrypointState
                    );
                }
            }

            String fallbackState = referenceName(entity, "fallbackState");
            if (fallbackState != null && !fallbackState.isBlank()) {
                String fallbackStateName = sysmlIdentifier(fallbackState);
                boolean declared = false;
                for (EObject state : list(entity, "states")) {
                    if (fallbackStateName.equals(
                        sysmlIdentifier(string(state, "name"))
                    )) {
                        declared = true;
                        break;
                    }
                }
                if (!declared) {
                    throw new IllegalStateException(
                        "State machine fallback state is not declared: "
                            + string(entity, "id") + " -> " + fallbackState
                    );
                }
                fallbackState = fallbackStateName;
            }

            if (entrypointState != null && !entrypointState.isBlank()) {
                body.append("    entry; then ")
                    .append(sysmlIdentifier(entrypointState))
                    .append(";\n");
            }

            for (EObject transition : list(entity, "transitions")) {
                body.append("    transition first ")
                    .append(
                        sysmlIdentifier(
                            referenceName(transition, "sourceState")
                        )
                    );
                String guard = string(transition, "guard");
                if (guard != null && !guard.isBlank()) {
                    body.append(" if ").append(guard);
                }
                body.append(" then ")
                    .append(
                        sysmlIdentifier(
                            referenceName(transition, "targetState")
                        )
                    )
                    .append(";\n");
            }
            if (fallbackState != null && !fallbackState.isBlank()) {
                appendStateMachineFallbackTransitions(
                    entity,
                    body,
                    fallbackState
                );
            }
        }

        private static void appendStateMachineFallbackTransitions(
            EObject entity,
            StringBuilder body,
            String fallbackState
        ) {
            Map<String, List<String>> guardsBySource = new LinkedHashMap<>();
            Set<String> unguardedSources = new HashSet<>();
            for (EObject transition : list(entity, "transitions")) {
                String source = sysmlIdentifier(
                    referenceName(transition, "sourceState")
                );
                String guard = string(transition, "guard");
                if (guard == null || guard.isBlank()) {
                    unguardedSources.add(source);
                } else if (!unguardedSources.contains(source)) {
                    guardsBySource.computeIfAbsent(
                        source,
                        ignored -> new ArrayList<>()
                    ).add(guard.trim());
                }
            }

            for (EObject state : list(entity, "states")) {
                String source = sysmlIdentifier(string(state, "name"));
                if (fallbackState.equals(source)
                    || unguardedSources.contains(source)) {
                    continue;
                }
                List<String> guards = guardsBySource.get(source);
                body.append("    transition first ")
                    .append(source);
                if (guards == null || guards.isEmpty()) {
                    body.append(" then ");
                } else {
                    String alternatives;
                    if (guards.size() == 1) {
                        alternatives = guards.get(0);
                    } else {
                        List<String> terms = new ArrayList<>();
                        for (String guard : guards) {
                            terms.add("(" + guard + ")");
                        }
                        alternatives = String.join(" or ", terms);
                    }
                    body.append(" if not (")
                        .append(alternatives)
                        .append(") then ");
                }
                body.append(fallbackState).append(";\n");
            }
        }

        private static String stateMachineOutputTypeName(
            EObject entity,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String id = string(entity, "id");
            if (id == null || id.isBlank()) {
                return null;
            }
            return CppStateMachineEmitter.stateTypeName(id);
        }

        private static String stateMachineOutputTypeDefinition(
            EObject entity,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String typeName = stateMachineOutputTypeName(
                entity,
                declarationNamesById,
                currentEntitiesById
            );
            if (typeName == null) {
                return null;
            }
            List<EObject> states = list(entity, "states");
            if (states.isEmpty()) {
                return null;
            }

            StringBuilder definition = new StringBuilder();
            definition.append("enum def ").append(typeName).append(" {\n");
            for (EObject state : states) {
                definition.append("    enum ")
                    .append(sysmlIdentifier(string(state, "name")))
                    .append(";\n");
            }
            return definition.append("}").toString();
        }

        private static String dataTypeBaseType(
            EObject entity,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String baseType = string(entity, "baseType");
            EObject baseTypeRef = reference(entity, "baseTypeRef");
            if (baseType != null && !baseType.isBlank()
                && baseTypeRef != null) {
                throw new IllegalStateException(
                    "Data type " + string(entity, "id")
                        + " cannot set both baseType and baseTypeRef"
                );
            }
            if (baseTypeRef != null) {
                return referencedDataTypeName(
                    entity,
                    "baseTypeRef",
                    baseTypeRef,
                    declarationNamesById,
                    currentEntitiesById
                );
            }
            return baseType == null || baseType.isBlank()
                ? null
                : requireSysmlTypeReference(
                    baseType,
                    "data-type base type",
                    string(entity, "id")
                );
        }

        private static String referencedDataTypeName(
            EObject source,
            String referenceName,
            EObject target,
            Map<String, String> declarationNamesById,
            Map<String, EObject> currentEntitiesById
        ) {
            String targetId = string(target, "id");
            String typeName = declarationNamesById.get(targetId);
            if (!"DATA_TYPE".equals(string(target, "kind"))
                || targetId == null
                || currentEntitiesById.get(targetId) != target
                || typeName == null
                || !isCurrentEntity(string(target, "status"))) {
                throw new IllegalStateException(
                    "Cannot render SysML type reference "
                        + string(source, "id") + "." + referenceName
                        + " -> " + targetId
                        + ": target must be an active data type"
                );
            }
            return typeName;
        }

        private static String requireSysmlTypeReference(
            String typeName,
            String feature,
            String entityId
        ) {
            String normalized = typeName == null ? "" : typeName.trim();
            if (!SYSML_TYPE_REFERENCE.matcher(normalized).matches()) {
                throw new IllegalArgumentException(
                    "Invalid SysML type for lifecycle element "
                        + entityId + "." + feature + ": " + typeName
                );
            }
            return normalized;
        }

        private static String sysmlKeyword(EObject entity, String kind) {
            if ("StateMachine".equals(entity.eClass().getName())) {
                return "state def";
            }
            if (kind == null || kind.isBlank()) {
                throw new IllegalArgumentException(
                    "Cannot map lifecycle element " + string(entity, "id")
                        + " to SysML: kind is missing"
                );
            }
            return switch (kind) {
                case "STAKEHOLDER_NEED", "CONCERN",
                     "CHANGE_REQUEST" -> "concern def";
                case "CONOPS", "BEHAVIOR", "CPP_IMPLEMENTATION" ->
                    "action def";
                case "REQUIREMENT" -> "requirement def";
                case "CONSTRAINT" -> "constraint def";
                case "INTERFACE" -> "interface def";
                case "PORT" -> "port def";
                case "CONNECTION" -> "connection def";
                case "DATA_TYPE" -> "attribute def";
                case "DOMAIN", "SUBSYSTEM", "COMPONENT", "MODULE",
                     "BUILD_TARGET" -> "part def";
                case "ALLOCATION" -> "allocation def";
                case "TEST_SUITE", "TEST_CASE",
                     "VERIFICATION_PLAN", "VALIDATION_SCENARIO" ->
                    "verification def";
                case "VERIFICATION_EVIDENCE",
                     "DEPLOYMENT", "BASELINE", "RELEASE" -> "metadata def";
                default -> throw new IllegalArgumentException(
                    "No explicit SysML definition mapping for lifecycle kind "
                        + kind + " (id " + string(entity, "id") + ")"
                );
            };
        }

        private static boolean isActionDefinitionKind(String kind) {
            return switch (kind == null ? "" : kind) {
                case "CONOPS", "BEHAVIOR", "ENTRYPOINT",
                     "CPP_IMPLEMENTATION" -> true;
                default -> false;
            };
        }

        private static boolean isVerificationDefinitionKind(String kind) {
            return switch (kind == null ? "" : kind) {
                case "TEST_SUITE", "TEST_CASE", "VERIFICATION_PLAN",
                     "VALIDATION_SCENARIO" -> true;
                default -> false;
            };
        }

        private static void appendVerificationContent(
            EObject entity,
            String kind,
            String subjectType,
            String requirementType,
            StringBuilder body
        ) {
            if (isVerificationDefinitionKind(kind)) {
                String expected = string(entity, "expected");
                if (expected != null && !expected.isBlank()) {
                    appendAttribute(
                        body,
                        "expectedOutcome",
                        "String",
                        expected
                    );
                }
                if (subjectType != null) {
                    body.append("    subject underTest : ")
                        .append(subjectType)
                        .append(";\n");
                }
            }

            if (requirementType != null) {
                body.append("    objective {\n")
                    .append("        verify requirement : ")
                    .append(requirementType)
                    .append(";\n")
                    .append("    }\n");
            }

            if (!"VERIFICATION_EVIDENCE".equals(kind)) {
                return;
            }
            String result = string(entity, "result");
            if (result == null || result.isBlank()) {
                return;
            }
            String verdict = result.trim().toLowerCase(Locale.ROOT);
            if (!List.of("pass", "fail", "inconclusive", "error")
                .contains(verdict)) {
                throw new IllegalArgumentException(
                    "Invalid verification verdict for lifecycle element "
                        + string(entity, "id") + ": " + result
                        + " (expected pass, fail, inconclusive, or error)"
                );
            }
            body.append("    attribute verdict : ")
                .append("VerificationCases::VerdictKind = ")
                .append("VerificationCases::VerdictKind::")
                .append(verdict)
                .append(";\n");
        }

        private record ActionParameter(
            String direction,
            String name,
            String type
        ) {
        }

        private static void appendActionSignature(
            EObject entity,
            StringBuilder body
        ) {
            String signature = string(entity, "signature");
            if (signature == null || signature.isBlank()) {
                return;
            }
            Matcher signatureMatcher =
                ACTION_SIGNATURE.matcher(signature.trim());
            if (!signatureMatcher.matches()) {
                throw invalidActionSignature(
                    entity,
                    signature,
                    "expected functionName(parameters) with an optional return type"
                );
            }

            List<ActionParameter> parameters = new ArrayList<>();
            Set<String> parameterNames = new HashSet<>();
            String parameterList = signatureMatcher.group(1).trim();
            if (!parameterList.isEmpty()) {
                for (String declaration : parameterList.split(",", -1)) {
                    Matcher parameterMatcher =
                        ACTION_PARAMETER.matcher(declaration.trim());
                    if (!parameterMatcher.matches()) {
                        throw invalidActionSignature(
                            entity,
                            signature,
                            "invalid parameter declaration: " + declaration
                        );
                    }
                    String direction = parameterMatcher.group(1);
                    direction = direction == null ? "in" : direction;
                    String name = parameterMatcher.group(2);
                    String type = parameterMatcher.group(3);
                    if ("void".equalsIgnoreCase(type)) {
                        throw invalidActionSignature(
                            entity,
                            signature,
                            "parameter " + name + " cannot have type void"
                        );
                    }
                    if (!parameterNames.add(name)) {
                        throw invalidActionSignature(
                            entity,
                            signature,
                            "duplicate parameter name: " + name
                        );
                    }
                    parameters.add(new ActionParameter(direction, name, type));
                }
            }

            String returnType = signatureMatcher.group(2);
            if (returnType != null && !"void".equalsIgnoreCase(returnType)) {
                boolean hasOutputParameter = parameters.stream()
                    .anyMatch(parameter ->
                        !"in".equals(parameter.direction())
                    );
                if (hasOutputParameter) {
                    throw invalidActionSignature(
                        entity,
                        signature,
                        "use either a return type or out parameters, not both"
                    );
                }
                if (!parameterNames.add("result")) {
                    throw invalidActionSignature(
                        entity,
                        signature,
                        "return value conflicts with parameter name result"
                    );
                }
                parameters.add(new ActionParameter("out", "result", returnType));
            }

            for (ActionParameter parameter : parameters) {
                body.append("    ")
                    .append(parameter.direction())
                    .append(" attribute ")
                    .append(parameter.name())
                    .append(" : ")
                    .append(parameter.type())
                    .append(";\n");
            }
        }

        private static IllegalArgumentException invalidActionSignature(
            EObject entity,
            String signature,
            String detail
        ) {
            return new IllegalArgumentException(
                "Invalid action signature for lifecycle element "
                    + string(entity, "id") + ": " + detail
                    + " ('" + signature + "')"
            );
        }

        private static List<String> sysmlTypeReferences(EObject entity) {
            List<String> types = new ArrayList<>();
            String kind = string(entity, "kind");
            if ("DATA_TYPE".equals(kind)) {
                addTypeReference(types, string(entity, "baseType"));
            }

            if (isActionDefinitionKind(kind)
                && !"StateMachine".equals(entity.eClass().getName())) {
                String signature = string(entity, "signature");
                if (signature != null && !signature.isBlank()) {
                    Matcher signatureMatcher =
                        ACTION_SIGNATURE.matcher(signature.trim());
                    if (signatureMatcher.matches()) {
                        String parameters = signatureMatcher.group(1).trim();
                        if (!parameters.isEmpty()) {
                            for (String declaration
                                : parameters.split(",", -1)) {
                                Matcher parameterMatcher =
                                    ACTION_PARAMETER.matcher(
                                        declaration.trim()
                                    );
                                if (parameterMatcher.matches()) {
                                    addTypeReference(
                                        types,
                                        parameterMatcher.group(3)
                                    );
                                }
                            }
                        }
                        String returnType = signatureMatcher.group(2);
                        if (returnType != null
                            && !"void".equalsIgnoreCase(returnType)) {
                            addTypeReference(types, returnType);
                        }
                    }
                }
            }

            if ("StateMachine".equals(entity.eClass().getName())) {
                for (EObject input : list(entity, "inputs")) {
                    addTypeReference(types, string(input, "type"));
                }
            }

            if ("REQUIREMENT".equals(kind) || "CONSTRAINT".equals(kind)) {
                String variables = string(entity, "constraintVariables");
                if (variables != null && !variables.isBlank()) {
                    for (String declaration : variables.split(",", -1)) {
                        Matcher matcher =
                            CONSTRAINT_VARIABLE.matcher(declaration.trim());
                        if (matcher.matches()) {
                            addTypeReference(types, matcher.group(2));
                        }
                    }
                }
            }
            return types;
        }

        private static void addTypeReference(
            List<String> types,
            String typeName
        ) {
            if (typeName != null && !typeName.isBlank()) {
                types.add(typeName.trim());
            }
        }

        private static boolean isPartDefinitionKind(String kind) {
            return switch (kind == null ? "" : kind) {
                case "DOMAIN", "SUBSYSTEM", "COMPONENT", "MODULE",
                     "BUILD_TARGET" -> true;
                default -> false;
            };
        }

        private static String lifecycleRole(String kind) {
            return switch (kind == null ? "" : kind) {
                case "CONCERN" -> "Concern";
                case "STAKEHOLDER_NEED" -> "StakeholderNeed";
                case "CHANGE_REQUEST" -> "ChangeRequest";
                default -> null;
            };
        }

        private static String sysmlActivityName(String activityId) {
            StringBuilder name = new StringBuilder("Lifecycle ");
            boolean capitalize = true;
            for (int index = 0; index < activityId.length(); index++) {
                char character = activityId.charAt(index);
                if (character == '-' || character == '_') {
                    name.append(' ');
                    capitalize = true;
                } else {
                    name.append(
                        capitalize
                            ? Character.toUpperCase(character)
                            : character
                    );
                    capitalize = false;
                }
            }
            return name.toString();
        }

        private static String renderSysmlPackage(
            String packageName,
            String body
        ) {
            String template =
                readTemplate(
                    "/templates/sysml/package.sysml.template"
                );
            return template
                .replace("{PACKAGE_NAME}", escapeSysmlString(packageName))
                .replace("{BODY}", indent(body, 4));
        }

        private static String readTemplate(String resourceName) {
            try (java.io.InputStream input =
                     ReferenceArtifactGenerator.class
                         .getResourceAsStream(resourceName)) {
                if (input == null) {
                    throw new IllegalStateException(
                        "Template not found: " + resourceName
                    );
                }
                return new String(
                    input.readAllBytes(),
                    StandardCharsets.UTF_8
                );
            } catch (IOException exception) {
                throw new IllegalStateException(
                    "Unable to read template " + resourceName,
                    exception
                );
            }
        }

        private static String escapeSysmlString(String value) {
            return value == null
                ? ""
                : value.replace("\\", "\\\\")
                    .replace("'", "\\'")
                    .replace("\"", "\\\"");
        }

        private static String sysmlIdentifier(String value) {
            String result =
                value == null
                    ? "LifecycleEntity"
                    : value.replaceAll("[^A-Za-z0-9_]", "_");
            if (result.isBlank()) {
                return "LifecycleEntity";
            }
            if (Character.isDigit(result.charAt(0))) {
                result = "_" + result;
            }
            return result;
        }

        private static String indent(String value, int spaces) {
            if (value == null || value.isEmpty()) {
                return "";
            }
            String prefix = " ".repeat(spaces);
            String[] lines = value.strip().split("\n", -1);
            StringBuilder indented = new StringBuilder();
            for (int index = 0; index < lines.length; index++) {
                if (index > 0) {
                    indented.append('\n');
                }
                if (!lines[index].isBlank()) {
                    indented.append(prefix);
                }
                indented.append(lines[index]);
            }
            return indented.toString();
        }

        private static String safeFileName(String value) {
            StringBuilder result = new StringBuilder();
            for (char character : value.toCharArray()) {
                result.append(
                    Character.isLetterOrDigit(character)
                        || character == '-'
                        ? character
                        : '_'
                );
            }
            return result.toString();
        }
    }
}
