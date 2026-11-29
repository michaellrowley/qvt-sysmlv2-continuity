package org.github.michaellrowley.sysmlqvt.qvt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LifecycleScriptTest {
    @TempDir
    Path tempDir;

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

        String qvtr =
            Files.readString(
                Path.of("qvt/LifecycleTraceability.qvtr")
            );
        assertTrue(qvtr.contains("StakeholderNeedToConcern"));
        assertTrue(qvtr.contains("RequirementToDomainOrSubsystem"));
        assertTrue(qvtr.contains("CppImplementationToEntrypoint"));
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
}
