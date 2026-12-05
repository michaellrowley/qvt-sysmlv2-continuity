package org.github.michaellrowley.sysmlqvt.qvt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LifecycleScriptParser {
    public LifecycleScript parse(String text) {
        List<LifecycleOperation> operations = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        String name = "Lifecycle";
        String[] lines = text.split("\\R", -1);

        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String line = lines[lineIndex].trim();
            if (line.isEmpty()
                || line.startsWith("//")
                || line.startsWith("#")
                || line.equals("{")
                || line.equals("}")
                || line.startsWith("script ")) {
                if (line.startsWith("script ")) {
                    name = unquote(line.substring("script ".length()).trim());
                }
                continue;
            }

            if (line.startsWith("state_machine ")) {
                BlockResult block = parseStateMachine(lines, lineIndex, line);
                operations.add(block.operation());
                diagnostics.addAll(block.diagnostics());
                lineIndex = block.nextLine();
                continue;
            }

            if (line.equals("validate") || line.startsWith("validate ")) {
                operations.add(new LifecycleOperation(
                    "VALIDATE",
                    null,
                    null,
                    null,
                    null,
                    Map.of(),
                    lineIndex + 1
                ));
                continue;
            }

            if (line.startsWith("baseline ") || line.startsWith("release ")) {
                BlockResult block = parseSimpleBlock(lines, lineIndex, line);
                operations.add(block.operation());
                diagnostics.addAll(block.diagnostics());
                lineIndex = block.nextLine();
                continue;
            }

            Header header = parseHeader(line);
            if (header == null) {
                diagnostics.add(
                    "Line " + (lineIndex + 1) +
                        ": Unsupported lifecycle operation: " + line
                );
                continue;
            }

            if (line.endsWith("{")) {
                BlockResult block =
                    parsePropertyBlock(lines, lineIndex, header);
                operations.add(block.operation());
                diagnostics.addAll(block.diagnostics());
                lineIndex = block.nextLine();
            } else {
                operations.add(new LifecycleOperation(
                    header.operator(),
                    header.kind(),
                    header.id(),
                    null,
                    null,
                    Map.of(),
                    lineIndex + 1
                ));
            }
        }

        return new LifecycleScript(name, List.copyOf(operations),
            List.copyOf(diagnostics));
    }

    private record Header(
        String operator,
        String kind,
        String id
    ) {
    }

    private record BlockResult(
        LifecycleOperation operation,
        int nextLine,
        List<String> diagnostics
    ) {
    }

    private Header parseHeader(String line) {
        String trimmed = line.endsWith("{")
            ? line.substring(0, line.length() - 1).trim()
            : line.trim();
        String[] parts = trimmed.split("\\s+", 3);
        if (parts.length < 2) {
            return null;
        }
        String operator = parts[0].toUpperCase();
        if (!List.of("CREATE", "REQUEST", "UPDATE", "DELETE")
            .contains(operator)) {
            return null;
        }
        String kind = normalizeKind(parts[1]);
        if (kind == null) {
            return null;
        }
        String id = parts.length >= 3
            ? unquote(parts[2].trim()).split("\\s+", 2)[0]
            : null;
        return new Header(operator, kind, id);
    }

    private BlockResult parsePropertyBlock(
        String[] lines,
        int startLine,
        Header header
    ) {
        Map<String, String> properties =
            parseProperties(lines, startLine);
        List<String> diagnostics = new ArrayList<>();
        int end = startLine + 1;
        for (; end < lines.length; end++) {
            if (lines[end].trim().equals("}")) {
                break;
            }
        }
        return new BlockResult(
            new LifecycleOperation(
                header.operator(),
                header.kind(),
                header.id(),
                value(properties, "parent"),
                value(properties, "name"),
                properties,
                startLine + 1
            ),
            end,
            diagnostics
        );
    }

    private BlockResult parseSimpleBlock(
        String[] lines,
        int startLine,
        String headerLine
    ) {
        String[] parts = headerLine.replace("{", "").trim()
            .split("\\s+", 3);
        String operator = parts[0].equalsIgnoreCase("baseline")
            ? "BASELINE"
            : "RELEASE";
        String kind = parts[0].equalsIgnoreCase("baseline")
            ? "BASELINE"
            : "RELEASE";
        String id = parts.length >= 2
            ? unquote(parts[1])
            : null;
        Map<String, String> properties =
            headerLine.endsWith("{")
                ? parseProperties(lines, startLine)
                : Map.of();
        int end = startLine;
        if (headerLine.endsWith("{")) {
            end = startLine + 1;
            for (; end < lines.length; end++) {
                if (lines[end].trim().equals("}")) {
                    break;
                }
            }
        }
        return new BlockResult(
            new LifecycleOperation(
                operator,
                kind,
                id,
                value(properties, "parent"),
                value(properties, "name"),
                properties,
                startLine + 1
            ),
            end,
            List.of()
        );
    }

    private BlockResult parseStateMachine(
        String[] lines,
        int startLine,
        String headerLine
    ) {
        List<String> diagnostics = new ArrayList<>();
        String trimmed = headerLine.endsWith("{")
            ? headerLine.substring(0, headerLine.length() - 1).trim()
            : headerLine.trim();
        String[] parts = trimmed.split("\\s+");
        if (parts.length < 6
            || !"for".equalsIgnoreCase(parts[2])
            || !"in".equalsIgnoreCase(parts[4])) {
            diagnostics.add(
                "Line " + (startLine + 1) +
                    ": state machine syntax is state_machine ID for ENTRYPOINT in c++20 {"
            );
            return new BlockResult(
                new LifecycleOperation(
                    "IMPLEMENT_STATE_MACHINE",
                    "CPP_IMPLEMENTATION",
                    null,
                    null,
                    null,
                    Map.of(),
                    startLine + 1
                ),
                startLine,
                diagnostics
            );
        }
        String id = unquote(parts[1]);
        String entrypoint = unquote(parts[3]);
        String language = unquote(parts[5]);

        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("entrypoint", entrypoint);
        properties.put("language", language);
        List<String> inputs = new ArrayList<>();
        List<String> states = new ArrayList<>();
        List<String> transitions = new ArrayList<>();
        int end = startLine + 1;
        for (; end < lines.length; end++) {
            String bodyLine = lines[end].trim();
            if (bodyLine.equals("}")) {
                break;
            }
            if (bodyLine.isEmpty() || bodyLine.startsWith("//")) {
                continue;
            }
            if (bodyLine.startsWith("input ")) {
                String declaration = bodyLine.substring("input ".length());
                if (!declaration.matches("[A-Za-z_][A-Za-z_0-9]*\\s*:\\s*(Real|Boolean)")) {
                    diagnostics.add("Line " + (end + 1)
                        + ": input syntax is input name : Real|Boolean");
                } else {
                    inputs.add(declaration.replaceAll("\\s*:\\s*", ":"));
                }
                continue;
            }
            if (bodyLine.startsWith("output ")) {
                String declaration = bodyLine.substring("output ".length());
                java.util.regex.Matcher output = java.util.regex.Pattern
                    .compile("[A-Za-z_][A-Za-z_0-9]*")
                    .matcher(declaration);
                if (!output.matches()) {
                    diagnostics.add("Line " + (end + 1)
                        + ": output syntax is output Type");
                } else {
                    properties.put("outputType", declaration.trim());
                }
                continue;
            }
            if (bodyLine.startsWith("state ")) {
                String state = bodyLine.substring("state ".length()).trim();
                if (!state.matches("[A-Za-z_][A-Za-z_0-9]*")) {
                    diagnostics.add("Line " + (end + 1)
                        + ": state syntax is state NAME");
                } else {
                    states.add(state);
                }
                continue;
            }
            if (bodyLine.startsWith("transition ")) {
                transitions.add(bodyLine.substring("transition ".length()));
                continue;
            }
            if (bodyLine.startsWith("initial ")) {
                properties.put("initialState",
                    bodyLine.substring("initial ".length()).trim());
                continue;
            }
            if (bodyLine.startsWith("function ")) {
                properties.put("functionName",
                    bodyLine.substring("function ".length()).trim());
                continue;
            }
            diagnostics.add("Line " + (end + 1)
                + ": Unsupported state machine declaration: " + bodyLine);
        }
        if (!inputs.isEmpty()) {
            properties.put("inputParameters", String.join("\n", inputs));
        }
        if (!states.isEmpty()) {
            properties.put("outputStates", String.join("\n", states));
        }
        if (!transitions.isEmpty()) {
            properties.put("transitionRules", String.join("\n", transitions));
        }
        if (inputs.isEmpty()) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires at least one input");
        }
        if (states.isEmpty()) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires at least one state");
        }
        if (transitions.isEmpty()) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires at least one transition");
        }
        if (properties.get("outputType") == null) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires an output type");
        }
        if (properties.get("functionName") == null) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires a function name");
        }
        if (properties.get("initialState") == null) {
            diagnostics.add("Line " + (startLine + 1)
                + ": state machine requires an initial state");
        }

        return new BlockResult(
            new LifecycleOperation(
                "IMPLEMENT_STATE_MACHINE",
                "CPP_IMPLEMENTATION",
                id,
                null,
                null,
                properties,
                startLine + 1
            ),
            end,
            diagnostics
        );
    }

    private Map<String, String> parseProperties(
        String[] lines,
        int startLine
    ) {
        Map<String, String> properties = new LinkedHashMap<>();
        for (int lineIndex = startLine + 1;
             lineIndex < lines.length;
             lineIndex++) {
            String line = lines[lineIndex].trim();
            if (line.equals("}")) {
                break;
            }
            if (line.isEmpty() || line.startsWith("//")) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String key = line.substring(0, equals).trim();
            String raw = line.substring(equals + 1).trim();
            if (raw.endsWith(";")) {
                raw = raw.substring(0, raw.length() - 1).trim();
            }
            properties.put(key, unquote(raw));
        }
        return properties;
    }

    private String normalizeKind(String text) {
        String normalized = text.trim().toLowerCase()
            .replace('-', '_').replace(' ', '_');
        return switch (normalized) {
            case "stakeholder_need", "stakeholder" -> "STAKEHOLDER_NEED";
            case "concern" -> "CONCERN";
            case "conops" -> "CONOPS";
            case "domain", "system_domain" -> "DOMAIN";
            case "subsystem" -> "SUBSYSTEM";
            case "component" -> "COMPONENT";
            case "module" -> "MODULE";
            case "requirement" -> "REQUIREMENT";
            case "constraint" -> "CONSTRAINT";
            case "interface" -> "INTERFACE";
            case "port" -> "PORT";
            case "connection" -> "CONNECTION";
            case "behavior" -> "BEHAVIOR";
            case "entrypoint" -> "ENTRYPOINT";
            case "data_type", "datatype" -> "DATA_TYPE";
            case "cpp_implementation", "cpp", "implementation" ->
                "CPP_IMPLEMENTATION";
            case "build_target", "buildtarget" -> "BUILD_TARGET";
            case "test_suite" -> "TEST_SUITE";
            case "test_case" -> "TEST_CASE";
            case "verification_plan" -> "VERIFICATION_PLAN";
            case "verification_evidence" -> "VERIFICATION_EVIDENCE";
            case "validation_scenario" -> "VALIDATION_SCENARIO";
            case "allocation" -> "ALLOCATION";
            case "deployment" -> "DEPLOYMENT";
            case "baseline" -> "BASELINE";
            case "release" -> "RELEASE";
            case "change_request" -> "CHANGE_REQUEST";
            default -> null;
        };
    }

    private String unquote(String value) {
        String trimmed = value.trim();
        if (trimmed.startsWith("$")) {
            return trimmed;
        }
        if (trimmed.startsWith("\"")
            && trimmed.endsWith("\"")) {
            return trimmed.substring(1, trimmed.length() - 1)
                .replace("\\\"", "\"")
                .replace("\\n", "\n");
        }
        return trimmed;
    }

    private String value(Map<String, String> properties, String key) {
        return properties.get(key);
    }
}
