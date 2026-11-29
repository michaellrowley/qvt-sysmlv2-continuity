package org.github.michaellrowley.sysmlqvt.crud;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CrudScriptParser {
    public record ParseResult(
        List<CrudScriptStatement> statements,
        List<String> diagnostics
    ) {
    }

    public ParseResult parse(String text) {
        List<CrudScriptStatement> statements = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        String[] lines = text.split("\\R", -1);

        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String line = lines[lineIndex].trim();
            if (line.isEmpty()
                || line.startsWith("//")
                || line.startsWith("#")
                || line.startsWith("script ")
                || line.equals("{")
                || line.equals("}")) {
                continue;
            }

            if (line.startsWith("implement ")) {
                ParseBlock implement = parseImplement(
                    lines,
                    lineIndex,
                    line
                );
                statements.add(implement.statement());
                diagnostics.addAll(implement.diagnostics());
                lineIndex = implement.nextLine();
                continue;
            }

            if (line.equals("validate")
                || line.startsWith("validate ")) {
                statements.add(new CrudScriptStatement(
                    ScriptOperator.VALIDATE,
                    null,
                    null,
                    null,
                    null,
                    Map.of(),
                    null,
                    lineIndex + 1
                ));
                continue;
            }

            if (line.startsWith("baseline ")
                || line.startsWith("release ")) {
                ParseBlock block = parseSimpleBlock(
                    lines,
                    lineIndex,
                    line
                );
                statements.add(block.statement());
                diagnostics.addAll(block.diagnostics());
                lineIndex = block.nextLine();
                continue;
            }

            ParsedHeader header = parseCrudHeader(line);
            if (header == null) {
                diagnostics.add(
                    "Line " + (lineIndex + 1) +
                        ": Unsupported script statement: " + line
                );
                continue;
            }

            String trimmed = line;
            if (trimmed.endsWith("{")) {
                ParseBlock block = parsePropertiesBlock(
                    lines,
                    lineIndex,
                    header,
                    trimmed
                );
                statements.add(block.statement());
                diagnostics.addAll(block.diagnostics());
                lineIndex = block.nextLine();
            } else {
                statements.add(new CrudScriptStatement(
                    header.operator(),
                    header.kind(),
                    header.id(),
                    null,
                    null,
                    Map.of(),
                    null,
                    lineIndex + 1
                ));
            }
        }
        return new ParseResult(List.copyOf(statements), List.copyOf(diagnostics));
    }

    private record ParsedHeader(
        ScriptOperator operator,
        EntityKind kind,
        String id,
        String name
    ) {
    }

    private record ParseBlock(
        CrudScriptStatement statement,
        int nextLine,
        List<String> diagnostics
    ) {
    }

    private ParsedHeader parseCrudHeader(String line) {
        String trimmed = line;
        if (trimmed.endsWith("{")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        String[] parts = trimmed.split("\\s+", 3);
        if (parts.length < 2) {
            return null;
        }
        ScriptOperator operator = switch (parts[0].toLowerCase()) {
            case "create" -> ScriptOperator.CREATE;
            case "request" -> ScriptOperator.REQUEST;
            case "update" -> ScriptOperator.UPDATE;
            case "delete" -> ScriptOperator.DELETE;
            default -> null;
        };
        if (operator == null) {
            return null;
        }
        EntityKind kind = entityKind(parts[1]);
        if (kind == null) {
            return null;
        }
        String id = parts.length >= 3
            ? unquote(parts[2].trim())
            : null;
        if (id != null && id.contains(" ")) {
            id = id.split("\\s+", 2)[0];
        }
        return new ParsedHeader(operator, kind, id, null);
    }

    private ParseBlock parsePropertiesBlock(
        String[] lines,
        int startLine,
        ParsedHeader header,
        String headerLine
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> diagnostics = new ArrayList<>();
        int current = startLine + 1;
        for (; current < lines.length; current++) {
            String line = lines[current].trim();
            if (line.equals("}")) {
                break;
            }
            if (line.isEmpty() || line.startsWith("//")) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals < 0) {
                diagnostics.add(
                    "Line " + (current + 1) +
                        ": Property must use key = value"
                );
                continue;
            }
            String key = line.substring(0, equals).trim();
            String raw = line.substring(equals + 1).trim();
            if (raw.endsWith(";")) {
                raw = raw.substring(0, raw.length() - 1).trim();
            }
            properties.put(key, parseValue(raw));
        }
        return new ParseBlock(
            new CrudScriptStatement(
                header.operator(),
                header.kind(),
                header.id(),
                header.name(),
                null,
                properties,
                null,
                startLine + 1
            ),
            current,
            diagnostics
        );
    }

    private ParseBlock parseSimpleBlock(
        String[] lines,
        int startLine,
        String headerLine
    ) {
        String[] parts = headerLine
            .replace("{", "")
            .trim()
            .split("\\s+", 3);
        String operatorText = parts[0].toLowerCase();
        ScriptOperator operator = switch (operatorText) {
            case "baseline" -> ScriptOperator.BASELINE;
            case "release" -> ScriptOperator.RELEASE;
            default -> ScriptOperator.CREATE;
        };
        EntityKind kind = operatorText.equals("baseline")
            ? EntityKind.BASELINE
            : EntityKind.RELEASE;
        String id = parts.length >= 2 ? unquote(parts[1]) : null;
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> diagnostics = new ArrayList<>();
        int current = startLine + 1;
        if (!headerLine.endsWith("{")) {
            current = startLine;
        }
        for (; current < lines.length; current++) {
            String line = lines[current].trim();
            if (line.equals("}")) {
                break;
            }
            if (line.isEmpty()) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals >= 0) {
                String key = line.substring(0, equals).trim();
                String raw = line.substring(equals + 1).trim();
                properties.put(key, parseValue(raw));
            }
        }
        return new ParseBlock(
            new CrudScriptStatement(
                operator,
                kind,
                id,
                null,
                null,
                properties,
                null,
                startLine + 1
            ),
            current,
            diagnostics
        );
    }

    private ParseBlock parseImplement(
        String[] lines,
        int startLine,
        String headerLine
    ) {
        List<String> diagnostics = new ArrayList<>();
        String trimmed = headerLine.trim();
        if (trimmed.endsWith("{")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length < 4) {
            diagnostics.add(
                "Line " + (startLine + 1) +
                    ": implement syntax is " +
                    "implement CPP_ID for ENTRYPOINT in c++20 {"
            );
            return new ParseBlock(
                new CrudScriptStatement(
                    ScriptOperator.IMPLEMENT,
                    EntityKind.CPP_IMPLEMENTATION,
                    null,
                    null,
                    "C++20",
                    Map.of(),
                    null,
                    startLine + 1
                ),
                startLine,
                diagnostics
            );
        }
        String entrypoint;
        String id;
        String language;
        if (parts.length >= 6
            && "for".equalsIgnoreCase(parts[2])
            && "in".equalsIgnoreCase(parts[4])) {
            id = unquote(parts[1]);
            entrypoint = unquote(parts[3]);
            language = unquote(parts[5]);
        } else if (parts.length >= 4
            && "in".equalsIgnoreCase(parts[2])) {
            entrypoint = unquote(parts[1]);
            id = "CPP-" + entrypoint;
            language = unquote(parts[3]);
        } else {
            diagnostics.add(
                "Line " + (startLine + 1) +
                    ": implement syntax is " +
                    "implement CPP_ID for ENTRYPOINT in c++20 {"
            );
            return new ParseBlock(
                new CrudScriptStatement(
                    ScriptOperator.IMPLEMENT,
                    EntityKind.CPP_IMPLEMENTATION,
                    null,
                    null,
                    "C++20",
                    Map.of(),
                    null,
                    startLine + 1
                ),
                startLine,
                diagnostics
            );
        }
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("entrypoint", ScriptRef.parse(entrypoint));
        properties.put("language", language);

        int current = startLine + 1;
        StringBuilder source = new StringBuilder();
        boolean heredoc = false;
        String heredocEnd = "";
        for (; current < lines.length; current++) {
            String line = lines[current];
            String trimmedLine = line.trim();
            if (!heredoc && trimmedLine.equals("}")) {
                break;
            }
            if (!heredoc) {
                int equals = line.indexOf('=');
                if (equals >= 0) {
                    String key = line.substring(0, equals).trim();
                    String raw = line.substring(equals + 1).trim();
                    if (raw.endsWith(";")) {
                        raw = raw.substring(0, raw.length() - 1).trim();
                    }
                    if (raw.startsWith("<<")) {
                        heredoc = true;
                        heredocEnd = raw.substring(2).trim();
                    } else {
                        properties.put(key, parseValue(raw));
                    }
                }
            } else {
                if (trimmedLine.equals(heredocEnd)) {
                    heredoc = false;
                    properties.put("source", source.toString());
                } else {
                    source.append(line).append('\n');
                }
            }
        }
        return new ParseBlock(
            new CrudScriptStatement(
                ScriptOperator.IMPLEMENT,
                EntityKind.CPP_IMPLEMENTATION,
                id,
                null,
                language,
                properties,
                source.toString(),
                startLine + 1
            ),
            current,
            diagnostics
        );
    }

    private EntityKind entityKind(String text) {
        String normalized = text.trim()
            .toLowerCase()
            .replace('-', '_')
            .replace(' ', '_');
        return switch (normalized) {
            case "stakeholder_need", "stakeholder" ->
                EntityKind.STAKEHOLDER_NEED;
            case "concern" -> EntityKind.CONCERN;
            case "conops" -> EntityKind.CONOPS;
            case "domain", "system_domain" -> EntityKind.DOMAIN;
            case "subsystem" -> EntityKind.SUBSYSTEM;
            case "component" -> EntityKind.COMPONENT;
            case "module" -> EntityKind.MODULE;
            case "requirement" -> EntityKind.REQUIREMENT;
            case "constraint" -> EntityKind.CONSTRAINT;
            case "interface" -> EntityKind.INTERFACE;
            case "port" -> EntityKind.PORT;
            case "behavior" -> EntityKind.BEHAVIOR;
            case "entrypoint" -> EntityKind.ENTRYPOINT;
            case "data_type", "datatype" -> EntityKind.DATA_TYPE;
            case "cpp_implementation", "cpp", "implementation" ->
                EntityKind.CPP_IMPLEMENTATION;
            case "build_target", "buildtarget" -> EntityKind.BUILD_TARGET;
            case "test_suite" -> EntityKind.TEST_SUITE;
            case "test_case" -> EntityKind.TEST_CASE;
            case "verification_plan" -> EntityKind.VERIFICATION_PLAN;
            case "verification_evidence" -> EntityKind.VERIFICATION_EVIDENCE;
            case "validation_scenario" -> EntityKind.VALIDATION_SCENARIO;
            case "allocation" -> EntityKind.ALLOCATION;
            case "deployment" -> EntityKind.DEPLOYMENT;
            case "baseline" -> EntityKind.BASELINE;
            case "release" -> EntityKind.RELEASE;
            case "change_request" -> EntityKind.CHANGE_REQUEST;
            default -> null;
        };
    }

    private Object parseValue(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("$")) {
            return ScriptRef.parse(trimmed);
        }
        if (trimmed.startsWith("@")) {
            return ScriptRef.parse(trimmed.substring(1));
        }
        if (trimmed.startsWith("\"")
            && trimmed.endsWith("\"")) {
            return trimmed.substring(1, trimmed.length() - 1)
                .replace("\\\"", "\"")
                .replace("\\n", "\n");
        }
        if (trimmed.startsWith("[")
            && trimmed.endsWith("]")) {
            String inside = trimmed.substring(1, trimmed.length() - 1).trim();
            if (inside.isEmpty()) {
                return List.of();
            }
            List<Object> values = new ArrayList<>();
            for (String item : splitCommaList(inside)) {
                values.add(parseValue(item));
            }
            return values;
        }
        if ("true".equalsIgnoreCase(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return Boolean.FALSE;
        }
        try {
            return Integer.valueOf(trimmed);
        } catch (NumberFormatException ignored) {
        }
        try {
            return Double.valueOf(trimmed);
        } catch (NumberFormatException ignored) {
        }
        return trimmed;
    }

    private List<String> splitCommaList(String text) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (escaped) {
                current.append(character);
                escaped = false;
            } else if (character == '\\' && quoted) {
                current.append(character);
                escaped = true;
            } else if (character == '"') {
                quoted = !quoted;
                current.append(character);
            } else if (character == ',' && !quoted) {
                result.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        if (!current.isEmpty()) {
            result.add(current.toString().trim());
        }
        return result;
    }

    private String unquote(String value) {
        String trimmed = value.trim();
        if (trimmed.startsWith("\"")
            && trimmed.endsWith("\"")) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }
}
