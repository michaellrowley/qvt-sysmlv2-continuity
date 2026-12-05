package org.github.michaellrowley.sysmlqvt;

import org.github.michaellrowley.sysmlqvt.model.Artifact;
import org.github.michaellrowley.sysmlqvt.model.ArtifactKind;
import org.github.michaellrowley.sysmlqvt.model.SysMLModel;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleOperation;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleQvtEngine;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleQvtProgram;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleQvtrEngine;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleScript;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleScriptParser;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleStore;
import org.github.michaellrowley.sysmlqvt.text.PilotSysMLLibraryView;
import org.github.michaellrowley.sysmlqvt.text.SysMLDiagnostic;
import org.github.michaellrowley.sysmlqvt.text.SysMLParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            return;
        }

        switch (args[0]) {
            case "validate" -> runValidate(args);
            case "qvt", "qvto" -> runQvt(args);
            case "script" -> runScript(args);
            case "crud" -> runCrud(args);
            case "relations" -> runRelations(args);
            case "help", "--help", "-h" -> printUsage();
            default -> {
                System.err.println("Unknown command: " + args[0]);
                printUsage();
                System.exit(2);
            }
        }
    }

    private static void runValidate(
        String[] args
    ) throws IOException, InterruptedException {
        String input = option(args, "--input");
        if (input == null) {
            throw new IllegalArgumentException("--input is required");
        }
        String pilotLibrary = option(args, "--pilot-library");
        if (pilotLibrary == null) {
            pilotLibrary = System.getProperty(
                "sysml.pilot.library",
                resolvePilotLibrary().toString()
            );
        }
        if (!Files.isDirectory(Path.of(pilotLibrary))) {
            throw new IllegalArgumentException(
                "Pilot SysML library directory not found: " +
                    pilotLibrary
            );
        }

        SysMLModel model =
            readModel(Path.of(input));
        List<SysMLDiagnostic> diagnostics =
            readDiagnostics(Path.of(input));

        int syntaxErrors = 0;
        Path pilotJar = Path.of(
            "lib/org.omg.sysml.interactive-0.64.0-SNAPSHOT-all.jar"
        ).toAbsolutePath();
        if (!Files.isRegularFile(pilotJar)) {
            throw new IllegalArgumentException(
                "Pilot interactive jar not found: " + pilotJar
            );
        }
        List<Path> inputFiles = sysmlFiles(Path.of(input));
        if (!inputFiles.isEmpty()) {
            try (PilotSysMLLibraryView libraryView =
                     PilotSysMLLibraryView.create(Path.of(pilotLibrary))) {
                Path combinedModel = Files.createTempFile(
                    "lifecycle-sysml-validation-",
                    ".sysml"
                );
                try {
                    StringBuilder combinedSource = new StringBuilder();
                    for (Path path : inputFiles) {
                        combinedSource
                            .append(Files.readString(path))
                            .append("\n\n");
                    }
                    Files.writeString(
                        combinedModel,
                        combinedSource.toString(),
                        StandardCharsets.UTF_8
                    );
                    ProcessBuilder builder = new ProcessBuilder(
                        "java",
                        "-Djava.awt.headless=true",
                        "-cp",
                        pilotJar.toString(),
                        "org.omg.sysml.interactive.profiler.SysMLInteractiveParsingProfiler",
                        libraryView.path().toAbsolutePath().toString(),
                        combinedModel.toAbsolutePath().toString()
                    );
                    builder.redirectErrorStream(true);
                    Process process = builder.start();
                    StringBuilder output = new StringBuilder();
                    try (var reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                            process.getInputStream()
                        )
                    )) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            output.append(line).append('\n');
                        }
                    }
                    int exitCode = process.waitFor();
                    boolean pilotFailed =
                        output.toString().contains("ERROR:")
                            || output.toString().contains("missing EOF")
                            || output.toString().contains("Couldn't resolve")
                            || output.toString().contains("Exception in thread")
                            || exitCode != 0;
                    if (pilotFailed) {
                        System.err.println(
                            "Pilot validation failed for " + input +
                                ":\n" + output
                        );
                        syntaxErrors++;
                    }
                } finally {
                    Files.deleteIfExists(combinedModel);
                }
            }
        }

        if (!diagnostics.isEmpty()) {
            for (SysMLDiagnostic diagnostic : diagnostics) {
                System.err.println(
                    diagnostic.line() + ":" +
                        diagnostic.character() +
                        " [" + diagnostic.severity() + "] " +
                        diagnostic.message()
                );
            }
        }

        if (syntaxErrors == 0) {
            System.out.println(
                "Valid SysML v2 under Pilot implementation: " +
                    model.allArtifacts().size() +
                    " custom-index artifacts"
            );
        } else {
            System.exit(1);
        }
    }

    private static void runQvt(String[] args)
        throws IOException {
        String input = option(args, "--input");
        String workspace =
            option(args, "--workspace");
        if (input == null) {
            throw new IllegalArgumentException(
                "--input is required"
            );
        }
        boolean dryRun =
            java.util.Arrays.asList(args)
                .contains("--dry-run");
        LifecycleQvtEngine.Result result =
            new LifecycleQvtProgram().execute(
                    new LifecycleStore(
                        workspace == null
                            ? Path.of("lifecycle")
                            : Path.of(workspace)
                    ),
                    Path.of(input),
                    dryRun
                );
        if (!result.successful()) {
            System.err.println(result.diagnostic());
            System.exit(1);
            return;
        }
        System.out.println(
            dryRun
                ? "QVT-O authoring program dry run completed successfully"
                : "QVT-O authoring program completed successfully"
        );
        result.resultEntityRefs().forEach(System.out::println);
    }

    private static void runScript(String[] args)
        throws IOException {
        String input = option(args, "--input");
        String workspace = option(args, "--workspace");
        boolean dryRun =
            java.util.Arrays.asList(args)
                .contains("--dry-run");
        if (input == null) {
            throw new IllegalArgumentException(
                "--input is required"
            );
        }
        LifecycleScript script =
            new LifecycleScriptParser().parse(
                Files.readString(
                    Path.of(input),
                    StandardCharsets.UTF_8
                )
            );
        executeScript(
            script,
            workspace == null
                ? Path.of("lifecycle")
                : Path.of(workspace),
            dryRun
        );
    }

    private static void executeScript(
        LifecycleScript script,
        Path workspace,
        boolean dryRun
    ) {
        if (!script.diagnostics().isEmpty()) {
            script.diagnostics()
                .forEach(System.err::println);
            System.exit(1);
            return;
        }
        LifecycleStore store =
            new LifecycleStore(workspace);
        LifecycleQvtEngine.Result qvto =
            new LifecycleQvtEngine().execute(
                store,
                script.operations(),
                dryRun
            );
        if (!qvto.successful()) {
            System.err.println(qvto.diagnostic());
            System.exit(1);
            return;
        }

        System.out.println(
            dryRun
                ? "Dry run completed successfully"
                : "QVT-O/QVT-R lifecycle completed successfully"
        );
        for (String ref : qvto.resultEntityRefs()) {
            System.out.println(ref);
        }
    }

    private static void runCrud(String[] args)
        throws IOException {
        String subcommand =
            args.length > 1
                ? args[1].toLowerCase()
                : "";
        if (!List.of(
            "create",
            "request",
            "update",
            "delete"
        ).contains(subcommand)) {
            throw new IllegalArgumentException(
                "Usage: crud <create|request|update|delete>"
            );
        }
        String kindText = option(args, "--kind");
        kindText =
            kindText == null
                ? null
                : normalizeKind(kindText);
        String id = option(args, "--id");
        String parentId = option(args, "--parent");
        String name = option(args, "--name");
        String activityId =
            option(args, "--activity");
        String workspace =
            option(args, "--workspace");

        Map<String, String> properties =
            new LinkedHashMap<>();
        for (int index = 2;
             index < args.length - 1;
             index++) {
            String key = args[index];
            if (key.startsWith("--prop:")) {
                properties.put(
                    key.substring("--prop:".length()),
                    args[index + 1]
                );
                index++;
            }
        }
        String operator = subcommand.toUpperCase();
        LifecycleOperation operation =
            new LifecycleOperation(
                operator,
                kindText,
                id,
                parentId,
                name,
                properties,
                1
            );
        LifecycleStore store =
            new LifecycleStore(
                workspace == null
                    ? Path.of("lifecycle")
                    : Path.of(workspace)
            );
        LifecycleQvtEngine.Result qvto =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation)
            );
        if (!qvto.successful()) {
            System.err.println(qvto.diagnostic());
            System.exit(1);
            return;
        }
        for (String ref : qvto.resultEntityRefs()) {
            System.out.println(ref);
        }
    }

    private static void runRelations(String[] args)
        throws IOException {
        String workspace =
            option(args, "--workspace");
        LifecycleStore store =
            new LifecycleStore(
                workspace == null
                    ? Path.of("lifecycle")
                    : Path.of(workspace)
            );
        LifecycleQvtrEngine.Result result =
            new LifecycleQvtrEngine().executeAll(store);
        if (!result.successful()) {
            System.err.println(result.diagnostic());
            System.exit(1);
            return;
        }
        for (String trace : result.traceRefs()) {
            System.out.println(trace);
        }
    }

    private static SysMLModel readModel(Path input)
        throws IOException {
        SysMLModel model = new SysMLModel();
        for (Path path : sysmlFiles(input)) {
            String text = Files.readString(
                path,
                StandardCharsets.UTF_8
            );
            SysMLParser.ParseResult parsed =
                new SysMLParser().parse(
                    path.toUri().toString(),
                    text
                );
            for (Artifact artifact :
                 parsed.model().allArtifacts()) {
                model.addArtifact(artifact);
            }
        }
        return model;
    }

    private static List<SysMLDiagnostic> readDiagnostics(
        Path input
    ) throws IOException {
        List<SysMLDiagnostic> result = new ArrayList<>();
        for (Path path : sysmlFiles(input)) {
            String text = Files.readString(
                path,
                StandardCharsets.UTF_8
            );
            SysMLParser.ParseResult parsed =
                new SysMLParser().parse(
                    path.toUri().toString(),
                    text
                );
            result.addAll(parsed.diagnostics());
        }
        return result;
    }

    private static List<Path> sysmlFiles(Path input)
        throws IOException {
        List<Path> result = new ArrayList<>();
        if (Files.isRegularFile(input)) {
            if (input.getFileName().toString()
                .endsWith(".sysml")) {
                result.add(input);
            }
            return result;
        }
        if (!Files.isDirectory(input)) {
            throw new IllegalArgumentException(
                "Input not found: " + input
            );
        }
        try (var paths = Files.walk(input)) {
            paths
                .filter(Files::isRegularFile)
                .filter(path ->
                    path.getFileName().toString()
                        .endsWith(".sysml"))
                .sorted()
                .forEach(result::add);
        }
        return result;
    }

    private static String option(
        String[] args,
        String name
    ) {
        for (int index = 0;
             index < args.length - 1;
             index++) {
            if (name.equals(args[index])) {
                return args[index + 1];
            }
        }
        return null;
    }

    private static Path resolvePilotLibrary() {
        Path local = Path.of(
            ".build/pilot/SysML-v2-Pilot-Implementation/sysml.library"
        );
        if (Files.isDirectory(local)) {
            return local;
        }
        return Path.of(
            "/tmp/SysML-v2-Pilot-Implementation/sysml.library"
        );
    }

    private static String normalizeKind(String text) {
        String normalized = text.trim().toLowerCase()
            .replace('-', '_')
            .replace(' ', '_');
        return switch (normalized) {
            case "stakeholder_need", "stakeholder" ->
                "STAKEHOLDER_NEED";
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
            case "verification_evidence" ->
                "VERIFICATION_EVIDENCE";
            case "validation_scenario" ->
                "VALIDATION_SCENARIO";
            case "allocation" -> "ALLOCATION";
            case "deployment" -> "DEPLOYMENT";
            case "baseline" -> "BASELINE";
            case "release" -> "RELEASE";
            case "change_request" -> "CHANGE_REQUEST";
            default -> text.toUpperCase();
        };
    }

    private static void printUsage() {
        System.out.println(
            "Usage:\n" +
                "  java -jar sysml-v2-qvt-continuity.jar validate --input battery.sysml " +
                "--pilot-library .build/pilot/SysML-v2-Pilot-Implementation/sysml.library\n" +
                "  java -jar sysml-v2-qvt-continuity.jar qvto --input lifecycle.qvto --workspace . [--dry-run]\n" +
                "  java -jar sysml-v2-qvt-continuity.jar script --input lifecycle.crud-script --workspace . [--dry-run]\n" +
                "  java -jar sysml-v2-qvt-continuity.jar crud <create|request|update|delete> --kind KIND --id ID [--parent ID]\n" +
                "  java -jar sysml-v2-qvt-continuity.jar relations --workspace ."
        );
    }
}
