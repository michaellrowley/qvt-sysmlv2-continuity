package org.github.michaellrowley.sysmlqvt.crud;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CrudScriptExecutor {
    private final CrudRepository repository;
    private final Map<String, TypedRef> variables =
        new LinkedHashMap<>();
    private final List<String> diagnostics =
        new ArrayList<>();

    public CrudScriptExecutor(CrudRepository repository) {
        this.repository = repository;
    }

    public CrudScriptResult execute(
        List<CrudScriptStatement> statements,
        boolean dryRun
    ) {
        List<CrudResult> operations = new ArrayList<>();
        List<String> outputPaths = new ArrayList<>();

        for (CrudScriptStatement statement : statements) {
            try {
                if (statement.operator() == ScriptOperator.VALIDATE) {
                    List<String> traceDiagnostics =
                        repository.validateTraceClosure();
                    diagnostics.addAll(traceDiagnostics);
                    operations.add(
                        CrudResult.multiple(
                            CrudOperator.REQUEST,
                            List.of(),
                            traceDiagnostics.isEmpty()
                                ? "Trace closure valid"
                                : "Trace closure has diagnostics"
                        )
                    );
                    continue;
                }

                if (statement.operator() == ScriptOperator.IMPLEMENT) {
                    CrudResult result =
                        executeImplement(statement, dryRun);
                    operations.add(result);
                    if (!result.successful()) {
                        diagnostics.add(
                            "Line " + statement.line() +
                                ": " + result.message()
                        );
                        break;
                    }
                    outputPaths.addAll(result.outputPaths());
                    if (result.entity() != null) {
                        variables.put(
                            statement.id(),
                            TypedRef.of(result.entity())
                        );
                    }
                    continue;
                }

                Map<String, Object> properties =
                    resolveProperties(statement.properties());
                if (statement.operator() == ScriptOperator.BASELINE) {
                    properties.putIfAbsent("baseline", true);
                }
                if (statement.operator() == ScriptOperator.RELEASE) {
                    properties.putIfAbsent("release", true);
                }

                CrudOperator operator = switch (statement.operator()) {
                    case CREATE, IMPLEMENT -> CrudOperator.CREATE;
                    case REQUEST, VALIDATE -> CrudOperator.REQUEST;
                    case UPDATE -> CrudOperator.UPDATE;
                    case DELETE -> CrudOperator.DELETE;
                    case BASELINE -> CrudOperator.CREATE;
                    case RELEASE -> CrudOperator.CREATE;
                };

                if (dryRun) {
                    operations.add(
                        CrudResult.single(
                            operator,
                            null,
                            List.of(),
                            "Dry run " + statement.operator() +
                                " " + statement.kind() + " " +
                                (statement.id() == null
                                    ? ""
                                    : statement.id())
                        )
                    );
                    continue;
                }

                CrudResult result = repository.execute(
                    new CrudRequest(
                        operator,
                        activityIdForKind(statement.kind()),
                        statement.kind(),
                        statement.id(),
                        stringProperty(properties, "parent"),
                        stringProperty(properties, "name"),
                        properties,
                        false
                    )
                );
                operations.add(result);
                if (!result.successful()) {
                    diagnostics.add(
                        "Line " + statement.line() +
                            ": " + result.message()
                    );
                    break;
                }
                if (result.entity() != null) {
                    if (statement.id() != null) {
                        variables.put(
                            statement.id(),
                            TypedRef.of(result.entity())
                        );
                    }
                    outputPaths.addAll(result.outputPaths());
                }
            } catch (RuntimeException exception) {
                diagnostics.add(
                    "Line " + statement.line() +
                        ": " + exception.getMessage()
                );
                break;
            }
        }

        if (!diagnostics.isEmpty()) {
            return new CrudScriptResult(
                false,
                operations,
                diagnostics,
                outputPaths
            );
        }
        return new CrudScriptResult(
            true,
            operations,
            diagnostics,
            outputPaths
        );
    }

    private String activityIdForKind(EntityKind kind) {
        return switch (kind) {
            case STAKEHOLDER_NEED, CONCERN ->
                "stakeholder-needs";
            case CONOPS, VALIDATION_SCENARIO ->
                "concept-of-operations";
            case DOMAIN ->
                "system-domain";
            case SUBSYSTEM, COMPONENT, MODULE ->
                "system-architecture";
            case REQUIREMENT, CONSTRAINT ->
                "system-requirements";
            case INTERFACE, PORT, ALLOCATION ->
                "system-architecture";
            case BEHAVIOR, DATA_TYPE ->
                "subsystem-detailed-design";
            case ENTRYPOINT ->
                "software-detailed-design";
            case CPP_IMPLEMENTATION, BUILD_TARGET ->
                "software-implementation";
            case TEST_SUITE, TEST_CASE ->
                "component-verification";
            case VERIFICATION_PLAN, VERIFICATION_EVIDENCE ->
                "system-verification";
            case DEPLOYMENT ->
                "system-integration";
            case BASELINE, RELEASE ->
                "release";
            case CHANGE_REQUEST ->
                "operations-maintenance";
        };
    }

    private CrudResult executeImplement(
        CrudScriptStatement statement,
        boolean dryRun
    ) {
        Map<String, Object> properties =
            resolveProperties(statement.properties());
        properties.put("language", statement.language());
        properties.put("source", statement.sourceText());

        String entrypointRef = stringProperty(
            properties,
            "entrypoint"
        );
        if (entrypointRef == null || entrypointRef.isBlank()) {
            return CrudResult.failure(
                CrudOperator.CREATE,
                "C++ implementation requires an entrypoint reference"
            );
        }

        if (dryRun) {
            return CrudResult.single(
                CrudOperator.CREATE,
                null,
                List.of(),
                "Dry run C++ implementation for " + entrypointRef
            );
        }

        return repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "software-implementation",
            EntityKind.CPP_IMPLEMENTATION,
            statement.id(),
            stringProperty(properties, "parent"),
            statement.name(),
            properties,
            false
        ));
    }

    private Map<String, Object> resolveProperties(
        Map<String, Object> source
    ) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            resolved.put(
                entry.getKey(),
                resolveValue(entry.getValue())
            );
        }
        return resolved;
    }

    private Object resolveValue(Object value) {
        if (value instanceof ScriptRef ref) {
            TypedRef typedRef = variables.get(ref.name());
            if (typedRef != null) {
                CrudEntity latest =
                    repository.resolveRef(typedRef.id(), typedRef.kind());
                if (latest != null) {
                    variables.put(ref.name(), TypedRef.of(latest));
                    return latest.ref();
                }
                return typedRef.ref();
            }
            return ref.name();
        }
        if (value instanceof List<?> list) {
            List<Object> resolved = new ArrayList<>();
            for (Object item : list) {
                resolved.add(resolveValue(item));
            }
            return resolved;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> resolved = new LinkedHashMap<>();
            map.forEach((key, item) ->
                resolved.put(
                    String.valueOf(key),
                    resolveValue(item)
                )
            );
            return resolved;
        }
        return value;
    }

    private String stringProperty(
        Map<String, Object> properties,
        String key
    ) {
        Object value = properties.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
