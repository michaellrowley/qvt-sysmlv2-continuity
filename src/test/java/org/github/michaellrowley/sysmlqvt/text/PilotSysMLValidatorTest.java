package org.github.michaellrowley.sysmlqvt.text;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.BufferedReader;
import java.io.InputStreamReader;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PilotSysMLValidatorTest {
    private static Path pilotLibrary() {
        return Path.of(
            System.getProperty(
                "sysml.pilot.library",
                ".build/pilot/SysML-v2-Pilot-Implementation/sysml.library"
            )
        );
    }

    private record ValidationResult(int exitCode, String output) {
        private boolean successful() {
            return exitCode == 0
                && !output.contains("ERROR:")
                && !output.contains("missing EOF")
                && !output.contains("Couldn't resolve")
                && !output.contains("Exception in thread");
        }
    }

    private static ValidationResult validate(Path file) throws Exception {
        Path jar = Path.of(
            "lib/org.omg.sysml.interactive-0.64.0-SNAPSHOT-all.jar"
        ).toAbsolutePath();
        assertTrue(Files.isRegularFile(jar), "Pilot interactive jar missing: " + jar);

        Path library = pilotLibrary().toAbsolutePath();
        assertTrue(
            Files.isDirectory(library),
            "Pilot library directory missing: " + library
        );

        try (PilotSysMLLibraryView libraryView =
                 PilotSysMLLibraryView.create(library)) {
            Process process = new ProcessBuilder(
                "java",
                "-Djava.awt.headless=true",
                "-cp",
                jar.toString(),
                "org.omg.sysml.interactive.profiler.SysMLInteractiveParsingProfiler",
                libraryView.path().toAbsolutePath().toString(),
                file.toAbsolutePath().toString()
            ).redirectErrorStream(true).start();

            StringBuilder output = new StringBuilder();
            try (BufferedReader reader =
                     new BufferedReader(
                         new InputStreamReader(process.getInputStream())
                     )) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            return new ValidationResult(
                process.waitFor(),
                output.toString()
            );
        }
    }

    @Test
    void pilotAcceptsTemplateBackedLifecycleOutput() throws Exception {
        Path official = Files.createTempFile("lifecycle-template", ".sysml");
        Files.writeString(
            official,
            """
package 'Lifecycle Behavior' {
    private import ScalarValues::*;

    action def GenerateHeaterCommand {
        doc /* Generated from the lifecycle entrypoint template. */
    }
}
"""
        );
        ValidationResult result = validate(official);
        assertTrue(
            result.successful(),
            "Pilot should accept template-backed SysML:\n" + result.output()
        );
    }

    @Test
    void pilotRejectsInvalidStakeholderDialect() throws Exception {
        Path invalid = Files.createTempFile("invalid-sysml", ".sysml");
        Files.writeString(
            invalid,
            "package battery;\nstakeholder need N-BATT-THERMAL;\n"
        );
        ValidationResult result = validate(invalid);

        assertTrue(
            !result.successful(),
            "Pilot should reject the custom stakeholder dialect:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsGroupedGeneratedRequirements() throws Exception {
        Path requirements = Path.of(
            "examples/battery_lifecycle_output/"
                + "system-requirements/definitions.sysml"
        ).toAbsolutePath();
        ValidationResult result = validate(requirements);

        assertTrue(
            result.successful(),
            "Pilot should accept grouped generated requirements:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsGeneratedStateMachineDefinitions() throws Exception {
        Path stateMachines = Path.of(
            "examples/battery_lifecycle_output/"
                + "software-implementation/definitions.sysml"
        ).toAbsolutePath();
        ValidationResult result = validate(stateMachines);

        assertTrue(
            result.successful(),
            "Pilot should accept generated state-machine SysML:\n"
                + result.output()
        );
    }
}
