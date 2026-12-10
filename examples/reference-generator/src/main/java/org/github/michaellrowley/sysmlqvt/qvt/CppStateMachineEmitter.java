package org.github.michaellrowley.sysmlqvt.qvt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CppStateMachineEmitter {
    public record GeneratedFiles(String header, String source) {
    }

    public record VariableDeclaration(
        String name,
        String type,
        String initialValue
    ) {
    }

    public record Assignment(String variable, String expression) {
    }

    public record Transition(
        String source,
        String target,
        String guard,
        List<Assignment> assignments
    ) {
        public Transition {
            assignments = List.copyOf(assignments);
        }
    }

    private static final Pattern IDENTIFIER =
        Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final Pattern TRANSITION =
        Pattern.compile(
            "([A-Za-z_][A-Za-z_0-9]*)\\s*->\\s*"
                + "([A-Za-z_][A-Za-z_0-9]*)\\s+when\\s+(.+)"
        );
    private static final Pattern TOKEN = Pattern.compile(
        "\\G\\s*(?:(\\d+(?:\\.\\d+)?)|([A-Za-z_][A-Za-z_0-9]*)|"
            + "(<=|>=|==|!=|&&|\\|\\||[()+*/<>!-]))"
    );
    private static final Set<String> CPP_KEYWORDS = Set.of(
        "alignas", "alignof", "and", "asm", "auto", "bool", "break",
        "case", "catch", "char", "class", "const", "constexpr",
        "continue", "default", "delete", "do", "double", "else", "enum",
        "false", "float", "for", "friend", "if", "int", "long",
        "namespace", "new", "not", "nullptr", "operator", "or", "private",
        "protected", "public", "return", "short", "signed", "sizeof",
        "static", "struct", "switch", "template", "this", "throw", "true",
        "try", "typedef", "typename", "union", "unsigned", "using",
        "virtual", "void", "volatile", "while"
    );

    public GeneratedFiles generate(
        String language,
        String headerName,
        String machineId,
        String entrypointState,
        List<String> inputParameters,
        List<String> states,
        List<String> transitionRules
    ) {
        List<Transition> transitions = transitionRules.stream()
            .map(rule -> {
                Matcher transition = TRANSITION.matcher(rule);
                if (!transition.matches()) {
                    throw new IllegalArgumentException(
                        "Invalid transition rule: " + rule
                    );
                }
                return new Transition(
                    transition.group(1),
                    transition.group(2),
                    transition.group(3),
                    List.of()
                );
            })
            .toList();
        return generate(
            language,
            headerName,
            machineId,
            entrypointState,
            inputParameters,
            states,
            List.of(),
            transitions
        );
    }

    public GeneratedFiles generate(
        String language,
        String headerName,
        String machineId,
        String entrypointState,
        List<String> inputParameters,
        List<String> states,
        List<VariableDeclaration> variables,
        List<Transition> transitions
    ) {
        if (!"c++20".equalsIgnoreCase(language)) {
            throw new IllegalArgumentException(
                "Unsupported state machine target: " + language
            );
        }
        String typePrefix = typeIdentifier(machineId);
        String outputType = typePrefix + "State";
        String machineClass = typePrefix + "Machine";
        String functionName = "step";

        Map<String, ValueType> inputs = new HashMap<>();
        Set<String> declaredNames = new HashSet<>();
        List<String> declarations = new ArrayList<>();
        for (String parameter : inputParameters) {
            String[] parts = parameter.split(":", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException(
                    "Invalid state machine input: " + parameter
                );
            }
            String name = parts[0].trim();
            requireIdentifier(name, "input name");
            if (!declaredNames.add(name)) {
                throw new IllegalArgumentException(
                    "Duplicate state machine input: " + name
                );
            }
            ValueType type = switch (parts[1].trim()) {
                case "Real" -> ValueType.REAL;
                case "Boolean" -> ValueType.BOOLEAN;
                default -> throw new IllegalArgumentException(
                    "Unsupported input type: " + parts[1]
                );
            };
            inputs.put(name, type);
            declarations.add(
                (type == ValueType.REAL ? "double " : "bool ") + name
            );
        }

        Map<String, ValueType> expressionValues = new HashMap<>(inputs);
        Set<String> variableNames = new HashSet<>();
        for (VariableDeclaration variable : variables) {
            requireIdentifier(variable.name(), "variable name");
            if (!declaredNames.add(variable.name())) {
                throw new IllegalArgumentException(
                    "Duplicate state machine input or variable: "
                        + variable.name()
                );
            }
            ValueType type = valueType(variable.type());
            validateInitialValue(variable, type);
            expressionValues.put(variable.name(), type);
            variableNames.add(variable.name());
        }
        String temporaryPrefix = temporaryPrefix(declaredNames);

        if (inputs.isEmpty()) {
            throw new IllegalArgumentException(
                "State machine requires at least one input"
            );
        }

        Set<String> declaredStates = new HashSet<>();
        for (String state : states) {
            requireIdentifier(state, "output state");
            if (!declaredStates.add(state)) {
                throw new IllegalArgumentException(
                    "Duplicate output state: " + state
                );
            }
        }
        if (declaredStates.isEmpty()) {
            throw new IllegalArgumentException(
                "State machine requires at least one output state"
            );
        }
        if (!declaredStates.contains(entrypointState)) {
            throw new IllegalArgumentException(
                "Entrypoint state is not declared: " + entrypointState
            );
        }

        StringBuilder function = new StringBuilder();
        function.append(outputType).append(' ')
            .append(machineClass).append("::")
            .append(functionName).append('(')
            .append(String.join(", ", declarations)).append(") {\n");
        for (int transitionIndex = 0;
             transitionIndex < transitions.size();
             transitionIndex++) {
            Transition transition = transitions.get(transitionIndex);
            String source = transition.source();
            String target = transition.target();
            if (!declaredStates.contains(source)) {
                throw new IllegalArgumentException(
                    "Transition starts at undeclared state: " + source
                );
            }
            if (!declaredStates.contains(target)) {
                throw new IllegalArgumentException(
                    "Transition targets undeclared state: " + target
                );
            }
            Expr guard = new ExpressionParser(
                transition.guard(),
                expressionValues,
                variableNames
            ).parse();
            if (guard.type() != ValueType.BOOLEAN) {
                throw new IllegalArgumentException(
                    "Transition guard must be Boolean: "
                        + transition.guard()
                );
            }
            function.append("    if (state_ == ").append(outputType)
                .append("::").append(source).append(" && (")
                .append(guard.cpp()).append(")) {\n");
            Set<String> assignedVariables = new HashSet<>();
            List<String> assignments = new ArrayList<>();
            for (int assignmentIndex = 0;
                 assignmentIndex < transition.assignments().size();
                 assignmentIndex++) {
                Assignment assignment =
                    transition.assignments().get(assignmentIndex);
                ValueType variableType =
                    expressionValues.get(assignment.variable());
                if (variableType == null
                    || inputs.containsKey(assignment.variable())) {
                    throw new IllegalArgumentException(
                        "Unknown state machine variable in assignment: "
                            + assignment.variable()
                    );
                }
                if (!assignedVariables.add(assignment.variable())) {
                    throw new IllegalArgumentException(
                        "Transition assigns variable more than once: "
                            + assignment.variable()
                    );
                }
                Expr value = new ExpressionParser(
                    assignment.expression(),
                    expressionValues,
                    variableNames
                ).parse();
                if (value.type() != variableType) {
                    throw new IllegalArgumentException(
                        "Assignment type does not match variable "
                            + assignment.variable()
                    );
                }
                String nextValue =
                    temporaryPrefix + transitionIndex + "_" + assignmentIndex;
                function.append("        const auto ").append(nextValue)
                    .append(" = ").append(value.cpp()).append(";\n");
                assignments.add(
                    "        this->stateMachineVariable_"
                        + assignment.variable() + "_ = " + nextValue + ";\n"
                );
            }
            function.append(String.join("", assignments))
                .append("        state_ = ").append(outputType)
                .append("::").append(target).append(";\n")
                .append("        return state_;\n")
                .append("    }\n");
        }
        if (transitions.isEmpty()) {
            throw new IllegalArgumentException(
                "State machine requires at least one transition"
            );
        }
        function.append("    return state_;\n}\n");

        String header = "#pragma once\n\nnamespace BatteryLifecycle {\n\n"
            + "enum class " + outputType + " { "
            + String.join(", ", states) + " };\n\n"
            + "class " + machineClass + " {\n"
            + "public:\n"
            + "    " + outputType + " " + functionName + "("
            + String.join(", ", declarations) + ");\n"
            + "    " + outputType + " state() const noexcept {\n"
            + "        return state_;\n"
            + "    }\n"
            + "private:\n"
            + "    " + outputType + " state_{"
            + outputType + "::" + entrypointState + "};\n"
            + variableMembers(variables)
            + "};\n\n"
            + "} // namespace BatteryLifecycle\n";
        String source = "#include \"" + headerName
            + "\"\n\nnamespace BatteryLifecycle {\n\n"
            + function
            + "\n} // namespace BatteryLifecycle\n";
        return new GeneratedFiles(header, source);
    }

    private static ValueType valueType(String type) {
        return switch (type) {
            case "Real" -> ValueType.REAL;
            case "Boolean" -> ValueType.BOOLEAN;
            default -> throw new IllegalArgumentException(
                "Unsupported state machine variable type: " + type
            );
        };
    }

    private static void validateInitialValue(
        VariableDeclaration variable,
        ValueType type
    ) {
        String value = variable.initialValue().trim();
        boolean valid = type == ValueType.REAL
            ? value.matches("-?\\d+(?:\\.\\d+)?")
            : "true".equals(value) || "false".equals(value);
        if (!valid) {
            throw new IllegalArgumentException(
                "Invalid initial value for state machine variable "
                    + variable.name() + ": " + variable.initialValue()
            );
        }
    }

    private static String variableMembers(
        List<VariableDeclaration> variables
    ) {
        StringBuilder members = new StringBuilder();
        for (VariableDeclaration variable : variables) {
            members.append("    ")
                .append(valueType(variable.type()) == ValueType.REAL
                    ? "double "
                    : "bool ")
                .append("stateMachineVariable_")
                .append(variable.name()).append("_ {")
                .append(variable.initialValue()).append("};\n");
        }
        return members.toString();
    }

    private static String temporaryPrefix(Set<String> declaredNames) {
        String prefix = "nextValue";
        boolean collision = true;
        while (collision) {
            collision = false;
            for (String name : declaredNames) {
                if (name.startsWith(prefix)) {
                    collision = true;
                    prefix += "_";
                    break;
                }
            }
        }
        return prefix;
    }

    static String stateTypeName(String machineId) {
        return typeIdentifier(machineId) + "State";
    }

    private static String typeIdentifier(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                "State machine id is required for generated C++ names"
            );
        }
        StringBuilder result = new StringBuilder();
        boolean capitalize = true;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (!Character.isLetterOrDigit(character)) {
                capitalize = true;
                continue;
            }
            result.append(capitalize
                ? Character.toUpperCase(character)
                : Character.toLowerCase(character));
            capitalize = false;
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException(
                "State machine id cannot produce a C++ identifier: " + value
            );
        }
        if (Character.isDigit(result.charAt(0))) {
            result.insert(0, "Machine");
        }
        return result.toString();
    }

    private static void requireIdentifier(String value, String description) {
        if (value == null || !IDENTIFIER.matcher(value).matches()
            || CPP_KEYWORDS.contains(value)) {
            throw new IllegalArgumentException(
                "Invalid " + description + ": " + value
            );
        }
    }

    private enum ValueType {
        REAL,
        BOOLEAN
    }

    private record Expr(String cpp, ValueType type) {
    }

    private static final class ExpressionParser {
        private final List<String> tokens = new ArrayList<>();
        private final Map<String, ValueType> inputs;
        private final Set<String> variables;
        private int index;

        ExpressionParser(
            String expression,
            Map<String, ValueType> inputs,
            Set<String> variables
        ) {
            this.inputs = inputs;
            this.variables = variables;
            Matcher matcher = TOKEN.matcher(expression);
            int position = 0;
            while (position < expression.length()) {
                if (!matcher.find(position)) {
                    if (expression.substring(position).isBlank()) {
                        break;
                    }
                    throw new IllegalArgumentException(
                        "Unsupported expression syntax near: "
                            + expression.substring(position)
                    );
                }
                tokens.add(matcher.group(1) != null
                    ? matcher.group(1)
                    : matcher.group(2) != null
                        ? matcher.group(2)
                        : matcher.group(3));
                position = matcher.end();
            }
        }

        Expr parse() {
            Expr result = parseOr();
            if (index != tokens.size()) {
                throw new IllegalArgumentException(
                    "Unexpected expression token: " + peek()
                );
            }
            return result;
        }

        private Expr parseOr() {
            Expr left = parseAnd();
            while (match("or") || match("||")) {
                require(left, ValueType.BOOLEAN, "or");
                Expr right = parseAnd();
                require(right, ValueType.BOOLEAN, "or");
                left = new Expr("(" + left.cpp() + " || "
                    + right.cpp() + ")", ValueType.BOOLEAN);
            }
            return left;
        }

        private Expr parseAnd() {
            Expr left = parseComparison();
            while (match("and") || match("&&")) {
                require(left, ValueType.BOOLEAN, "and");
                Expr right = parseComparison();
                require(right, ValueType.BOOLEAN, "and");
                left = new Expr("(" + left.cpp() + " && "
                    + right.cpp() + ")", ValueType.BOOLEAN);
            }
            return left;
        }

        private Expr parseComparison() {
            Expr left = parseAdditive();
            if (peekIs("<", ">", "<=", ">=", "==", "!=")) {
                String operator = take();
                Expr right = parseAdditive();
                if (left.type() != right.type()) {
                    throw new IllegalArgumentException(
                        "Comparison operands must have the same type"
                    );
                }
                if (!List.of("==", "!=").contains(operator)
                    && left.type() != ValueType.REAL) {
                    throw new IllegalArgumentException(
                        "Ordering comparisons require Real values"
                    );
                }
                return new Expr("(" + left.cpp() + " " + operator + " "
                    + right.cpp() + ")", ValueType.BOOLEAN);
            }
            return left;
        }

        private Expr parseAdditive() {
            Expr left = parseMultiplicative();
            while (peekIs("+", "-")) {
                String operator = take();
                Expr right = parseMultiplicative();
                require(left, ValueType.REAL, operator);
                require(right, ValueType.REAL, operator);
                left = new Expr("(" + left.cpp() + " " + operator + " "
                    + right.cpp() + ")", ValueType.REAL);
            }
            return left;
        }

        private Expr parseMultiplicative() {
            Expr left = parseUnary();
            while (peekIs("*", "/")) {
                String operator = take();
                Expr right = parseUnary();
                require(left, ValueType.REAL, operator);
                require(right, ValueType.REAL, operator);
                left = new Expr("(" + left.cpp() + " " + operator + " "
                    + right.cpp() + ")", ValueType.REAL);
            }
            return left;
        }

        private Expr parseUnary() {
            if (match("not") || match("!")) {
                Expr value = parseUnary();
                require(value, ValueType.BOOLEAN, "not");
                return new Expr("(!" + value.cpp() + ")",
                    ValueType.BOOLEAN);
            }
            if (match("-")) {
                Expr value = parseUnary();
                require(value, ValueType.REAL, "unary -");
                return new Expr("(-" + value.cpp() + ")", ValueType.REAL);
            }
            return parsePrimary();
        }

        private Expr parsePrimary() {
            if (match("(")) {
                Expr value = parseOr();
                expect(")");
                return value;
            }
            if (index >= tokens.size()) {
                throw new IllegalArgumentException(
                    "Incomplete transition guard"
                );
            }
            String token = take();
            if (token.matches("\\d+(?:\\.\\d+)?")) {
                return new Expr(token, ValueType.REAL);
            }
            if (token.equals("true") || token.equals("false")) {
                return new Expr(token, ValueType.BOOLEAN);
            }
            ValueType type = inputs.get(token);
            if (type == null) {
                throw new IllegalArgumentException(
                    "Unknown input or state variable in transition expression: "
                        + token
                );
            }
            String cpp = variables.contains(token)
                ? "this->stateMachineVariable_" + token + "_"
                : token;
            return new Expr(cpp, type);
        }

        private void expect(String token) {
            if (!match(token)) {
                throw new IllegalArgumentException(
                    "Expected '" + token + "' in transition guard"
                );
            }
        }

        private boolean match(String token) {
            if (index < tokens.size() && tokens.get(index).equals(token)) {
                index++;
                return true;
            }
            return false;
        }

        private boolean peekIs(String... values) {
            return index < tokens.size()
                && List.of(values).contains(tokens.get(index));
        }

        private String peek() {
            return index < tokens.size() ? tokens.get(index) : "<end>";
        }

        private String take() {
            return tokens.get(index++);
        }

        private static void require(
            Expr expression,
            ValueType type,
            String operator
        ) {
            if (expression.type() != type) {
                throw new IllegalArgumentException(
                    "Operator " + operator + " requires " + type
                );
            }
        }
    }
}
