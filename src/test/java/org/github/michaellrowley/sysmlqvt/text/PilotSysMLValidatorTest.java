package org.github.michaellrowley.sysmlqvt.text;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleOperation;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleQvtEngine;
import org.github.michaellrowley.sysmlqvt.qvt.LifecycleStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PilotSysMLValidatorTest {
    @TempDir
    Path tempDir;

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

    private static ValidationResult validateGeneratedOutput(Path output)
        throws Exception {
        List<Path> files;
        try (var paths = Files.walk(output)) {
            files = paths
                .filter(path ->
                    path.getFileName().toString().endsWith(".sysml"))
                .sorted()
                .toList();
        }
        assertFalse(files.isEmpty(), "No generated SysML files in " + output);

        StringBuilder combinedModel = new StringBuilder();
        for (Path file : files) {
            combinedModel.append(Files.readString(file)).append("\n\n");
        }

        Path combined = Files.createTempFile(
            "generated-lifecycle-model",
            ".sysml"
        );
        try {
            Files.writeString(combined, combinedModel);
            return validate(combined);
        } finally {
            Files.deleteIfExists(combined);
        }
    }

    private static String readGeneratedSysml(Path output) throws Exception {
        List<Path> files;
        try (var paths = Files.walk(output)) {
            files = paths
                .filter(path ->
                    path.getFileName().toString().endsWith(".sysml"))
                .sorted()
                .toList();
        }
        StringBuilder model = new StringBuilder();
        for (Path file : files) {
            model.append(Files.readString(file)).append("\n\n");
        }
        return model.toString();
    }

    private static String lifecycleValue(EObject entity, String featureName) {
        Object value = entity.eGet(
            entity.eClass().getEStructuralFeature(featureName)
        );
        return value == null ? null : String.valueOf(value);
    }

    private static EObject lifecycleEntity(EObject workspace, String id) {
        Object value = workspace.eGet(
            workspace.eClass().getEStructuralFeature("entities")
        );
        if (value instanceof Iterable<?> entities) {
            for (Object candidate : entities) {
                if (candidate instanceof EObject entity
                    && id.equals(lifecycleValue(entity, "id"))) {
                    return entity;
                }
            }
        }
        throw new IllegalArgumentException(
            "Lifecycle entity not found: " + id
        );
    }

    @SuppressWarnings("unchecked")
    private static EObject addLifecycleTrace(
        EObject workspace,
        String id,
        String kind,
        EObject source,
        EObject target
    ) {
        EClass traceType = (EClass) workspace.eClass()
            .getEPackage()
            .getEClassifier("LifecycleTrace");
        EObject trace = traceType.getEPackage()
            .getEFactoryInstance()
            .create(traceType);
        trace.eSet(traceType.getEStructuralFeature("id"), id);
        trace.eSet(traceType.getEStructuralFeature("kind"), kind);
        trace.eSet(traceType.getEStructuralFeature("sourceRef"), source);
        trace.eSet(traceType.getEStructuralFeature("targetRef"), target);
        trace.eSet(traceType.getEStructuralFeature("status"), "active");
        ((org.eclipse.emf.common.util.EList<EObject>) workspace.eGet(
            workspace.eClass().getEStructuralFeature("traces")
        )).add(trace);
        return trace;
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
    void pilotAcceptsTypedLifecycleTracesAndRejectsUnknownTraceKinds()
        throws Exception {
        Path output = tempDir.resolve("typed-lifecycle-traces");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONCERN",
                        "CONCERN-TRACE",
                        null,
                        "Trace concern",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-TRACE",
                        null,
                        "Trace domain",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-TRACE",
                        "DOMAIN-TRACE",
                        "Trace need",
                        Map.of("concern", "CONCERN-TRACE"),
                        3
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        EObject need = lifecycleEntity(store.workspace(), "NEED-TRACE");
        EObject concern = lifecycleEntity(store.workspace(), "CONCERN-TRACE");
        EObject trace = addLifecycleTrace(
            store.workspace(),
            "TRACE-NEED-CONCERN",
            "StakeholderNeedToConcern",
            need,
            concern
        );
        addLifecycleTrace(
            store.workspace(),
            "TRACE-LEGACY",
            "test",
            need,
            concern
        );
        store.writeDerivedFiles(generated.resultEntityRefs());

        String model = readGeneratedSysml(output);
        assertTrue(model.contains(
            "metadata def LifecycleTraceStakeholderNeedToConcern;"));
        assertTrue(model.contains("metadata <'TRACE-NEED-CONCERN'>"));
        assertTrue(model.contains(
            " : LifecycleTraceStakeholderNeedToConcern about "));
        assertTrue(model.contains("metadata def LifecycleTraceTest;"));
        ValidationResult validation = validateGeneratedOutput(output);
        assertTrue(
            validation.successful(),
            "Pilot should accept typed lifecycle traces:\n"
                + validation.output()
        );

        trace.eSet(
            trace.eClass().getEStructuralFeature("sourceRef"),
            concern
        );
        IllegalStateException invalidEndpoints = assertThrows(
            IllegalStateException.class,
            () -> store.writeDerivedFiles(generated.resultEntityRefs())
        );
        assertTrue(invalidEndpoints.getMessage().contains(
            "source kind must be STAKEHOLDER_NEED"
        ));

        trace.eSet(
            trace.eClass().getEStructuralFeature("sourceRef"),
            need
        );
        trace.eSet(
            trace.eClass().getEStructuralFeature("targetRef"),
            need
        );
        IllegalStateException invalidTarget = assertThrows(
            IllegalStateException.class,
            () -> store.writeDerivedFiles(generated.resultEntityRefs())
        );
        assertTrue(invalidTarget.getMessage().contains(
            "target kind must be CONCERN"
        ));

        trace.eSet(
            trace.eClass().getEStructuralFeature("targetRef"),
            concern
        );
        trace.eSet(
            trace.eClass().getEStructuralFeature("kind"),
            "unsupported"
        );
        IllegalStateException unsupportedKind = assertThrows(
            IllegalStateException.class,
            () -> store.writeDerivedFiles(generated.resultEntityRefs())
        );
        assertTrue(unsupportedKind.getMessage().contains(
            "unsupported trace kind"
        ));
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
    void pilotAcceptsGroupedGeneratedRequirementsAndTraceability()
        throws Exception {
        Path output = Path.of(
            "examples/battery_lifecycle_output"
        ).toAbsolutePath();
        String requirements = Files.readString(
            output.resolve("system-requirements/definitions.sysml")
        );
        assertTrue(requirements.contains(
            "requirement def <'REQ-TEMP-RANGE'>"));
        assertTrue(requirements.contains(
                "metadata <'REQ-TEMP-RANGE_conopsRef_CONOPS-BMS-THERMAL'>"));
            assertFalse(requirements.contains("dependency "));
        assertTrue(requirements.contains(
            "private import 'Lifecycle System Architecture'::*;"));
        assertFalse(requirements.contains("attribute conopsRef : String"));

        ValidationResult result = validateGeneratedOutput(output);

        assertTrue(
            result.successful(),
            "Pilot should accept the generated cross-package model:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsNativeDefinitionsAndActionOutput()
        throws Exception {
        Path output = tempDir.resolve("native-architecture");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONOPS",
                        "CONOPS-PILOT",
                        null,
                        "Thermal operations",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-PILOT",
                        null,
                        "ThermalDomain",
                        Map.of("conops", "CONOPS-PILOT"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "SUBSYSTEM",
                        "SUBSYSTEM-PILOT",
                        null,
                        "ThermalSubsystem",
                        Map.of("domain", "DOMAIN-PILOT"),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ALLOCATION",
                        "ALLOCATION-PILOT",
                        null,
                        "ThermalAllocation",
                        Map.of(),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DEPLOYMENT",
                        "DEPLOYMENT-PILOT",
                        null,
                        "ThermalDeployment",
                        Map.of(),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONNECTION",
                        "CONNECTION-PILOT",
                        null,
                        "ThermalConnection",
                        Map.of(),
                        6
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONSTRAINT",
                        "CONSTRAINT-PILOT",
                        null,
                        "TemperatureConstraint",
                        Map.of(
                            "statement",
                            "Temperature must remain below its limit.",
                            "constraint",
                            "temperatureC <= 90.0",
                            "constraint_variables",
                            "temperatureC:Real"
                        ),
                        7
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ENTRYPOINT",
                        "ENTRYPOINT-PILOT",
                        null,
                        "calculate",
                        Map.of(
                            "signature",
                            "calculate(temperatureC: Real, "
                                + "sensorValid: Boolean): Boolean"
                        ),
                        8
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_SUITE",
                        "SUITE-PILOT",
                        null,
                        "Thermal verification suite",
                        Map.of("subject", "DOMAIN-PILOT"),
                        9
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_CASE",
                        "TEST-PILOT",
                        null,
                        "Cold start test",
                        Map.of(
                            "expected", "HEAT",
                            "subject", "DOMAIN-PILOT"
                        ),
                        10
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_PLAN",
                        "PLAN-PILOT",
                        null,
                        "Thermal verification plan",
                        Map.of("subject", "DOMAIN-PILOT"),
                        11
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_EVIDENCE",
                        "EVIDENCE-PILOT",
                        null,
                        "Thermal verification evidence",
                        Map.of(
                            "result", "pass",
                            "evidence", "reports/thermal-run.json"
                        ),
                        12
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VALIDATION_SCENARIO",
                        "VALIDATION-PILOT",
                        null,
                        "Cold-start validation",
                        Map.of("subject", "DOMAIN-PILOT"),
                        13
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String architecture = Files.readString(
            output.resolve("system-architecture/definitions.sysml")
        );
        int domainStart =
            architecture.indexOf("part def <'DOMAIN-PILOT'> ThermalDomain {");
        int subsystemStart =
            architecture.indexOf("part def <'SUBSYSTEM-PILOT'> "
                + "ThermalSubsystem {");
        assertTrue(domainStart >= 0 && subsystemStart > domainStart);
        assertTrue(architecture.substring(domainStart, subsystemStart)
            .contains(
                "part ThermalSubsystem_instance : ThermalSubsystem;"));
        assertTrue(architecture.substring(domainStart, subsystemStart)
            .contains(
                "perform action Thermal_operations_performed : "
                    + "Thermal_operations;"));
        assertFalse(architecture.contains(
            "dependency DOMAIN-PILOT_conopsRef_CONOPS-PILOT"));
        assertFalse(architecture.contains(
            "dependency SUBSYSTEM-PILOT_domainRef_DOMAIN-PILOT"));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept native definitions and action output:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsTypedConnectionsAndInterfaces() throws Exception {
        Path output = tempDir.resolve("typed-connections");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-SOURCE-PORT",
                        null,
                        "SourceAssembly",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-TARGET-PORT",
                        null,
                        "TargetAssembly",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "PORT",
                        "PORT-SOURCE",
                        "DOMAIN-SOURCE-PORT",
                        "sourcePort",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "PORT",
                        "PORT-TARGET",
                        "DOMAIN-TARGET-PORT",
                        "targetPort",
                        Map.of(),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "INTERFACE",
                        "INTERFACE-POWER",
                        null,
                        "PowerInterface",
                        Map.of(
                            "source_port", "PORT-SOURCE",
                            "target_port", "PORT-TARGET"
                        ),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONNECTION",
                        "CONNECTION-TYPED",
                        null,
                        "TypedConnection",
                        Map.of(
                            "source_port", "PORT-SOURCE",
                            "target_port", "PORT-TARGET",
                            "interface", "INTERFACE-POWER"
                        ),
                        6
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONNECTION",
                        "CONNECTION-DIRECT",
                        null,
                        "DirectConnection",
                        Map.of(
                            "source_port", "PORT-SOURCE",
                            "target_port", "PORT-TARGET"
                        ),
                        7
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String architecture = Files.readString(
            output.resolve("system-architecture/definitions.sysml")
        );
        assertTrue(architecture.contains(
            "port sourcePort_usage : sourcePort;"));
        assertTrue(architecture.contains(
            "port targetPort_usage : targetPort;"));
        assertTrue(architecture.contains(
            "end port source : sourcePort;"));
        assertTrue(architecture.contains(
            "end port target : targetPort;"));
        assertTrue(architecture.contains(
            "end source : sourcePort;\n        end target : targetPort;"),
            architecture
        );
        assertTrue(architecture.contains(
            "interface TypedConnection_usage : PowerInterface connect "
                + "SourceAssembly_instance.sourcePort_usage to "
                + "TargetAssembly_instance.targetPort_usage;"));
        assertTrue(architecture.contains(
            "connection DirectConnection_usage : DirectConnection connect "
                + "SourceAssembly_instance.sourcePort_usage to "
                + "TargetAssembly_instance.targetPort_usage;"));
        assertFalse(architecture.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept typed port connections and interfaces:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsNativeAllocationsAndReleaseMetadata() throws Exception {
        Path output = tempDir.resolve("native-allocations");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
                new LifecycleQvtEngine().execute(
                    store,
                    List.of(
                        new LifecycleOperation(
                            "CREATE",
                            "CONOPS",
                            "CONOPS-THERMAL-POWER",
                            null,
                            "ThermalPowerBehavior",
                            Map.of(),
                            1
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "ALLOCATION",
                            "ALLOCATION-ARCHITECTURE",
                            null,
                            "ArchitectureAllocation",
                            Map.of(),
                            2
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "DOMAIN",
                            "DOMAIN-THERMAL-POWER",
                            null,
                            "ThermalPowerDomain",
                            Map.of(
                                "conops", "CONOPS-THERMAL-POWER",
                                "allocation", "ALLOCATION-ARCHITECTURE"
                            ),
                            3
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "SUBSYSTEM",
                            "SUBSYSTEM-THERMAL-CONTROL",
                            null,
                            "ThermalControlSubsystem",
                            Map.of(
                                "domain", "DOMAIN-THERMAL-POWER",
                                "allocation", "ALLOCATION-ARCHITECTURE"
                            ),
                            4
                        ),
                        new LifecycleOperation(
                            "IMPLEMENT_STATE_MACHINE",
                            "CPP_IMPLEMENTATION",
                            "CPP-THERMAL-CONTROLLER",
                            null,
                            "ThermalController",
                            Map.of(
                                "language", "c++20",
                                "functionName", "thermal_controller",
                                "outputType", "ControllerState",
                                "inputParameters", "requestedPower:Real",
                                "initialState", "OFF",
                                "outputStates", "OFF\nON",
                                "transitionRules",
                                "OFF -> ON when requestedPower > 0.0"
                            ),
                            5
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "BUILD_TARGET",
                            "BUILD-TARGET-THERMAL",
                            null,
                            "ThermalBuildTarget",
                            Map.of(
                                "cpp_implementation", "CPP-THERMAL-CONTROLLER",
                                "allocation", "ALLOCATION-ARCHITECTURE"
                            ),
                            6
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "BUILD_TARGET",
                            "BUILD-TARGET-UNALLOCATED",
                            null,
                            "UnallocatedBuildTarget",
                            Map.of(
                                "cpp_implementation",
                                "CPP-THERMAL-CONTROLLER"
                            ),
                            7
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "DEPLOYMENT",
                            "DEPLOYMENT-THERMAL",
                            null,
                            "ThermalDeployment",
                            Map.of(),
                            8
                        ),
                        new LifecycleOperation(
                            "CREATE",
                            "RELEASE",
                            "RELEASE-THERMAL",
                            null,
                            "ThermalRelease",
                            Map.of(
                                "build_target", "BUILD-TARGET-THERMAL",
                                "deployment", "DEPLOYMENT-THERMAL"
                            ),
                            9
                        )
                    )
                );
        assertTrue(generated.successful(), generated.diagnostic());

        String architecture = Files.readString(
                output.resolve("system-architecture/definitions.sysml")
        );
        String implementation = Files.readString(
                output.resolve("software-implementation/definitions.sysml")
        );
        String release = Files.readString(
                output.resolve("release/definitions.sysml")
        );
        assertTrue(architecture.contains(
                "allocation def <'ALLOCATION-ARCHITECTURE'> "
                    + "ArchitectureAllocation {"));
        assertTrue(architecture.contains(
                " : ArchitectureAllocation allocate "
                    + "ThermalPowerDomain_instance.ThermalPowerBehavior_performed "
                    + "to ThermalPowerDomain_instance;"));
        assertTrue(architecture.contains(
                " : ArchitectureAllocation allocate "
                    + "ThermalPowerDomain_instance.ThermalPowerBehavior_performed "
                    + "to ThermalPowerDomain_instance."
                    + "ThermalControlSubsystem_instance;"));
        assertFalse(architecture.contains("dependency "));
        assertTrue(
                implementation.contains(
                    "state CPP_THERMAL_CONTROLLER_allocation_source_BUILD_TARGET_THERMAL "
                        + ": CPP_THERMAL_CONTROLLER;"
                ),
            implementation
        );
        assertTrue(implementation.contains(
                " : ArchitectureAllocation allocate "
                    + "CPP_THERMAL_CONTROLLER_allocation_source_BUILD_TARGET_THERMAL "
                    + "to ThermalBuildTarget_instance;"));
        assertTrue(implementation.contains(
                "allocation BUILD_TARGET_UNALLOCATED_allocation_"
                    + "CPP_THERMAL_CONTROLLER_to_BUILD_TARGET_UNALLOCATED "
                    + "allocate CPP_THERMAL_CONTROLLER_allocation_source_"
                    + "BUILD_TARGET_UNALLOCATED to "
                    + "UnallocatedBuildTarget_instance;"));
        assertFalse(implementation.contains("dependency "));
        assertTrue(release.contains(
                ": ThermalRelease about ThermalBuildTarget_instance;"));
        assertTrue(release.contains(
                ": ThermalRelease about ThermalDeployment;"));
        assertFalse(release.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
                result.successful(),
                "Pilot should accept native allocations and release metadata:\n"
                    + result.output()
        );
    }

    @Test
    void pilotAcceptsTypedLifecycleRelationshipMetadata() throws Exception {
        Path output = tempDir.resolve("typed-lifecycle-relationships");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONCERN",
                        "CONCERN-THERMAL",
                        null,
                        "ThermalConcern",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-THERMAL",
                        null,
                        "ThermalNeed",
                        Map.of("concern", "CONCERN-THERMAL"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CHANGE_REQUEST",
                        "CHANGE-THERMAL-1",
                        null,
                        "ThermalChangeRequest",
                        Map.of("concern", "CONCERN-THERMAL"),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CHANGE_REQUEST",
                        "CHANGE-THERMAL-2",
                        null,
                        "ThermalFollowupChangeRequest",
                        Map.of(
                            "concern", "CONCERN-THERMAL",
                            "change_request", "CHANGE-THERMAL-1"
                        ),
                        4
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "STAKEHOLDER_NEED",
                        "NEED-THERMAL",
                        null,
                        "ThermalNeed",
                        Map.of("change_request", "CHANGE-THERMAL-1"),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONOPS",
                        "CONOPS-THERMAL",
                        null,
                        "ThermalOperations",
                        Map.of("stakeholder_needs", "NEED-THERMAL"),
                        6
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-THERMAL",
                        null,
                        "ThermalRequirement",
                        Map.of("conops", "CONOPS-THERMAL"),
                        7
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "RELEASE",
                        "RELEASE-THERMAL",
                        null,
                        "ThermalRelease",
                        Map.of(
                            "conops", "CONOPS-THERMAL",
                            "requirement", "REQ-THERMAL"
                        ),
                        8
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "BASELINE",
                        "BASELINE-THERMAL",
                        null,
                        "ThermalBaseline",
                        Map.of(
                            "conops", "CONOPS-THERMAL",
                            "release", "RELEASE-THERMAL",
                            "requirement", "REQ-THERMAL"
                        ),
                        9
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "RELEASE",
                        "RELEASE-THERMAL",
                        null,
                        "ThermalRelease",
                        Map.of("baseline", "BASELINE-THERMAL"),
                        10
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-THERMAL",
                        null,
                        "ThermalDomain",
                        Map.of("conops", "CONOPS-THERMAL"),
                        11
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "SUBSYSTEM",
                        "SUBSYSTEM-THERMAL",
                        null,
                        "ThermalSubsystem",
                        Map.of(
                            "domain", "DOMAIN-THERMAL",
                            "conops", "CONOPS-THERMAL"
                        ),
                        12
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String model = readGeneratedSysml(output);
        assertTrue(model.contains(
            "metadata <'NEED-THERMAL_concernRef_CONCERN-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'CHANGE-THERMAL-1_concernRef_CONCERN-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'NEED-THERMAL_changeRequestRef_CHANGE-THERMAL-1'>"));
        assertTrue(model.contains(
            "metadata <'CONOPS-THERMAL_stakeholderNeedRefs_NEED-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'REQ-THERMAL_conopsRef_CONOPS-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'RELEASE-THERMAL_conopsRef_CONOPS-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'BASELINE-THERMAL_conopsRef_CONOPS-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'BASELINE-THERMAL_releaseRef_RELEASE-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'RELEASE-THERMAL_requirementRef_REQ-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'BASELINE-THERMAL_requirementRef_REQ-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'RELEASE-THERMAL_baselineRef_BASELINE-THERMAL'>"));
        assertTrue(model.contains(
            "metadata <'CHANGE-THERMAL-2_changeRequestRef_CHANGE-THERMAL-1'>"));
        assertTrue(model.contains(" : LifecycleConcernReference about "));
        assertTrue(model.contains(
            " : LifecycleConopsStakeholderNeed about "));
        assertTrue(model.contains(
            " : LifecycleOperationalContext about "));
        assertTrue(model.contains(
            " : LifecycleBaselineReleaseReference about "));
        assertTrue(model.contains(
            " : LifecycleReleaseBaselineReference about "));
        assertTrue(model.contains(
            " : LifecycleReleaseRequirementReference about "));
        assertTrue(model.contains(
            " : LifecycleBaselineRequirementReference about "));
        assertTrue(model.contains(
            " : LifecycleChangeRequestLineage about "));
        assertTrue(model.contains(
            " : LifecycleNeedChangeRequestReference about "));
        assertTrue(model.lines().anyMatch(line ->
            line.contains(" : LifecycleOperationalContext about ")
                && line.contains(", ")
                && line.endsWith(";")
        ));
        assertFalse(model.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept typed lifecycle relationship metadata:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsRequirementSubjectsAndDerivations()
        throws Exception {
        Path output = tempDir.resolve("requirement-derivation");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-PILOT",
                        null,
                        "Stakeholder need",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-PILOT",
                        null,
                        "Temperature requirement",
                        Map.of("stakeholder_needs", "NEED-PILOT"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-PILOT",
                        null,
                        "Thermal domain",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "SUBSYSTEM",
                        "SUBSYSTEM-PILOT",
                        null,
                        "Thermal subsystem",
                        Map.of("domain", "DOMAIN-PILOT"),
                        4
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "REQUIREMENT",
                        "REQ-PILOT",
                        null,
                        null,
                        Map.of(
                            "domain", "DOMAIN-PILOT",
                            "subsystem", "SUBSYSTEM-PILOT"
                        ),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-CHILD",
                        null,
                        "Derived requirement",
                        Map.of(),
                        6
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "REQUIREMENT",
                        "REQ-CHILD",
                        null,
                        null,
                        Map.of("requirement", "REQ-PILOT"),
                        7
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-SUBSYSTEM",
                        null,
                        "Subsystem requirement",
                        Map.of(),
                        8
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "REQUIREMENT",
                        "REQ-SUBSYSTEM",
                        null,
                        null,
                        Map.of("subsystem", "SUBSYSTEM-PILOT"),
                        9
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String stakeholderNeeds = Files.readString(
            output.resolve("stakeholder-needs/definitions.sysml")
        );
        String requirements = Files.readString(
            output.resolve("system-requirements/definitions.sysml")
        );
        assertTrue(stakeholderNeeds.contains(
            "concern Stakeholder_need_usage : Stakeholder_need;"));
        assertTrue(requirements.contains(
            "requirement Temperature_requirement_usage : "
                + "Temperature_requirement;"));
        assertTrue(requirements.contains("subject domainSubject_"));
        assertTrue(requirements.contains(
            "subject subsystemSubject_SUBSYSTEM_PILOT :"));
        assertTrue(requirements.contains(
            "metadata def LifecycleRequirementSubsystemSubject;"));
        assertTrue(requirements.contains(
            " : LifecycleRequirementSubsystemSubject about "));
        assertTrue(requirements.contains(
            "private import RequirementDerivation::*;"));
        assertTrue(requirements.contains("#derivation connection"));
        assertTrue(requirements.contains(
            "end #original ::> Stakeholder_need_usage;"));
        assertTrue(requirements.contains(
            "end #derive ::> Temperature_requirement_usage;"));
        assertTrue(requirements.contains(
            "end #original ::> Temperature_requirement_usage;"));
        assertTrue(requirements.contains(
            "end #derive ::> Derived_requirement_usage;"));
        assertFalse(requirements.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept generated requirement subjects and "
                + "derivations:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsBehaviorAndEntrypointSatisfaction()
        throws Exception {
        Path output = tempDir.resolve("action-satisfaction");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-SATISFACTION",
                        null,
                        "Thermal domain",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "SUBSYSTEM",
                        "SUBSYSTEM-SATISFACTION",
                        null,
                        "Thermal subsystem",
                        Map.of("domain", "DOMAIN-SATISFACTION"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-SATISFACTION",
                        null,
                        "Thermal requirement",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "BEHAVIOR",
                        "BEHAVIOR-SATISFACTION",
                        null,
                        "Control behavior",
                        Map.of(
                            "requirement", "REQ-SATISFACTION",
                            "subsystem", "SUBSYSTEM-SATISFACTION"
                        ),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ENTRYPOINT",
                        "ENTRYPOINT-SATISFACTION",
                        null,
                        "Execute command",
                        Map.of(
                            "requirement",
                            "REQ-SATISFACTION",
                            "behavior",
                            "BEHAVIOR-SATISFACTION",
                            "subsystem",
                            "SUBSYSTEM-SATISFACTION"
                        ),
                        5
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String behavior = Files.readString(
            output.resolve(
                "subsystem-detailed-design/definitions.sysml"
            )
        );
        String entrypoint = Files.readString(
            output.resolve("software-detailed-design/definitions.sysml")
        );
        String architecture = Files.readString(
            output.resolve("system-architecture/definitions.sysml")
        );
        assertTrue(behavior.contains(
            "action Control_behavior_usage : Control_behavior;"));
        assertTrue(behavior.contains(
            "satisfy requirement BEHAVIOR_SATISFACTION_satisfies_"
                + "REQ_SATISFACTION : Thermal_requirement by "
                + "Control_behavior_usage;"));
        assertTrue(entrypoint.contains(
            "action Execute_command_usage : Execute_command;"));
        assertTrue(entrypoint.contains(
            "satisfy requirement ENTRYPOINT_SATISFACTION_satisfies_"
                + "REQ_SATISFACTION : Thermal_requirement by "
                + "Execute_command_usage;"));
        assertTrue(entrypoint.contains(
            "perform action Control_behavior_performed : Control_behavior;"));
        assertTrue(architecture.contains(
            "perform action Control_behavior_performed_by_"
                + "SUBSYSTEM_SATISFACTION : Control_behavior;"));
        assertTrue(architecture.contains(
            "perform action Execute_command_performed_by_"
                + "SUBSYSTEM_SATISFACTION : Execute_command;"));
        assertFalse(behavior.contains("dependency "));
        assertFalse(entrypoint.contains("dependency "));
        assertFalse(architecture.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept behavior and entrypoint satisfaction:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsVerificationObjectivesForRequirements()
        throws Exception {
        Path output = tempDir.resolve("verification-objectives");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-VERIFY",
                        null,
                        "Verification requirement",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONOPS",
                        "CONOPS-VERIFY",
                        null,
                        "Verification operations",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ENTRYPOINT",
                        "ENTRYPOINT-VERIFY",
                        null,
                        "Verification entrypoint",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_SUITE",
                        "SUITE-VERIFY",
                        null,
                        "System test suite",
                        Map.of(
                            "requirement", "REQ-VERIFY",
                            "entrypoint", "ENTRYPOINT-VERIFY"
                        ),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_CASE",
                        "CASE-VERIFY",
                        null,
                        "Cold-start test",
                        Map.of(
                            "requirement", "REQ-VERIFY",
                            "test_suite", "SUITE-VERIFY",
                            "entrypoint", "ENTRYPOINT-VERIFY"
                        ),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_PLAN",
                        "PLAN-VERIFY",
                        null,
                        "Verification plan",
                        Map.of("requirement", "REQ-VERIFY"),
                        6
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_EVIDENCE",
                        "EVIDENCE-VERIFY",
                        null,
                        "Verification evidence",
                        Map.of(
                            "result", "pass",
                            "evidence", "reports/verification.json",
                            "verification_plan", "PLAN-VERIFY",
                            "test_case", "CASE-VERIFY"
                        ),
                        7
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VALIDATION_SCENARIO",
                        "VALIDATION-VERIFY",
                        null,
                        "Validation scenario",
                        Map.of(
                            "conops", "CONOPS-VERIFY",
                            "requirement", "REQ-VERIFY"
                        ),
                        8
                    ),
                    new LifecycleOperation(
                        "UPDATE",
                        "VALIDATION_SCENARIO",
                        "VALIDATION-VERIFY",
                        null,
                        null,
                        Map.of("expected", "criteria met"),
                        9
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String componentVerification = Files.readString(
            output.resolve("component-verification/definitions.sysml")
        );
        String systemVerification = Files.readString(
            output.resolve("system-verification/definitions.sysml")
        );
        String systemValidation = Files.readString(
            output.resolve("system-validation/definitions.sysml")
        );
        String verifyObjective =
            "verify requirement : Verification_requirement;";
        assertTrue(
            componentVerification.indexOf(verifyObjective)
                != componentVerification.lastIndexOf(verifyObjective)
        );
        assertTrue(systemVerification.contains(
            verifyObjective));
        assertTrue(componentVerification.contains(
            "private import 'Lifecycle System Requirements'::*;"));
        assertTrue(systemVerification.contains(
            "private import 'Lifecycle System Requirements'::*;"));
        assertTrue(componentVerification.contains(
            "verification Cold_start_test_in_suite : Cold_start_test;"));
        assertTrue(componentVerification.contains(
            "perform action Verification_entrypoint_performed"));
        assertTrue(componentVerification.contains(
            "perform action Verification_entrypoint_performed_2"));
        assertFalse(componentVerification.contains(
            "dependency CASE_VERIFY_testSuiteRef_SUITE_VERIFY"));
        assertTrue(systemVerification.contains(
            " : Verification_evidence about Verification_plan_usage;"));
        assertTrue(systemVerification.contains(
            " : Verification_evidence about Cold_start_test_usage;"));
        assertTrue(systemVerification.contains(
            "private import 'Lifecycle Component Verification'::*;"));
        assertTrue(systemValidation.contains(
            "perform action Verification_operations_performed : "
                + "Verification_operations;"));
        assertTrue(
            systemValidation.contains(verifyObjective),
            systemValidation
        );
        assertTrue(systemValidation.contains(
            "attribute expectedOutcome : String = \"criteria met\";"));
        assertFalse(systemValidation.contains("verify action"));
        assertTrue(systemValidation.contains(
            "private import 'Lifecycle Concept Of Operations'::*;"));
        assertFalse(systemVerification.contains("dependency "));
        assertFalse(systemValidation.contains("dependency "));
        assertFalse(componentVerification.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept verification objectives:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsConstraintAssociationInsideRequirement()
        throws Exception {
        Path output = tempDir.resolve("constraint-association");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-CONSTRAINT",
                        null,
                        "Thermal requirement",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONSTRAINT",
                        "CNST-REQ",
                        null,
                        "Temperature limit",
                        Map.of(
                            "constraint",
                            "temperatureC <= 90.0",
                            "constraint_variables",
                            "temperatureC:Real",
                            "requirement",
                            "REQ-CONSTRAINT"
                        ),
                        2
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        Object rawEntities = store.workspace().eGet(
            store.workspace().eClass().getEStructuralFeature("entities")
        );
        EObject constraint = ((List<?>) rawEntities).stream()
            .filter(EObject.class::isInstance)
            .map(EObject.class::cast)
            .filter(entity ->
                "CNST-REQ".equals(
                    entity.eGet(
                        entity.eClass().getEStructuralFeature("id")
                    )
                )
            )
            .findFirst()
            .orElseThrow();
        constraint.eSet(
            constraint.eClass().getEStructuralFeature("activityId"),
            "external-constraints"
        );
        store.save();
        store.writeDerivedFiles(generated.resultEntityRefs());

        String requirements = Files.readString(
            output.resolve("system-requirements/definitions.sysml")
        );
        String constraints = Files.readString(
            output.resolve("external-constraints/definitions.sysml")
        );
        assertTrue(requirements.contains(
            "require constraint Temperature_limit_required : "
                + "Temperature_limit;"));
        assertTrue(requirements.contains(
            "private import 'Lifecycle External Constraints'::*;"));
        assertTrue(constraints.contains(
            "constraint def <'CNST-REQ'> Temperature_limit"));
        assertFalse(requirements.contains("dependency "));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept a requirement's typed constraint:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsDeclaredTypesAcrossActionsConstraintsAndStateMachines()
        throws Exception {
        Path output = tempDir.resolve("typed-lifecycle");
        LifecycleStore store = new LifecycleStore(output);
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DATA_TYPE",
                        "TYPE-NUMERIC-VALUE",
                        null,
                        "NumericValue",
                        Map.of("base_type", "Real"),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DATA_TYPE",
                        "TYPE-THERMAL-VALUE",
                        null,
                        "ThermalValue",
                        Map.of("base_type_ref", "TYPE-NUMERIC-VALUE"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ENTRYPOINT",
                        "ENTRYPOINT-THERMAL-VALUE",
                        null,
                        "setThermalValue",
                        Map.of(
                            "signature",
                            "setThermalValue(target:ThermalValue)"
                                + ":ThermalValue"
                        ),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONSTRAINT",
                        "CONSTRAINT-THERMAL-VALUE",
                        null,
                        "ThermalValueConstraint",
                        Map.of(
                            "constraint",
                            "thermalValue > 0.0",
                            "constraint_variables",
                            "thermalValue:ThermalValue"
                        ),
                        4
                    ),
                    new LifecycleOperation(
                        "IMPLEMENT_STATE_MACHINE",
                        "CPP_IMPLEMENTATION",
                        "STATE-MACHINE-THERMAL-VALUE",
                        null,
                        "ThermalStateMachine",
                        Map.of(
                            "language", "c++20",
                            "functionName", "thermal_command",
                            "outputType", "ThermalCommand",
                            "output_type_ref", "TYPE-THERMAL-VALUE",
                            "entrypoint", "ENTRYPOINT-THERMAL-VALUE",
                            "inputParameters", "target:ThermalValue",
                            "initialState", "OFF",
                            "fallbackState", "SAFE_OFF",
                            "outputStates", "OFF\nON\nSAFE_OFF",
                            "transitionRules",
                                "OFF -> ON when target > 0.0"
                        ),
                        5
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        String dataTypes = Files.readString(
            output.resolve(
                "subsystem-detailed-design/definitions.sysml"
            )
        );
        String entrypoints = Files.readString(
            output.resolve("software-detailed-design/definitions.sysml")
        );
        String requirements = Files.readString(
            output.resolve("system-requirements/definitions.sysml")
        );
        String implementation = Files.readString(
            output.resolve("software-implementation/definitions.sysml")
        );
        Path cppDirectory = output.resolve(
            "software-implementation/cpp_implementation"
        );
        String cppHeader;
        String cppSource;
        try (var headers = Files.list(cppDirectory)) {
            Path header = headers
                .filter(path ->
                    path.getFileName().toString().endsWith(".hpp"))
                .findFirst()
                .orElseThrow();
            cppHeader = Files.readString(header);
        }
        try (var sources = Files.list(cppDirectory)) {
            Path source = sources
                .filter(path ->
                    path.getFileName().toString().endsWith(".cpp"))
                .findFirst()
                .orElseThrow();
            cppSource = Files.readString(source);
        }
        assertTrue(dataTypes.contains(
            "attribute def <'TYPE-NUMERIC-VALUE'> NumericValue :> Real"));
        assertTrue(dataTypes.contains(
            "attribute def <'TYPE-THERMAL-VALUE'> ThermalValue :> NumericValue"));
        assertTrue(entrypoints.contains(
            "private import 'Lifecycle Subsystem Detailed Design'::*;"));
        assertTrue(entrypoints.contains(
            "in attribute target : ThermalValue;"));
        assertTrue(entrypoints.contains(
            "out attribute result : ThermalValue;"));
        assertTrue(requirements.contains(
            "attribute thermalValue : ThermalValue;"));
        assertTrue(requirements.contains(
            "private import 'Lifecycle Subsystem Detailed Design'::*;"));
        assertTrue(implementation.contains(
            "out attribute result : ThermalValue;"));
        assertTrue(implementation.contains(
            "private import 'Lifecycle Subsystem Detailed Design'::*;"));
        assertTrue(implementation.contains(
            "perform action setThermalValue_performed : setThermalValue;"));
        assertFalse(implementation.contains(
            "dependency STATE-MACHINE-THERMAL-VALUE_entrypointRef_"
                + "ENTRYPOINT-THERMAL-VALUE"));
        assertTrue(implementation.contains(
            "transition first OFF if not (target > 0.0) "
                + "then SAFE_OFF;"));
        assertTrue(implementation.contains(
            "transition first ON then SAFE_OFF;"));
        assertFalse(implementation.contains(
            "enum def ThermalCommand"));
        assertTrue(cppHeader.contains(
            "ThermalCommand thermal_command(double target);"));
        assertTrue(cppSource.contains("return state_;"));
        assertFalse(cppSource.contains(
            "state_ = ThermalCommand::SAFE_OFF;"));

        ValidationResult result = validateGeneratedOutput(output);
        assertTrue(
            result.successful(),
            "Pilot should accept custom typed lifecycle output:\n"
                + result.output()
        );
    }

    @Test
    void pilotAcceptsIdTaggedCrossPackageDependencies() throws Exception {
        Path model = Files.createTempFile(
            "id-tagged-cross-package-dependency",
            ".sysml"
        );
        Files.writeString(
            model,
            """
package 'Lifecycle Architecture' {
    part def <'SUB-THERMAL'> ThermalSubsystem;
    state def <'SM-HEATER'> HeaterMachine {
        state IDLE;
    }
}

package 'Lifecycle Requirements' {
    private import 'Lifecycle Architecture'::*;

    requirement def <'REQ-TEMP-RANGE'> TemperatureRequirement {
        require constraint { true }
    }

    dependency architectureTrace
        from TemperatureRequirement to ThermalSubsystem;
}
"""
        );
        ValidationResult result = validate(model);

        assertTrue(
            result.successful(),
            "Pilot should accept ID tags and cross-package dependencies:\n"
                + result.output()
        );
    }
}
