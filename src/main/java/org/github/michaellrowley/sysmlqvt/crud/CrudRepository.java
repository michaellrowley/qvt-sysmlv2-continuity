package org.github.michaellrowley.sysmlqvt.crud;

import org.github.michaellrowley.sysmlqvt.qvt.CrudQvtEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CrudRepository {
    private final Path root;
    private final Map<String, CrudEntity> entities = new LinkedHashMap<>();
    private final Map<String, CrudTraceLink> traces = new LinkedHashMap<>();
    private final LifecycleActivityCatalog catalog =
        new LifecycleActivityCatalog();
    private final CrudQvtEngine qvtEngine =
        new CrudQvtEngine();

    public CrudRepository(Path root) {
        this.root = root;
        loadIndex();
        loadTraceIndex();
    }

    public LifecycleActivityCatalog catalog() {
        return catalog;
    }

    public CrudEntity resolveRef(
        String ref,
        EntityKind expectedKind
    ) {
        return resolveEntityRef(ref, expectedKind);
    }

    public List<CrudTraceLink> activeTraces() {
        List<CrudTraceLink> result = new ArrayList<>();
        for (CrudTraceLink trace : traces.values()) {
            if ("active".equalsIgnoreCase(trace.status())) {
                result.add(trace);
            }
        }
        return result;
    }

    public List<String> validateTraceClosure() {
        List<String> diagnostics = new ArrayList<>();

        for (CrudEntity entity : entities.values()) {
            if (entity.deleted()) {
                continue;
            }
            Object prerequisiteRefs =
                entity.properties().get("prerequisiteRefs");
            if (prerequisiteRefs instanceof Iterable<?> iterable) {
                for (Object ref : iterable) {
                    String refText = String.valueOf(ref);
                    CrudEntity prerequisite = entityById(refText);
                    if (prerequisite == null) {
                        diagnostics.add(
                            "Entity " + entity.ref() +
                                " depends on missing or deleted prerequisite " +
                                refText
                        );
                    }
                }
            }
        }

        for (CrudTraceLink trace : activeTraces()) {
            CrudEntity source = entityById(trace.sourceRef());
            CrudEntity target = entityById(trace.targetRef());
            if (source == null) {
                diagnostics.add(
                    "Trace " + trace.id() +
                        " has missing source " + trace.sourceRef()
                );
            }
            if (target == null) {
                diagnostics.add(
                    "Trace " + trace.id() +
                        " has missing target " + trace.targetRef()
                );
            }
        }

        Set<String> visiting = new java.util.LinkedHashSet<>();
        Set<String> visited = new java.util.LinkedHashSet<>();
        for (CrudEntity entity : entities.values()) {
            if (!entity.deleted()
                && hasTraceCycle(entity.ref(), visiting, visited)) {
                diagnostics.add(
                    "Trace cycle detected involving " + entity.ref()
                );
            }
        }
        return diagnostics;
    }

    private boolean hasTraceCycle(
        String ref,
        Set<String> visiting,
        Set<String> visited
    ) {
        if (visited.contains(ref)) {
            return false;
        }
        if (!visiting.add(ref)) {
            return true;
        }
        for (CrudTraceLink trace : activeTraces()) {
            if (trace.sourceRef().startsWith(
                ref.substring(0, ref.contains("@")
                    ? ref.lastIndexOf('@')
                    : ref.length())
                + "@"
            ) || trace.sourceRef().equals(ref)) {
                if (hasTraceCycle(trace.targetRef(), visiting, visited)) {
                    return true;
                }
            }
        }
        visiting.remove(ref);
        visited.add(ref);
        return false;
    }

    public CrudResult execute(CrudRequest request) {
        return execute(request, false);
    }

    public CrudResult execute(CrudRequest request, boolean dryRun) {
        catalog.request(request.activityId());

        EntityKind resultingKind = request.kind();
        String resultingParentId = request.parentId();
        Map<String, Object> resultingProperties =
            new LinkedHashMap<>(request.properties());

        if (request.operator() == CrudOperator.UPDATE) {
            CrudEntity existing = entities.get(request.id());
            if (existing != null) {
                resultingKind = resultingKind == null
                    ? existing.kind()
                    : resultingKind;
                resultingParentId = resultingParentId == null
                    ? existing.parentId()
                    : resultingParentId;
                resultingProperties =
                    new LinkedHashMap<>(existing.properties());
                resultingProperties.putAll(request.properties());
            }
        }

        if (resultingKind != null) {
            List<TypedRef> refs =
                prerequisiteRefs(resultingKind, resultingProperties);
            resultingProperties.put(
                "prerequisiteRefs",
                refs.stream().map(TypedRef::ref).toList()
            );
        }

        CrudRequest qvtRequest = new CrudRequest(
            request.operator(),
            request.activityId(),
            resultingKind,
            request.id(),
            resultingParentId,
            request.name(),
            resultingProperties,
            request.includeDeleted()
        );

        CrudQvtEngine.Result qvt =
            qvtEngine.execute(
                new ArrayList<>(entities.values()),
                new ArrayList<>(traces.values()),
                qvtRequest
            );
        if (!qvt.successful()) {
            return CrudResult.failure(
                request.operator(),
                qvt.diagnostic()
            );
        }

        if (request.operator() == CrudOperator.CREATE) {
            if (entities.containsKey(request.id())) {
                return CrudResult.failure(
                    request.operator(),
                    "Entity already exists: " + request.id()
                );
            }
            String prerequisiteError =
                validatePrerequisites(
                    resultingKind,
                    resultingProperties
                );
            if (prerequisiteError != null) {
                return CrudResult.failure(
                    request.operator(),
                    prerequisiteError
                );
            }
            String parentError =
                validateParent(resultingKind, resultingParentId);
            if (parentError != null) {
                return CrudResult.failure(
                    request.operator(),
                    parentError
                );
            }
        }

        if (request.operator() == CrudOperator.UPDATE) {
            CrudEntity existing = entities.get(request.id());
            if (existing == null) {
                return CrudResult.failure(
                    request.operator(),
                    "Unknown active entity: " + request.id()
                );
            }
            if (request.kind() != null
                && request.kind() != existing.kind()) {
                return CrudResult.failure(
                    request.operator(),
                    "Cannot change kind of " + existing.ref() +
                        " from " + existing.kind() +
                        " to " + request.kind()
                );
            }
            String prerequisiteError =
                validatePrerequisites(
                    resultingKind,
                    resultingProperties
                );
            if (prerequisiteError != null) {
                return CrudResult.failure(
                    request.operator(),
                    prerequisiteError
                );
            }
            String parentError =
                validateParent(resultingKind, resultingParentId);
            if (parentError != null) {
                return CrudResult.failure(
                    request.operator(),
                    parentError
                );
            }
        }

        if (request.operator() == CrudOperator.DELETE) {
            CrudEntity existing = entities.get(request.id());
            if (existing == null
                || existing.deleted()) {
                return CrudResult.failure(
                    request.operator(),
                    "Unknown active entity: " + request.id()
                );
            }
            List<CrudTraceLink> descendants =
                activeTracesFromEntity(existing);
            if (!descendants.isEmpty()) {
                return CrudResult.failure(
                    request.operator(),
                    "Cannot delete " + existing.ref() +
                        ": " + descendants.size() +
                        " active downstream trace(s) depend on it"
                );
            }
        }

        if (request.operator() == CrudOperator.REQUEST) {
            if (request.id() != null && !request.id().isBlank()) {
                CrudEntity entity = entities.get(request.id());
                if (entity == null
                    || (!request.includeDeleted() && entity.deleted())) {
                    return CrudResult.failure(
                        request.operator(),
                        "Unknown entity: " + request.id()
                    );
                }
                return CrudResult.single(
                    request.operator(),
                    entity,
                    List.of(),
                    "Requested " + entity.ref()
                );
            }

            List<CrudEntity> result = new ArrayList<>();
            for (String id : qvt.resultEntityIds()) {
                CrudEntity entity = entities.get(id);
                if (entity != null
                    && (request.includeDeleted() || !entity.deleted())) {
                    result.add(entity);
                }
            }
            if (result.isEmpty()) {
                for (CrudEntity entity : entities.values()) {
                    if (request.kind() != null
                        && entity.kind() != request.kind()) {
                        continue;
                    }
                    if (!request.activityId().equals(entity.activityId())) {
                        continue;
                    }
                    if (!request.includeDeleted()
                        && entity.deleted()) {
                        continue;
                    }
                    result.add(entity);
                }
            }
            result.sort(
                Comparator
                    .comparing(CrudEntity::activityId)
                    .thenComparing(
                        CrudEntity::kind,
                        (left, right) ->
                            left.name().compareTo(right.name())
                    )
                    .thenComparing(CrudEntity::id)
            );
            return CrudResult.multiple(
                request.operator(),
                List.copyOf(result),
                "Requested " + result.size() + " entities"
            );
        }

        if (request.operator() == CrudOperator.CREATE) {
            String now = Instant.now().toString();
            List<TypedRef> refs =
                prerequisiteRefs(resultingKind, resultingProperties);
            resultingProperties.put(
                "prerequisiteRefs",
                refs.stream().map(TypedRef::ref).toList()
            );
            if (resultingParentId != null
                && !resultingParentId.isBlank()) {
                CrudEntity parent = entityById(resultingParentId);
                if (parent != null) {
                    resultingProperties.put(
                        "parentRef",
                        parent.ref()
                    );
                }
            }
            CrudEntity entity = new CrudEntity(
                request.id(),
                resultingKind,
                request.activityId(),
                resultingParentId,
                request.name(),
                "active",
                qvt.resultRevision(),
                now,
                now,
                resultingProperties
            );
            entities.put(entity.id(), entity);
            addCreatePrerequisiteTraces(entity, refs);
            if (dryRun) {
                return CrudResult.single(
                    request.operator(),
                    entity,
                    List.of(),
                    "Dry run created " + entity.kind() +
                        " " + entity.ref()
                );
            }
            List<String> outputPaths =
                writeEntityAndCppUnit(entity);
            saveIndex();
            saveTraceIndex();
            return CrudResult.single(
                request.operator(),
                entity,
                outputPaths,
                "Created " + entity.kind() + " " + entity.ref()
            );
        }

        if (request.operator() == CrudOperator.UPDATE) {
            CrudEntity existing = entities.get(request.id());
            if (existing == null) {
                return CrudResult.failure(
                    request.operator(),
                    "Unknown entity: " + request.id()
                );
            }
            Map<String, Object> properties =
                new LinkedHashMap<>(existing.properties());
            properties.putAll(request.properties());
            List<TypedRef> refs =
                prerequisiteRefs(resultingKind, properties);
            properties.put(
                "prerequisiteRefs",
                refs.stream().map(TypedRef::ref).toList()
            );
            if (resultingParentId != null
                && !resultingParentId.isBlank()) {
                CrudEntity parent = entityById(resultingParentId);
                if (parent != null) {
                    properties.put("parentRef", parent.ref());
                }
            }
            String now = Instant.now().toString();
            CrudEntity updated = new CrudEntity(
                existing.id(),
                resultingKind,
                request.activityId(),
                resultingParentId,
                request.name() == null
                    ? existing.name()
                    : request.name(),
                "active",
                existing.revision() + 1,
                existing.createdAt(),
                now,
                properties
            );
            entities.put(updated.id(), updated);
            supersedeTraces(existing.ref(), updated.ref());
            addCreatePrerequisiteTraces(updated, refs);
            if (dryRun) {
                return CrudResult.single(
                    request.operator(),
                    updated,
                    List.of(),
                    "Dry run updated " + updated.ref()
                );
            }
            List<String> outputPaths =
                writeEntityAndCppUnit(updated);
            saveIndex();
            saveTraceIndex();
            return CrudResult.single(
                request.operator(),
                updated,
                outputPaths,
                "Updated " + updated.ref()
            );
        }

        if (request.operator() == CrudOperator.DELETE) {
            CrudEntity existing = entities.get(request.id());
            if (existing == null) {
                return CrudResult.failure(
                    request.operator(),
                    "Unknown entity: " + request.id()
                );
            }
            deactivateTracesFromOrTo(existing);
            CrudEntity deleted = new CrudEntity(
                existing.id(),
                existing.kind(),
                existing.activityId(),
                existing.parentId(),
                existing.name(),
                "deleted",
                existing.revision() + 1,
                existing.createdAt(),
                Instant.now().toString(),
                existing.properties()
            );
            entities.put(deleted.id(), deleted);
            if (dryRun) {
                return CrudResult.single(
                    request.operator(),
                    deleted,
                    List.of(),
                    "Dry run deleted " + deleted.ref()
                );
            }
            List<String> outputPaths =
                writeEntityAndCppUnit(deleted);
            saveIndex();
            saveTraceIndex();
            return CrudResult.single(
                request.operator(),
                deleted,
                outputPaths,
                "Deleted " + deleted.ref()
            );
        }

        return CrudResult.failure(
            request.operator(),
            "Unsupported CRUD operator"
        );
    }

    private String validatePrerequisites(
        EntityKind kind,
        Map<String, Object> properties
    ) {
        if (kind == null) {
            return "Create/update requires an entity kind.";
        }
        switch (kind) {
            case STAKEHOLDER_NEED -> {
                if (!hasPrerequisite(properties, "concern",
                    EntityKind.CONCERN)) {
                    return "Stakeholder need requires an active concern.";
                }
            }
            case CONOPS -> {
                if (!hasPrerequisite(properties, "stakeholder_need",
                    EntityKind.STAKEHOLDER_NEED)
                    && !hasPrerequisite(properties, "stakeholder_needs",
                    EntityKind.STAKEHOLDER_NEED)) {
                    return "CONOPS requires at least one stakeholder need.";
                }
            }
            case DOMAIN -> {
                if (!hasPrerequisite(properties, "conops",
                    EntityKind.CONOPS)) {
                    return "System domain requires a CONOPS.";
                }
            }
            case SUBSYSTEM -> {
                if (!hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)) {
                    return "Subsystem requires an active system domain.";
                }
            }
            case COMPONENT, MODULE -> {
                if (!hasPrerequisite(properties, "subsystem",
                    EntityKind.SUBSYSTEM)
                    && !hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)) {
                    return kind + " requires an active subsystem or domain.";
                }
            }
            case REQUIREMENT -> {
                if (!hasPrerequisite(properties, "conops",
                    EntityKind.CONOPS)
                    && !hasPrerequisite(properties, "stakeholder_needs",
                    EntityKind.STAKEHOLDER_NEED)) {
                    return "Requirement requires stakeholder lineage or a CONOPS.";
                }
                if (!hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)
                    && !hasPrerequisite(properties, "subsystem",
                    EntityKind.SUBSYSTEM)) {
                    return "Requirement requires an active domain or subsystem.";
                }
            }
            case CONSTRAINT -> {
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)) {
                    return "Constraint requires an active requirement.";
                }
            }
            case INTERFACE, PORT -> {
                if (!hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)
                    && !hasPrerequisite(properties, "subsystem",
                    EntityKind.SUBSYSTEM)) {
                    return kind + " requires an active domain or subsystem.";
                }
            }
            case BEHAVIOR -> {
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)) {
                    return "Behavior requires an active requirement.";
                }
                if (!hasPrerequisite(properties, "subsystem",
                    EntityKind.SUBSYSTEM)
                    && !hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)) {
                    return "Behavior requires an active subsystem or domain.";
                }
            }
            case ENTRYPOINT -> {
                if (!hasPrerequisite(properties, "behavior",
                    EntityKind.BEHAVIOR)) {
                    return "Entrypoint requires an active behavior.";
                }
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)) {
                    return "Entrypoint requires an active requirement.";
                }
            }
            case DATA_TYPE -> {
                if (!hasPrerequisite(properties, "domain",
                    EntityKind.DOMAIN)
                    && !hasPrerequisite(properties, "subsystem",
                    EntityKind.SUBSYSTEM)) {
                    return "Data type requires an active domain or subsystem.";
                }
            }
            case CPP_IMPLEMENTATION -> {
                if (!hasPrerequisite(properties, "entrypoint",
                    EntityKind.ENTRYPOINT)) {
                    return "C++ implementation requires an active entrypoint.";
                }
            }
            case BUILD_TARGET -> {
                if (!hasPrerequisite(properties, "cpp_implementation",
                    EntityKind.CPP_IMPLEMENTATION)
                    && !hasPrerequisite(properties, "cppImplementation",
                    EntityKind.CPP_IMPLEMENTATION)) {
                    return "Build target requires an active C++ implementation.";
                }
            }
            case TEST_SUITE, TEST_CASE -> {
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)) {
                    return kind + " requires an active requirement.";
                }
                if (!hasPrerequisite(properties, "entrypoint",
                    EntityKind.ENTRYPOINT)
                    && !hasPrerequisite(properties, "cpp_implementation",
                    EntityKind.CPP_IMPLEMENTATION)
                    && !hasPrerequisite(properties, "behavior",
                    EntityKind.BEHAVIOR)) {
                    return kind +
                        " requires an implementation, entrypoint, or behavior.";
                }
            }
            case VERIFICATION_PLAN -> {
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)) {
                    return "Verification plan requires an active requirement.";
                }
            }
            case VERIFICATION_EVIDENCE -> {
                if (!hasPrerequisite(properties, "verification_plan",
                    EntityKind.VERIFICATION_PLAN)
                    && !hasPrerequisite(properties, "verificationPlan",
                    EntityKind.VERIFICATION_PLAN)) {
                    return "Verification evidence requires an active verification plan.";
                }
            }
            case VALIDATION_SCENARIO -> {
                if (!hasPrerequisite(properties, "conops",
                    EntityKind.CONOPS)) {
                    return "Validation scenario requires an active CONOPS.";
                }
            }
            case ALLOCATION -> {
                if (!hasPrerequisite(properties, "behavior",
                    EntityKind.BEHAVIOR)
                    && !hasPrerequisite(properties, "entrypoint",
                    EntityKind.ENTRYPOINT)
                    && !hasPrerequisite(properties, "cpp_implementation",
                    EntityKind.CPP_IMPLEMENTATION)) {
                    return "Allocation requires behavior, entrypoint, or C++ implementation.";
                }
            }
            case DEPLOYMENT -> {
                if (!hasPrerequisite(properties, "build_target",
                    EntityKind.BUILD_TARGET)
                    && !hasPrerequisite(properties, "buildTarget",
                    EntityKind.BUILD_TARGET)) {
                    return "Deployment requires an active build target.";
                }
            }
            case BASELINE -> {
                if (!hasPrerequisite(properties, "conops", EntityKind.CONOPS)
                    && !hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)
                    && !hasPrerequisite(properties, "release",
                    EntityKind.RELEASE)) {
                    return "Baseline requires CONOPS, requirement, or release lineage.";
                }
            }
            case RELEASE -> {
                if (!hasPrerequisite(properties, "build_target",
                    EntityKind.BUILD_TARGET)
                    && !hasPrerequisite(properties, "buildTarget",
                    EntityKind.BUILD_TARGET)) {
                    return "Release requires an active build target.";
                }
            }
            case CHANGE_REQUEST -> {
                if (!hasPrerequisite(properties, "requirement",
                    EntityKind.REQUIREMENT)
                    && !hasPrerequisite(properties, "conops",
                    EntityKind.CONOPS)
                    && !hasPrerequisite(properties, "baseline",
                    EntityKind.BASELINE)) {
                    return "Change request requires requirement, CONOPS, or baseline lineage.";
                }
            }
            case CONCERN -> { }
        }
        return null;
    }

    private boolean hasPrerequisite(
        Map<String, Object> properties,
        String key,
        EntityKind expectedKind
    ) {
        Object value = properties.get(key);
        if (value == null) {
            return false;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (resolveEntityRef(item, expectedKind) != null) {
                    return true;
                }
            }
            return false;
        }
        return resolveEntityRef(value, expectedKind) != null;
    }

    private String validateParent(
        EntityKind kind,
        String parentId
    ) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        CrudEntity parent = entityById(parentId);
        if (parent == null) {
            return "Parent entity not found: " + parentId;
        }
        if (parent.deleted()) {
            return "Parent entity is deleted: " + parent.ref();
        }
        boolean allowed = switch (kind) {
            case STAKEHOLDER_NEED ->
                parent.kind() == EntityKind.CONCERN;
            case CONOPS ->
                parent.kind() == EntityKind.STAKEHOLDER_NEED;
            case CONCERN -> true;
            case SUBSYSTEM, COMPONENT, MODULE ->
                parent.kind() == EntityKind.DOMAIN
                    || parent.kind() == EntityKind.SUBSYSTEM;
            case REQUIREMENT, CONSTRAINT ->
                parent.kind() == EntityKind.SUBSYSTEM
                    || parent.kind() == EntityKind.DOMAIN
                    || parent.kind() == EntityKind.REQUIREMENT;
            case BEHAVIOR, ENTRYPOINT ->
                parent.kind() == EntityKind.SUBSYSTEM
                    || parent.kind() == EntityKind.COMPONENT
                    || parent.kind() == EntityKind.BEHAVIOR;
            case CPP_IMPLEMENTATION ->
                parent.kind() == EntityKind.ENTRYPOINT;
            case BUILD_TARGET ->
                parent.kind() == EntityKind.CPP_IMPLEMENTATION;
            case TEST_SUITE, TEST_CASE ->
                parent.kind() == EntityKind.REQUIREMENT
                    || parent.kind() == EntityKind.SUBSYSTEM;
            case VERIFICATION_PLAN ->
                parent.kind() == EntityKind.REQUIREMENT;
            case VERIFICATION_EVIDENCE ->
                parent.kind() == EntityKind.VERIFICATION_PLAN
                    || parent.kind() == EntityKind.TEST_CASE;
            case VALIDATION_SCENARIO ->
                parent.kind() == EntityKind.CONOPS;
            case ALLOCATION ->
                parent.kind() == EntityKind.BEHAVIOR
                    || parent.kind() == EntityKind.ENTRYPOINT
                    || parent.kind() == EntityKind.COMPONENT;
            case DEPLOYMENT ->
                parent.kind() == EntityKind.BUILD_TARGET
                    || parent.kind() == EntityKind.SUBSYSTEM;
            case BASELINE ->
                parent.kind() == EntityKind.RELEASE
                    || parent.kind() == EntityKind.CONOPS
                    || parent.kind() == EntityKind.REQUIREMENT;
            case RELEASE ->
                parent.kind() == EntityKind.BUILD_TARGET;
            case CHANGE_REQUEST ->
                parent.kind() == EntityKind.REQUIREMENT
                    || parent.kind() == EntityKind.CONOPS
                    || parent.kind() == EntityKind.BASELINE;
            case DATA_TYPE, INTERFACE, PORT, DOMAIN -> true;
            default -> false;
        };
        if (!allowed) {
            return "Invalid parent kind " + parent.kind() +
                " for " + kind;
        }
        return null;
    }

    private List<String> writeEntityAndCppUnit(CrudEntity entity) {
        List<String> outputs = new ArrayList<>();
        try {
            Path activityDirectory = root.resolve(
                entity.activityId()
            ).resolve(
                entity.kind().name().toLowerCase()
            );
            Files.createDirectories(activityDirectory);

            Path sysml = activityDirectory.resolve(
                safeFileName(entity.id()) + ".sysml"
            );
            Files.writeString(
                sysml,
                entitySysml(entity),
                StandardCharsets.UTF_8
            );
            outputs.add(sysml.toString());

            if (entity.kind() == EntityKind.CPP_IMPLEMENTATION
                || entity.kind() == EntityKind.ENTRYPOINT) {
                Path header = activityDirectory.resolve(
                    safeFileName(entity.id()) + ".hpp"
                );
                Path source = activityDirectory.resolve(
                    safeFileName(entity.id()) + ".cpp"
                );
                Files.writeString(
                    header,
                    cppHeader(entity),
                    StandardCharsets.UTF_8
                );
                Files.writeString(
                    source,
                    cppSource(entity),
                    StandardCharsets.UTF_8
                );
                outputs.add(header.toString());
                outputs.add(source.toString());
            }
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(
                "Unable to persist CRUD entity " + entity.ref(),
                exception
            );
        }
        return outputs;
    }

    private String entitySysml(CrudEntity entity) {
        StringBuilder result = new StringBuilder();
        result.append("package '")
            .append(activityPackageName(entity.activityId()))
            .append("' {\n");
        result.append("    // ")
            .append(entity.ref())
            .append(" ")
            .append(entity.kind().name().toLowerCase())
            .append('\n');
        result.append("    ");
        result.append(entityKindSysml(entity.kind()));
        result.append(' ')
            .append(entity.id());
        result.append(" {\n");
        result.append("        revision = ")
            .append(entity.revision())
            .append(";\n");
        if (entity.parentId() != null) {
            result.append("        parent = \"")
                .append(entity.parentId())
                .append("\";\n");
        }
        if (entity.name() != null) {
            result.append("        name = \"")
                .append(entity.name())
                .append("\";\n");
        }
        result.append("        status = \"")
            .append(entity.status())
            .append("\";\n");
        result.append("    }\n");
        result.append("}\n");
        return result.toString();
    }

    private String cppHeader(CrudEntity entity) {
        String identifier = cppIdentifier(entity.id());
        String namespace = activityNamespace(entity.activityId());
        return "#pragma once\n\n"
            + "namespace sysmlv2::" + namespace + " {\n\n"
            + "class " + identifier + " {\n"
            + "public:\n"
            + "    " + identifier + "() = default;\n\n"
            + "    int run();\n"
            + "};\n\n"
            + "} // namespace sysmlv2::" + namespace + "\n";
    }

    private String cppSource(CrudEntity entity) {
        String identifier = cppIdentifier(entity.id());
        String namespace = activityNamespace(entity.activityId());
        return "#include \"" + safeFileName(entity.id()) + ".hpp\"\n\n"
            + "namespace sysmlv2::" + namespace + " {\n\n"
            + "int " + identifier + "::run() {\n"
            + "    // Implement this domain entrypoint in C++.\n"
            + "    return 0;\n"
            + "}\n\n"
            + "} // namespace sysmlv2::" + namespace + "\n";
    }

    private CrudEntity resolveEntityRef(Object value) {
        return resolveEntityRef(value, null);
    }

    private List<TypedRef> prerequisiteRefs(
        EntityKind kind,
        Map<String, Object> properties
    ) {
        List<TypedRef> refs = new ArrayList<>();
        collectPrerequisiteRefs(properties, "concern", EntityKind.CONCERN, refs);
        collectPrerequisiteRefs(properties, "stakeholder_need", EntityKind.STAKEHOLDER_NEED, refs);
        collectPrerequisiteRefs(properties, "stakeholder_needs", EntityKind.STAKEHOLDER_NEED, refs);
        collectPrerequisiteRefs(properties, "conops", EntityKind.CONOPS, refs);
        collectPrerequisiteRefs(properties, "domain", EntityKind.DOMAIN, refs);
        collectPrerequisiteRefs(properties, "subsystem", EntityKind.SUBSYSTEM, refs);
        collectPrerequisiteRefs(properties, "component", EntityKind.COMPONENT, refs);
        collectPrerequisiteRefs(properties, "module", EntityKind.MODULE, refs);
        collectPrerequisiteRefs(properties, "requirement", EntityKind.REQUIREMENT, refs);
        collectPrerequisiteRefs(properties, "constraint", EntityKind.CONSTRAINT, refs);
        collectPrerequisiteRefs(properties, "interface", EntityKind.INTERFACE, refs);
        collectPrerequisiteRefs(properties, "port", EntityKind.PORT, refs);
        collectPrerequisiteRefs(properties, "behavior", EntityKind.BEHAVIOR, refs);
        collectPrerequisiteRefs(properties, "entrypoint", EntityKind.ENTRYPOINT, refs);
        collectPrerequisiteRefs(properties, "cpp_implementation", EntityKind.CPP_IMPLEMENTATION, refs);
        collectPrerequisiteRefs(properties, "cppImplementation", EntityKind.CPP_IMPLEMENTATION, refs);
        collectPrerequisiteRefs(properties, "build_target", EntityKind.BUILD_TARGET, refs);
        collectPrerequisiteRefs(properties, "buildTarget", EntityKind.BUILD_TARGET, refs);
        collectPrerequisiteRefs(properties, "test_suite", EntityKind.TEST_SUITE, refs);
        collectPrerequisiteRefs(properties, "testCase", EntityKind.TEST_CASE, refs);
        collectPrerequisiteRefs(properties, "test_case", EntityKind.TEST_CASE, refs);
        collectPrerequisiteRefs(properties, "verification_plan", EntityKind.VERIFICATION_PLAN, refs);
        collectPrerequisiteRefs(properties, "verificationPlan", EntityKind.VERIFICATION_PLAN, refs);
        collectPrerequisiteRefs(properties, "baseline", EntityKind.BASELINE, refs);
        collectPrerequisiteRefs(properties, "release", EntityKind.RELEASE, refs);
        collectPrerequisiteRefs(properties, "target", null, refs);
        collectPrerequisiteRefs(properties, "parent", null, refs);
        return refs;
    }

    private void collectPrerequisiteRefs(
        Map<String, Object> properties,
        String key,
        EntityKind expectedKind,
        List<TypedRef> refs
    ) {
        Object value = properties.get(key);
        if (value == null) {
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addPrerequisiteRef(item, expectedKind, refs);
            }
        } else {
            addPrerequisiteRef(value, expectedKind, refs);
        }
    }

    private void addPrerequisiteRef(
        Object value,
        EntityKind expectedKind,
        List<TypedRef> refs
    ) {
        CrudEntity entity = resolveEntityRef(value, expectedKind);
        if (entity != null) {
            TypedRef ref = TypedRef.of(entity);
            if (!refs.contains(ref)) {
                refs.add(ref);
            }
        }
    }

    private CrudEntity resolveEntityRef(Object value, EntityKind expectedKind) {
        if (value == null) {
            return null;
        }
        if (value instanceof TypedRef typedRef) {
            CrudEntity entity = entities.get(typedRef.id());
            if (entity == null || entity.deleted()) {
                return null;
            }
            if (expectedKind != null && entity.kind() != expectedKind) {
                return null;
            }
            return entity;
        }
        if (value instanceof Map<?, ?> map) {
            Object id = map.get("id");
            if (id == null) {
                id = map.get("ref");
            }
            if (id != null) {
                return resolveEntityRef(id, expectedKind);
            }
        }
        String ref = String.valueOf(value);
        return resolveEntityRef(ref, expectedKind);
    }

    private CrudEntity resolveEntityRef(String ref, EntityKind expectedKind) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String id = ref.contains("@")
            ? ref.substring(0, ref.lastIndexOf('@'))
            : ref;
        CrudEntity entity = entities.get(id);
        if (entity == null || entity.deleted()) {
            return null;
        }
        if (expectedKind != null && entity.kind() != expectedKind) {
            return null;
        }
        if (ref.contains("@")) {
            int revision;
            try {
                revision = Integer.parseInt(
                    ref.substring(ref.lastIndexOf('@') + 1)
                );
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (entity.revision() != revision) {
                return null;
            }
        }
        return entity;
    }

    private CrudEntity entityById(String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String id = ref.contains("@")
            ? ref.substring(0, ref.lastIndexOf('@'))
            : ref;
        CrudEntity entity = entities.get(id);
        if (entity == null || entity.deleted()) {
            return null;
        }
        if (ref.contains("@")) {
            int revision;
            try {
                revision = Integer.parseInt(
                    ref.substring(ref.lastIndexOf('@') + 1)
                );
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (revision != entity.revision()) {
                return null;
            }
        }
        return entity;
    }

    private String entityKindSysml(EntityKind kind) {
        return switch (kind) {
            case STAKEHOLDER_NEED -> "concern def";
            case CONOPS -> "action def";
            case CONCERN -> "concern def";
            case DOMAIN, SUBSYSTEM, COMPONENT, MODULE -> "part def";
            case REQUIREMENT -> "requirement def";
            case CONSTRAINT -> "constraint def";
            case INTERFACE -> "interface def";
            case PORT -> "port def";
            case BEHAVIOR, ENTRYPOINT -> "action def";
            case DATA_TYPE -> "attribute def";
            case CPP_IMPLEMENTATION -> "action def";
            case BUILD_TARGET, DEPLOYMENT -> "part def";
            case TEST_SUITE, TEST_CASE -> "verification def";
            case VERIFICATION_PLAN -> "verification def";
            case VERIFICATION_EVIDENCE -> "metadata def";
            case VALIDATION_SCENARIO -> "action def";
            case ALLOCATION -> "allocation def";
            case BASELINE, RELEASE -> "metadata def";
            case CHANGE_REQUEST -> "concern def";
        };
    }

    private static String safeFileName(String value) {
        StringBuilder result = new StringBuilder();
        for (char character : value.toCharArray()) {
            result.append(
                Character.isLetterOrDigit(character) || character == '-'
                    ? character
                    : '_'
            );
        }
        return result.toString();
    }

    private static String cppIdentifier(String value) {
        StringBuilder result = new StringBuilder();
        boolean capitalize = false;
        for (char character : value.toCharArray()) {
            if (!Character.isLetterOrDigit(character)) {
                capitalize = true;
            } else if (result.isEmpty()) {
                result.append(Character.toUpperCase(character));
            } else if (capitalize) {
                result.append(Character.toUpperCase(character));
                capitalize = false;
            } else {
                result.append(character);
            }
        }
        return result.isEmpty() ? "DomainEntrypoint" : result.toString();
    }

    private static String activityPackageName(String activityId) {
        return cppIdentifier(activityId);
    }

    private static String activityNamespace(String activityId) {
        return safeFileName(activityId).replace('-', '_');
    }

    private void addCreatePrerequisiteTraces(
        CrudEntity target,
        List<TypedRef> prerequisites
    ) {
        for (TypedRef prerequisite : prerequisites) {
            CrudTraceLink trace = new CrudTraceLink(
                "TRACE-" + prerequisite.id() + "-" + target.id(),
                "prerequisite",
                prerequisite.ref(),
                target.ref(),
                "active"
            );
            traces.put(trace.key(), trace);
        }
        if (target.parentId() != null
            && !target.parentId().isBlank()) {
            CrudEntity parent = entityById(target.parentId());
            if (parent != null) {
                CrudTraceLink trace = new CrudTraceLink(
                    "TRACE-PARENT-" + parent.id() + "-" + target.id(),
                    "parent",
                    parent.ref(),
                    target.ref(),
                    "active"
                );
                traces.put(trace.key(), trace);
            }
        }
    }

    private void supersedeTraces(
        String oldTargetRef,
        String newTargetRef
    ) {
        for (Map.Entry<String, CrudTraceLink> entry :
             new java.util.LinkedHashMap<>(traces).entrySet()) {
            CrudTraceLink trace = entry.getValue();
            if (!"active".equalsIgnoreCase(trace.status())) {
                continue;
            }
            if (trace.targetRef().equals(oldTargetRef)
                || trace.targetRef().startsWith(
                    oldTargetRef.substring(
                        0,
                        oldTargetRef.contains("@")
                            ? oldTargetRef.lastIndexOf('@')
                            : oldTargetRef.length()
                    ) + "@"
                )) {
                traces.put(
                    entry.getKey(),
                    new CrudTraceLink(
                        trace.id(),
                        trace.kind(),
                        trace.sourceRef(),
                        trace.targetRef(),
                        "superseded"
                    )
                );
                CrudTraceLink replacement = new CrudTraceLink(
                    trace.id() + "-REV",
                    trace.kind(),
                    trace.sourceRef(),
                    newTargetRef,
                    "active"
                );
                traces.put(replacement.key(), replacement);
            }
        }
    }

    private void deactivateTracesFromOrTo(CrudEntity entity) {
        for (Map.Entry<String, CrudTraceLink> entry :
             new java.util.LinkedHashMap<>(traces).entrySet()) {
            CrudTraceLink trace = entry.getValue();
            if (trace.sourceRef().startsWith(entity.id() + "@")
                || trace.sourceRef().equals(entity.id())
                || trace.targetRef().startsWith(entity.id() + "@")
                || trace.targetRef().equals(entity.id())) {
                traces.put(
                    entry.getKey(),
                    new CrudTraceLink(
                        trace.id(),
                        trace.kind(),
                        trace.sourceRef(),
                        trace.targetRef(),
                        "deleted"
                    )
                );
            }
        }
    }

    private List<CrudTraceLink> activeTracesFromEntity(CrudEntity entity) {
        List<CrudTraceLink> result = new ArrayList<>();
        for (CrudTraceLink trace : traces.values()) {
            if (!"active".equalsIgnoreCase(trace.status())) {
                continue;
            }
            if (trace.sourceRef().equals(entity.ref())
                || trace.sourceRef().startsWith(entity.id() + "@")) {
                result.add(trace);
            }
        }
        return result;
    }

    private Path indexPath() {
        return root.resolve("crud-index.json");
    }

    private Path traceIndexPath() {
        return root.resolve("crud-traces.json");
    }

    private void loadTraceIndex() {
        Path index = traceIndexPath();
        if (!Files.isRegularFile(index)) {
            return;
        }
        try {
            String json = Files.readString(index, StandardCharsets.UTF_8);
            for (String record : splitJsonRecords(json)) {
                Map<String, Object> values = parseJsonObject(record);
                if (values.isEmpty()) {
                    continue;
                }
                CrudTraceLink trace = new CrudTraceLink(
                    String.valueOf(values.get("id")),
                    String.valueOf(values.get("kind")),
                    String.valueOf(values.get("sourceRef")),
                    String.valueOf(values.get("targetRef")),
                    String.valueOf(values.getOrDefault("status", "active"))
                );
                traces.put(trace.key(), trace);
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException(
                "Unable to load CRUD trace index " + index,
                exception
            );
        }
    }

    private void saveTraceIndex() {
        try {
            Files.createDirectories(root);
            StringBuilder json = new StringBuilder("[");
            boolean first = true;
            for (CrudTraceLink trace : traces.values()) {
                if (!first) {
                    json.append(",");
                }
                first = false;
                json.append("{")
                    .append(jsonField("id", trace.id()))
                    .append(",\"kind\":\"")
                    .append(escapeJson(trace.kind()))
                    .append("\"")
                    .append(",\"sourceRef\":\"")
                    .append(escapeJson(trace.sourceRef()))
                    .append("\"")
                    .append(",\"targetRef\":\"")
                    .append(escapeJson(trace.targetRef()))
                    .append("\"")
                    .append(",\"status\":\"")
                    .append(escapeJson(trace.status()))
                    .append("\"}");
            }
            json.append("]");
            Files.writeString(
                traceIndexPath(),
                json.toString(),
                StandardCharsets.UTF_8
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                "Unable to save CRUD trace index " + traceIndexPath(),
                exception
            );
        }
    }

    private void loadIndex() {
        Path index = indexPath();
        if (!Files.isRegularFile(index)) {
            return;
        }
        try {
            String json = Files.readString(index, StandardCharsets.UTF_8);
            String[] records = splitJsonRecords(json);
            for (String record : records) {
                Map<String, Object> values = parseJsonObject(record);
                if (values.isEmpty()) {
                    continue;
                }
                String id = String.valueOf(values.get("id"));
                EntityKind kind = EntityKind.valueOf(
                    String.valueOf(values.get("kind"))
                );
                String activityId =
                    String.valueOf(values.get("activityId"));
                String parentId = values.containsKey("parentId")
                    ? String.valueOf(values.get("parentId"))
                    : null;
                String name = values.containsKey("name")
                    ? String.valueOf(values.get("name"))
                    : null;
                String status = String.valueOf(
                    values.getOrDefault("status", "active")
                );
                int revision = values.get("revision") instanceof Number number
                    ? number.intValue()
                    : 1;
                String createdAt = String.valueOf(
                    values.getOrDefault("createdAt", "")
                );
                String updatedAt = String.valueOf(
                    values.getOrDefault("updatedAt", "")
                );
                Map<String, Object> properties =
                    values.get("properties") instanceof Map<?, ?> map
                        ? mapCopy(map)
                        : new LinkedHashMap<>();
                entities.put(
                    id,
                    new CrudEntity(
                        id,
                        kind,
                        activityId,
                        parentId,
                        name,
                        status,
                        revision,
                        createdAt,
                        updatedAt,
                        properties
                    )
                );
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException(
                "Unable to load CRUD index " + index,
                exception
            );
        }
    }

    private void saveIndex() {
        try {
            Files.createDirectories(root);
            StringBuilder json = new StringBuilder();
            json.append("[");
            boolean first = true;
            for (CrudEntity entity : entities.values()) {
                if (!first) {
                    json.append(",");
                }
                first = false;
                json.append(indexRecord(entity));
            }
            json.append("]");
            Files.writeString(
                indexPath(),
                json.toString(),
                StandardCharsets.UTF_8
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                "Unable to save CRUD index " + indexPath(),
                exception
            );
        }
    }

    private String indexRecord(CrudEntity entity) {
        return "{"
            + jsonField("id", entity.id())
            + ",\"kind\":\"" + entity.kind().name() + "\""
            + ",\"activityId\":\"" + escapeJson(entity.activityId()) + "\""
            + ",\"parentId\":\""
            + escapeJson(entity.parentId() == null ? "" : entity.parentId())
            + "\""
            + ",\"name\":\""
            + escapeJson(entity.name() == null ? "" : entity.name())
            + "\""
            + ",\"status\":\"" + entity.status() + "\""
            + ",\"revision\":" + entity.revision()
            + ",\"createdAt\":\"" + escapeJson(entity.createdAt()) + "\""
            + ",\"updatedAt\":\"" + escapeJson(entity.updatedAt()) + "\""
            + ",\"properties\":" + jsonMap(entity.properties())
            + "}";
    }

    private static String jsonField(String key, String value) {
        return "\"" + key + "\":\"" + escapeJson(value) + "\"";
    }

    private static String jsonMap(Map<String, Object> values) {
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (!first) {
                json.append(",");
            }
            first = false;
            json.append("\"")
                .append(escapeJson(entry.getKey()))
                .append("\":")
                .append(jsonValue(entry.getValue()));
        }
        return json.append("}").toString();
    }

    private static String jsonValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        if (value instanceof Iterable<?> iterable) {
            StringBuilder json = new StringBuilder("[");
            boolean first = true;
            for (Object item : iterable) {
                if (!first) {
                    json.append(",");
                }
                first = false;
                json.append(jsonValue(item));
            }
            return json.append("]").toString();
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> values = new LinkedHashMap<>();
            map.forEach((key, item) ->
                values.put(String.valueOf(key), item)
            );
            return jsonMap(values);
        }
        return "\"" + escapeJson(String.valueOf(value)) + "\"";
    }

    private static String escapeJson(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
    }

    private static String[] splitJsonRecords(String json) {
        String trimmed = json.trim();
        if (trimmed.length() < 2
            || trimmed.charAt(0) != '['
            || trimmed.charAt(trimmed.length() - 1) != ']') {
            return new String[0];
        }
        String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return new String[0];
        }
        List<String> records = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        int start = 0;
        for (int index = 0; index < body.length(); index++) {
            char character = body.charAt(index);
            if (escaped) {
                escaped = false;
            } else if (character == '\\' && quoted) {
                escaped = true;
            } else if (character == '"') {
                quoted = !quoted;
            } else if (!quoted && character == '{') {
                depth++;
            } else if (!quoted && character == '}') {
                depth--;
            } else if (!quoted && character == ',' && depth == 0) {
                records.add(body.substring(start, index).trim());
                start = index + 1;
            }
        }
        records.add(body.substring(start).trim());
        return records.toArray(String[]::new);
    }

    private static Map<String, Object> parseJsonObject(String json) {
        String trimmed = json.trim();
        if (trimmed.length() < 2
            || trimmed.charAt(0) != '{'
            || trimmed.charAt(trimmed.length() - 1) != '}') {
            return Map.of();
        }
        Map<String, Object> values = new LinkedHashMap<>();
        String body = trimmed.substring(1, trimmed.length() - 1);
        int index = 0;
        while (index < body.length()) {
            while (index < body.length()
                && Character.isWhitespace(body.charAt(index))) {
                index++;
            }
            if (index >= body.length()) {
                break;
            }
            if (body.charAt(index) != '"') {
                index++;
                continue;
            }
            JsonString key = readJsonString(body, index);
            index = key.next();
            while (index < body.length()
                && Character.isWhitespace(body.charAt(index))) {
                index++;
            }
            if (index >= body.length() || body.charAt(index) != ':') {
                break;
            }
            index++;
            while (index < body.length()
                && Character.isWhitespace(body.charAt(index))) {
                index++;
            }
            JsonValue value = readJsonValue(body, index);
            values.put(key.value(), value.value());
            index = value.next();
            while (index < body.length()
                && (Character.isWhitespace(body.charAt(index))
                    || body.charAt(index) == ',')) {
                index++;
            }
        }
        return values;
    }

    private record JsonString(String value, int next) {
    }

    private record JsonValue(Object value, int next) {
    }

    private static JsonString readJsonString(String json, int start) {
        StringBuilder value = new StringBuilder();
        int index = start + 1;
        boolean escaped = false;
        while (index < json.length()) {
            char character = json.charAt(index++);
            if (escaped) {
                value.append(switch (character) {
                    case '"' -> '"';
                    case '\\' -> '\\';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    default -> character;
                });
                escaped = false;
            } else if (character == '\\') {
                escaped = true;
            } else if (character == '"') {
                return new JsonString(value.toString(), index);
            } else {
                value.append(character);
            }
        }
        return new JsonString(value.toString(), index);
    }

    private static JsonValue readJsonValue(String json, int start) {
        char character = json.charAt(start);
        if (character == '"') {
            JsonString value = readJsonString(json, start);
            return new JsonValue(value.value(), value.next());
        }
        if (character == '{') {
            int end = findJsonObjectEnd(json, start);
            Map<String, Object> value =
                parseJsonObject(json.substring(start, end));
            return new JsonValue(value, end);
        }
        if (character == '[') {
            int end = findJsonArrayEnd(json, start);
            List<Object> value = parseJsonArray(json.substring(start, end));
            return new JsonValue(value, end);
        }
        int end = start;
        while (end < json.length()
            && json.charAt(end) != ','
            && json.charAt(end) != '}') {
            end++;
        }
        String token = json.substring(start, end).trim();
        if ("true".equals(token)) {
            return new JsonValue(Boolean.TRUE, end);
        }
        if ("false".equals(token)) {
            return new JsonValue(Boolean.FALSE, end);
        }
        if ("null".equals(token)) {
            return new JsonValue(null, end);
        }
        try {
            return new JsonValue(Double.valueOf(token), end);
        } catch (NumberFormatException ignored) {
            return new JsonValue(token, end);
        }
    }

    private static int findJsonObjectEnd(String json, int start) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int index = start; index < json.length(); index++) {
            char character = json.charAt(index);
            if (escaped) {
                escaped = false;
            } else if (character == '\\' && quoted) {
                escaped = true;
            } else if (character == '"') {
                quoted = !quoted;
            } else if (!quoted && character == '{') {
                depth++;
            } else if (!quoted && character == '}') {
                depth--;
                if (depth == 0) {
                    return index + 1;
                }
            }
        }
        return json.length();
    }

    private static int findJsonArrayEnd(String json, int start) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int index = start; index < json.length(); index++) {
            char character = json.charAt(index);
            if (escaped) {
                escaped = false;
            } else if (character == '\\' && quoted) {
                escaped = true;
            } else if (character == '"') {
                quoted = !quoted;
            } else if (!quoted && character == '[') {
                depth++;
            } else if (!quoted && character == ']') {
                depth--;
                if (depth == 0) {
                    return index + 1;
                }
            }
        }
        return json.length();
    }

    private static List<Object> parseJsonArray(String json) {
        String trimmed = json.trim();
        if (trimmed.length() < 2) {
            return List.of();
        }
        String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return List.of();
        }
        List<Object> result = new ArrayList<>();
        int index = 0;
        while (index < body.length()) {
            while (index < body.length()
                && (Character.isWhitespace(body.charAt(index))
                    || body.charAt(index) == ',')) {
                index++;
            }
            if (index >= body.length()) {
                break;
            }
            JsonValue value = readJsonValue(body, index);
            result.add(value.value());
            index = value.next();
        }
        return result;
    }

    private static Map<String, Object> mapCopy(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) ->
            result.put(String.valueOf(key), value)
        );
        return result;
    }
}
