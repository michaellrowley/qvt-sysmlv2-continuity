package org.github.michaellrowley.sysmlqvt.qvt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LifecycleScriptTest {
    @TempDir
    Path tempDir;

    @Test
    void parsesImplementSignatureAndSource() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "Implement" {
implement CPP-TEST for ENTRY-TEST in c++20 {
    signature = "int test_entrypoint()"
    source = <<CPP
int test_entrypoint() { return 0; }
CPP
}
}
""");
        assertTrue(script.diagnostics().isEmpty(),
            script.diagnostics().toString());
        LifecycleOperation operation =
            script.operations().get(0);
        assertTrue(
            "int test_entrypoint()".equals(
                operation.property("signature")
            )
        );
        assertTrue(
            operation.property("source")
                .contains("test_entrypoint")
        );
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
                "IMPLEMENT",
                "CPP_IMPLEMENTATION",
                "CPP-TEST",
                null,
                "C++ implementation",
                java.util.Map.of(
                    "entrypoint",
                    "$ENTRY-TEST",
                    "signature",
                    "int test_entrypoint()",
                    "source",
                    "int test_entrypoint() { return 0; }\n"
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
    void generatedCppAndSysmlAreToolchainValid() throws Exception {
        Path workspace = tempDir.resolve("generated-output");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleOperation implement =
            new LifecycleOperation(
                "IMPLEMENT",
                "CPP_IMPLEMENTATION",
                "CPP-TEMPLATE-VALID",
                null,
                "Generate heater command",
                java.util.Map.of(
                    "entrypoint",
                    "$ENTRY-GENERATE-HEATER-COMMAND",
                    "signature",
                    "HeaterCommand generate_heater_command(double temperatureC, bool sensorValid)",
                    "source",
                    """
enum class HeaterCommand {
    SAFE_OFF,
    HEAT,
    OFF,
    HOLD
};

HeaterCommand generate_heater_command(double temperatureC, bool sensorValid) {
    if (!sensorValid) {
        return HeaterCommand::SAFE_OFF;
    }
    if (temperatureC < 24.0) {
        return HeaterCommand::HEAT;
    }
    if (temperatureC > 26.0) {
        return HeaterCommand::OFF;
    }
    return HeaterCommand::HOLD;
}
"""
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
        );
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
}
