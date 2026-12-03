package org.github.michaellrowley.sysmlqvt.qvt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.eclipse.emf.ecore.EObject;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LifecycleScriptTest {
    @TempDir
    Path tempDir;

    @Test
    void parsesSemanticStateMachine() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "State machine" {
state_machine SM-TEST for ENTRY-TEST in c++20 {
    function test_entrypoint
    input value : Real
    input enabled : Boolean
    output Result
    state READY
    state SAFE_OFF
    initial SAFE_OFF
    transition SAFE_OFF -> READY when enabled and value > 0.0
    transition READY -> SAFE_OFF when not enabled
}
}
""");
        assertTrue(script.diagnostics().isEmpty(),
            script.diagnostics().toString());
        LifecycleOperation operation =
            script.operations().get(0);
        assertTrue("IMPLEMENT_STATE_MACHINE".equals(operation.operator()));
        assertTrue("test_entrypoint".equals(
            operation.property("functionName")));
        assertTrue("value:Real\nenabled:Boolean".equals(
            operation.property("inputParameters")));
        assertTrue(operation.property("transitionRules")
            .contains("SAFE_OFF -> READY when enabled and value > 0.0"));
    }

    @Test
    void parsesCrudLifecycleScript() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "Battery" {
create concern CONCERN-BMS {
    name = "Battery concern"
}
create stakeholder_need NEED-BMS {
    concern = $CONCERN-BMS
}
create conops CONOPS-BMS {
    stakeholder_needs = [$NEED-BMS]
}
create domain DOMAIN-BMS {
    conops = $CONOPS-BMS
}
create subsystem SUB-BMS {
    domain = $DOMAIN-BMS
}
create requirement REQ-FORMAL {
    statement = "Keep temperature in range."
    constraint = "temperatureC >= 20.0 and temperatureC <= 30.0"
    constraint_variables = "temperatureC:Real"
}
validate
}
""");

        assertTrue(script.diagnostics().isEmpty(),
            script.diagnostics().toString());
        assertTrue(script.operations().size() >= 6);
        assertTrue(script.operations().stream()
            .anyMatch(operation ->
                "CREATE".equals(operation.operator())));
        assertTrue(script.operations().stream()
            .anyMatch(operation ->
                "VALIDATE".equals(operation.operator())));
        LifecycleOperation requirement = script.operations().stream()
            .filter(operation ->
                "REQ-FORMAL".equals(operation.id()))
            .findFirst()
            .orElseThrow();
        assertEquals(
            "temperatureC >= 20.0 and temperatureC <= 30.0",
            requirement.property("constraint")
        );
        assertEquals(
            "temperatureC:Real",
            requirement.property("constraint_variables")
        );
    }

    @Test
    void usesStageSpecificQvtOperations() {
        Path operations =
            Path.of("qvt/operations");

        assertFalse(
            Files.exists(Path.of("qvt/LifecycleCrud.qvto")),
            "LifecycleCrud.qvto must not be a monolithic dispatcher"
        );
        assertTrue(Files.isRegularFile(
            operations.resolve("StakeholderNeedsCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("SystemArchitectureCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("RequirementsCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("DetailedDesignCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("SoftwareImplementationCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("VerificationCrud.qvto")));
        assertTrue(Files.isRegularFile(
            operations.resolve("ReleaseValidationCrud.qvto")));

        Path relations =
            Path.of("qvt/relations");
        assertFalse(
            Files.exists(
                Path.of("qvt/LifecycleTraceability.qvtr")
            ),
            "LifecycleTraceability.qvtr must be split by stage"
        );
        assertTrue(Files.isRegularFile(
            relations.resolve("StakeholderNeeds.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("ConopsValidation.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("SystemArchitecture.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("Requirements.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("DetailedDesign.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("SoftwareImplementation.qvtr")));
        assertTrue(Files.isRegularFile(
            relations.resolve("VerificationRelease.qvtr")));
    }

    @Test
    void loadsAndExecutesEveryStageQvtOperation() {
        List<LifecycleOperation> operations = List.of(
            operation("CREATE", "CONCERN", "CONCERN-TEST"),
            operation("CREATE", "CONOPS", "CONOPS-TEST"),
            operation("CREATE", "DOMAIN", "DOMAIN-TEST"),
            operation("CREATE", "REQUIREMENT", "REQ-TEST"),
            operation("CREATE", "BEHAVIOR", "BEH-TEST"),
            new LifecycleOperation(
                "IMPLEMENT_STATE_MACHINE",
                "CPP_IMPLEMENTATION",
                "CPP-TEST",
                null,
                "Semantic implementation",
                java.util.Map.of(
                    "language",
                    "c++20",
                    "functionName",
                    "test_entrypoint",
                    "outputType",
                    "Result",
                    "initialState",
                    "SAFE_OFF",
                    "inputParameters",
                    "value:Real",
                    "outputStates",
                    "READY\nSAFE_OFF",
                    "transitionRules",
                    "SAFE_OFF -> READY when value > 0"
                ),
                1
            ),
            operation("CREATE", "TEST_CASE", "TC-TEST"),
            operation("CREATE", "RELEASE", "REL-TEST")
        );

        for (LifecycleOperation operation : operations) {
            LifecycleStore store =
                new LifecycleStore(
                    tempDir.resolve(
                        "stage-" +
                            operation.kind().toLowerCase()
                    )
                );
            LifecycleQvtEngine.Result result =
                new LifecycleQvtEngine().execute(
                    store,
                    List.of(operation)
                );
            assertTrue(
                result.successful(),
                operation.kind() + ": " + result.diagnostic()
            );
        }
    }

    @Test
    void performsCrudThroughNamedStageMappings() {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("crud"));

        LifecycleQvtEngine.Result created =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    operation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-CRUD"
                    )
                )
            );
        assertTrue(created.successful(), created.diagnostic());

        LifecycleQvtEngine.Result read =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation(
                    "REQUEST",
                    "STAKEHOLDER_NEED",
                    "NEED-CRUD"
                ))
            );
        assertTrue(read.successful(), read.diagnostic());
        assertTrue(read.resultEntityRefs().contains("NEED-CRUD"));

        LifecycleQvtEngine.Result updated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation(
                    "UPDATE",
                    "STAKEHOLDER_NEED",
                    "NEED-CRUD"
                ))
            );
        assertTrue(updated.successful(), updated.diagnostic());

        LifecycleQvtEngine.Result deleted =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation(
                    "DELETE",
                    "STAKEHOLDER_NEED",
                    "NEED-CRUD"
                ))
            );
        assertTrue(deleted.successful(), deleted.diagnostic());

        LifecycleQvtEngine.Result afterDelete =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation(
                    "REQUEST",
                    "STAKEHOLDER_NEED",
                    "NEED-CRUD"
                ))
            );
        assertTrue(afterDelete.successful(),
            afterDelete.diagnostic());
        assertTrue(afterDelete.resultEntityRefs().isEmpty());
    }

    @Test
    void preservesFormalRequirementConstraintsAcrossCrud() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("requirement-constraints"));
        LifecycleOperation create = new LifecycleOperation(
            "CREATE",
            "REQUIREMENT",
            "REQ-CONSTRAINT",
            null,
            "Temperature range",
            java.util.Map.of(
                "constraint",
                "temperatureC >= 20.0 and temperatureC <= 30.0",
                "constraint_variables",
                "temperatureC:Real"
            ),
            1
        );
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        LifecycleQvtEngine.Result created =
            engine.execute(store, List.of(create));
        assertTrue(created.successful(), created.diagnostic());

        LifecycleQvtEngine.Result updated = engine.execute(
            store,
            List.of(new LifecycleOperation(
                "UPDATE",
                "REQUIREMENT",
                "REQ-CONSTRAINT",
                null,
                "Updated temperature range",
                java.util.Map.of(),
                2
            ))
        );
        assertTrue(updated.successful(), updated.diagnostic());

        EObject activeRequirement = eobjects(store.workspace(), "entities")
            .stream()
            .filter(entity ->
                "Requirement".equals(entity.eClass().getName())
                    && "REQ-CONSTRAINT".equals(
                        entityString(entity, "id"))
                    && "active".equals(
                        entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
        assertEquals(
            "temperatureC >= 20.0 and temperatureC <= 30.0",
            entityString(activeRequirement, "constraintExpression")
        );
        assertEquals(
            "temperatureC:Real",
            entityString(activeRequirement, "constraintVariables")
        );
        String definitions = Files.readString(
            tempDir.resolve(
                "requirement-constraints/system-requirements/"
                    + "definitions.sysml"
            )
        );
        String declaration = "requirement def <'REQ-CONSTRAINT'>";
        assertTrue(definitions.contains(
            declaration + " Updated_temperature_range"));
        assertEquals(
            definitions.indexOf(declaration),
            definitions.lastIndexOf(declaration)
        );
    }

    @Test
    void qvtrOwnsMissingPrerequisiteTraceability() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("orphan"));
        LifecycleOperation operation =
            new LifecycleOperation(
                "CREATE",
                "SUBSYSTEM",
                "SUB-ORPHAN",
                null,
                "Orphan subsystem",
                java.util.Map.of(),
                2
            );

        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation)
            );

        assertTrue(result.successful());

        String stakeholderNeeds =
            Files.readString(
                Path.of("qvt/relations/StakeholderNeeds.qvtr")
            );
        String requirements =
            Files.readString(
                Path.of("qvt/relations/Requirements.qvtr")
            );
        String implementation =
            Files.readString(
                Path.of("qvt/relations/SoftwareImplementation.qvtr")
            );
        assertTrue(
            stakeholderNeeds.contains("StakeholderNeedToConcern"));
        assertTrue(
            requirements.contains("RequirementToDomainOrSubsystem"));
        assertTrue(
            implementation.contains("CppImplementationToEntrypoint"));
    }

    @Test
    void executesBatteryLifecycleThroughQvt() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "Battery" {
create concern CONCERN-BMS {
    name = "Battery concern"
}
create stakeholder_need NEED-BMS {
    concern = $CONCERN-BMS
}
create conops CONOPS-BMS {
    stakeholder_needs = [$NEED-BMS]
}
create domain DOMAIN-BMS {
    conops = $CONOPS-BMS
}
create subsystem SUB-BMS {
    domain = $DOMAIN-BMS
}
create requirement REQ-BMS {
    conops = $CONOPS-BMS
    domain = $DOMAIN-BMS
    subsystem = $SUB-BMS
}
create behavior BEH-BMS {
    requirement = $REQ-BMS
    subsystem = $SUB-BMS
}
create entrypoint ENTRY-BMS {
    behavior = $BEH-BMS
    requirement = $REQ-BMS
}
validate
}
""");

        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("battery"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                script.operations()
            );

        assertTrue(result.successful(),
            result.diagnostic());
        assertTrue(result.resultEntityRefs().contains(
            "CONCERN-BMS"));
        assertTrue(result.resultEntityRefs().contains(
            "NEED-BMS"));
    }

    @Test
    void executesBatteryExampleWithSemanticStateMachine() throws Exception {
        LifecycleScript script = new LifecycleScriptParser().parse(
            Files.readString(
                Path.of("examples/battery_lifecycle.crud-script")
            )
        );
        assertTrue(script.diagnostics().isEmpty(),
            script.diagnostics().toString());

        Path workspace = tempDir.resolve("battery-example");
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                new LifecycleStore(workspace),
                script.operations()
            );
        assertTrue(result.successful(), result.diagnostic());

        Path generated = workspace.resolve(
            "software-implementation/cpp_implementation/"
                + "SM-GEN-HEATER-COMMAND.cpp"
        );
        assertTrue(Files.isRegularFile(generated));
        String cpp = Files.readString(generated);
        assertTrue(cpp.contains("temperatureC < 24.0"));
        assertTrue(cpp.contains("(!sensorValid)"));
        String requirements = Files.readString(
            workspace.resolve(
                "system-requirements/definitions.sysml"
            )
        );
        assertTrue(requirements.contains(
            "temperatureC >= 20.0 and temperatureC <= 30.0"));
        assertTrue(requirements.contains(
            "not sensorValid implies heaterCommand == \"SAFE_OFF\""));
    }

    @Test
    void executesTypedQvtoAuthoringProgram() throws Exception {
        Path workspacePath = tempDir.resolve("qvto-authoring");
        LifecycleStore store = new LifecycleStore(workspacePath);
        Path legacyRequirement =
            workspacePath.resolve(
                "system-requirements/requirement/REQ-TEMP-RANGE.sysml"
            );
        Files.createDirectories(legacyRequirement.getParent());
        Files.writeString(legacyRequirement, "legacy generated output");
        LifecycleQvtEngine.Result result =
            new LifecycleQvtProgram().execute(
                store,
                Path.of("examples/battery_lifecycle.qvto"),
                false
            );
        assertTrue(result.successful(), result.diagnostic());

        List<EObject> entities = eobjects(store.workspace(), "entities");
        assertTrue(entities.stream().anyMatch(entity ->
            "Requirement".equals(entity.eClass().getName())
                && "REQ-TEMP-RANGE".equals(entityString(entity, "id"))));
        EObject machine = entities.stream()
            .filter(entity ->
                "StateMachine".equals(entity.eClass().getName()))
            .findFirst()
            .orElseThrow();
        assertTrue("HOLD".equals(entityString(machine, "initialState")));
        assertEquals(4, eobjects(machine, "states").size());
        assertEquals(2, eobjects(machine, "inputs").size());
        assertEquals(13, eobjects(machine, "transitions").size());
        assertTrue(Files.isRegularFile(
            workspacePath.resolve(
                "software-implementation/cpp_implementation/"
                    + "SM-GEN-HEATER-COMMAND.cpp"
            )
        ));
        String generated = Files.readString(
            workspacePath.resolve(
                "software-implementation/cpp_implementation/"
                    + "SM-GEN-HEATER-COMMAND.cpp"
            )
        );
        assertTrue(generated.contains("state_ == HeaterCommand::HOLD"));

        String requirements = Files.readString(
            workspacePath.resolve(
                "system-requirements/definitions.sysml"
            )
        );
        assertTrue(requirements.contains(
            "requirement def <'REQ-TEMP-RANGE'> "
                + "Battery_temperature_range"));
        assertTrue(requirements.contains(
            "requirement def <'REQ-SENSOR-FAULT'> "
                + "Sensor_fault_safe_off"));
        assertFalse(requirements.contains("attribute id : String"));
        assertFalse(requirements.contains("attribute name : String"));
        assertTrue(requirements.contains(
            "attribute statement : String = "
                + "\"Keep battery temperature between 20 C and 30 C.\";"));
        assertTrue(requirements.contains(
            "attribute revision : Integer = 1;"));
        assertFalse(requirements.contains("attribute conopsRef : String"));
        assertTrue(requirements.contains(
            "private import 'Lifecycle System Architecture'::*;"));
        assertTrue(requirements.contains(
            "private import 'Lifecycle Concept Of Operations'::*;"));
        assertTrue(requirements.contains(
            "dependency REQ_TEMP_RANGE_conopsRef_CONOPS_BMS_THERMAL"));
        assertTrue(requirements.contains(
            "from Battery_temperature_range to "));
        assertTrue(requirements.contains(
            "attribute temperatureC : Real;"));
        assertTrue(requirements.contains(
            "attribute heaterCommand : String;"));
        assertTrue(requirements.contains(
            "temperatureC >= 20.0 and temperatureC <= 30.0"));
        assertTrue(requirements.contains(
            "not sensorValid implies heaterCommand == \"SAFE_OFF\""));
        assertFalse(requirements.contains("// lifecycle status="));
        assertFalse(Files.exists(legacyRequirement));

        String softwareImplementation = Files.readString(
            workspacePath.resolve(
                "software-implementation/definitions.sysml"
            )
        );
        assertTrue(softwareImplementation.contains(
            "enum def HeaterCommand"));
        assertTrue(softwareImplementation.contains(
            "state def <'SM-GEN-HEATER-COMMAND'> "
                + "SM_GEN_HEATER_COMMAND"));
        assertTrue(softwareImplementation.contains(
            "dependency SM_GEN_HEATER_COMMAND_entrypointRef_"
                + "ENTRY_GENERATE_HEATER_COMMAND"));
        assertFalse(
            softwareImplementation.contains("attribute entrypointRef"));
        assertTrue(softwareImplementation.contains(
            "in attribute temperatureC : Real;"));
        assertTrue(softwareImplementation.contains(
            "out attribute result : HeaterCommand;"));
        assertTrue(softwareImplementation.contains(
            "entry; then HOLD;"));
        assertTrue(softwareImplementation.contains(
            "transition first HOLD if temperatureC < 24.0 then HEAT;"));
        assertTrue(softwareImplementation.contains("state SAFE_OFF;"));

        String stakeholderNeeds = Files.readString(
            workspacePath.resolve(
                "stakeholder-needs/definitions.sysml"
            )
        );
        assertTrue(stakeholderNeeds.contains(
            "concern def <'CONCERN-BMS-SAFETY'> "
                + "Battery_thermal_safety"));
        assertTrue(stakeholderNeeds.contains(
            "concern def <'NEED-BMS-SAFETY'> "
                + "Battery_safe_operating_range"));
    }

    @Test
    void generatedCppAndSysmlAreToolchainValid() throws Exception {
        Path workspace = tempDir.resolve("generated-output");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleOperation implement =
            new LifecycleOperation(
                "IMPLEMENT_STATE_MACHINE",
                "CPP_IMPLEMENTATION",
                "CPP-TEMPLATE-VALID",
                null,
                "Heater state machine",
                java.util.Map.of(
                    "language", "c++20",
                    "functionName", "generate_heater_command",
                    "outputType", "HeaterCommand",
                    "initialState", "HOLD",
                    "inputParameters",
                        "temperatureC:Real\nsensorValid:Boolean",
                    "outputStates",
                        "SAFE_OFF\nHEAT\nOFF\nHOLD",
                    "transitionRules",
                        "HOLD -> SAFE_OFF when not sensorValid\n"
                            + "HOLD -> HEAT when temperatureC < 24.0\n"
                            + "HOLD -> OFF when temperatureC > 26.0"
                ),
                1
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(implement)
            );
        assertTrue(result.successful(), result.diagnostic());

        Path cpp =
            workspace.resolve(
                "software-implementation"
                    + "/cpp_implementation"
                    + "/CPP-TEMPLATE-VALID.cpp"
            );
        Path header =
            workspace.resolve(
                "software-implementation"
                    + "/cpp_implementation"
                    + "/CPP-TEMPLATE-VALID.hpp"
            );
        assertTrue(Files.isRegularFile(cpp));
        assertTrue(Files.isRegularFile(header));
        String generated = Files.readString(cpp);
        assertTrue(generated.contains("temperatureC < 24.0"));
        assertTrue(generated.contains(
            "state_ == HeaterCommand::HOLD"));
        assertTrue(Files.readString(header).contains(
            "HeaterCommand state() const noexcept"));

        Process clang =
            new ProcessBuilder(
                "/opt/homebrew/opt/llvm/bin/clang++",
                "-std=c++20",
                "-fsyntax-only",
                cpp.toString()
            ).redirectErrorStream(true).start();
        StringBuilder clangOutput = new StringBuilder();
        try (BufferedReader reader =
                 new BufferedReader(
                     new InputStreamReader(clang.getInputStream())
                 )) {
            String line;
            while ((line = reader.readLine()) != null) {
                clangOutput.append(line).append('\n');
            }
        }
        assertTrue(
            clang.waitFor() == 0,
            clangOutput.toString()
        );

        Path sysml =
            Files.walk(workspace)
                .filter(Files::isRegularFile)
                .filter(path ->
                    path.getFileName().toString().endsWith(".sysml"))
                .findFirst()
                .orElseThrow();
        String sysmlOutput =
            Files.readString(sysml);
        assertTrue(
            sysmlOutput.contains("package '")
        );
        assertTrue(
            sysmlOutput.contains("action def")
                || sysmlOutput.contains("part def")
                || sysmlOutput.contains("concern def")
                || sysmlOutput.contains("state def")
        );
    }

    @Test
    void generatedStateMachineRetainsStateAcrossCalls() throws Exception {
        Path directory = tempDir.resolve("stateful-cpp");
        Files.createDirectories(directory);
        CppStateMachineEmitter.GeneratedFiles generated =
            new CppStateMachineEmitter().generate(
                "c++20",
                "Heater.hpp",
                "HeaterCommand",
                "HOLD",
                "step",
                List.of("temperatureC:Real"),
                List.of("HEAT", "HOLD"),
                List.of(
                    "HOLD -> HEAT when temperatureC < 24.0",
                    "HEAT -> HOLD when temperatureC >= 24.0"
                )
            );
        Files.writeString(directory.resolve("Heater.hpp"),
            generated.header());
        Files.writeString(directory.resolve("Heater.cpp"),
            generated.source());
        Path harness = directory.resolve("state_test.cpp");
        Files.writeString(harness, """
#include "Heater.hpp"
#include <cassert>

int main() {
    BatteryLifecycle::HeaterCommandMachine machine;
    using BatteryLifecycle::HeaterCommand;
    assert(machine.state() == HeaterCommand::HOLD);
    assert(machine.step(20.0) == HeaterCommand::HEAT);
    assert(machine.step(22.0) == HeaterCommand::HEAT);
    assert(machine.step(25.0) == HeaterCommand::HOLD);
    return 0;
}
""");
        Path executable = directory.resolve("state_test");
        Process compile = new ProcessBuilder(
            "/opt/homebrew/opt/llvm/bin/clang++",
            "-std=c++20",
            directory.resolve("Heater.cpp").toString(),
            harness.toString(),
            "-o",
            executable.toString()
        ).redirectErrorStream(true).start();
        String compileOutput;
        try (var reader = new BufferedReader(
            new InputStreamReader(compile.getInputStream()))) {
            compileOutput = reader.lines().collect(
                java.util.stream.Collectors.joining("\n"));
        }
        assertEquals(0, compile.waitFor(), compileOutput);

        Process run = new ProcessBuilder(executable.toString())
            .redirectErrorStream(true).start();
        String runOutput;
        try (var reader = new BufferedReader(
            new InputStreamReader(run.getInputStream()))) {
            runOutput = reader.lines().collect(
                java.util.stream.Collectors.joining("\n"));
        }
        assertEquals(0, run.waitFor(), runOutput);
    }

    @Test
    void rejectsNonMathematicalTransitionSyntaxBeforePersisting() {
        Path workspace = tempDir.resolve("invalid-state-machine");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleOperation invalid = new LifecycleOperation(
            "IMPLEMENT_STATE_MACHINE",
            "CPP_IMPLEMENTATION",
            "CPP-INVALID",
            null,
            "Invalid state machine",
            java.util.Map.of(
                "language", "c++20",
                "functionName", "run",
                "outputType", "Result",
                "initialState", "OFF",
                "inputParameters", "value:Real",
                "outputStates", "OFF\nON",
                "transitionRules",
                    "OFF -> ON when value); return 1; //"
            ),
            1
        );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(store, List.of(invalid));
        assertFalse(result.successful());
        assertTrue(result.diagnostic().contains("Invalid state machine"));
        assertFalse(Files.exists(workspace.resolve("lifecycle.xmi")));
    }

    private static LifecycleOperation operation(
        String operator,
        String kind,
        String id
    ) {
        return new LifecycleOperation(
            operator,
            kind,
            id,
            null,
            id,
            java.util.Map.of(),
            1
        );
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> eobjects(EObject object, String feature) {
        return List.copyOf((List<EObject>) object.eGet(
            object.eClass().getEStructuralFeature(feature)
        ));
    }

    private static String entityString(EObject object, String feature) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(feature)
        );
        return value == null ? null : value.toString();
    }
}
