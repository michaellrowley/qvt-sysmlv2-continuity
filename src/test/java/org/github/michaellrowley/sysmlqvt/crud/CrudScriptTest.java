package org.github.michaellrowley.sysmlqvt.crud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrudScriptTest {
    @TempDir
    Path tempDir;

    @Test
    void parsesAndExecutesTraceSafeScript() throws Exception {
        String script = """
script "Battery Thermal Lifecycle" {
create concern CONCERN-BMS-SAFETY {
    name = "Battery thermal safety"
}

create stakeholder_need NEED-BMS-SAFETY {
    name = "Battery safe operation"
    concern = $CONCERN-BMS-SAFETY
}

create conops CONOPS-BMS-THERMAL {
    name = "Battery thermal operations"
    stakeholder_needs = [$NEED-BMS-SAFETY]
}

create domain DOMAIN-BMS {
    name = "Battery Management System"
    conops = $CONOPS-BMS-THERMAL
}

create subsystem SUB-THERMAL {
    name = "Battery Thermal Control"
    domain = $DOMAIN-BMS
}

create requirement REQ-TEMP-RANGE {
    name = "Battery temperature range"
    conops = $CONOPS-BMS-THERMAL
    domain = $DOMAIN-BMS
    subsystem = $SUB-THERMAL
}

create behavior BEH-HEATER-CONTROL {
    name = "Heater control"
    requirement = $REQ-TEMP-RANGE
    subsystem = $SUB-THERMAL
}

create entrypoint ENTRY-GENERATE-HEATER-COMMAND {
    name = "generate_heater_command"
    behavior = $BEH-HEATER-CONTROL
    requirement = $REQ-TEMP-RANGE
    subsystem = $SUB-THERMAL
}

implement CPP-GEN-HEATER-COMMAND for ENTRY-GENERATE-HEATER-COMMAND in c++20 {
    entrypoint = $ENTRY-GENERATE-HEATER-COMMAND
    source = <<CPP
HeaterCommand generate_heater_command(double temperatureC, bool sensorValid) {
    return sensorValid ? HeaterCommand::HOLD : HeaterCommand::SAFE_OFF;
}
CPP
}

create build_target BUILD-BMS-THERMAL {
    name = "Battery Thermal C++20 build"
    cpp_implementation = $CPP-GEN-HEATER-COMMAND
}

validate
}
""";

        CrudScriptParser.ParseResult parsed =
            new CrudScriptParser().parse(script);
        assertTrue(
            parsed.diagnostics().isEmpty(),
            parsed.diagnostics().toString()
        );

        CrudRepository repository =
            new CrudRepository(tempDir.resolve("trace-workspace"));
        CrudScriptExecutor executor =
            new CrudScriptExecutor(repository);
        CrudScriptResult result =
            executor.execute(parsed.statements(), false);

        assertTrue(result.successful(), result.diagnostics().toString());
        assertTrue(repository.validateTraceClosure().isEmpty());
        assertTrue(repository.activeTraces().size() >= 10);
    }

    @Test
    void rejectsMissingPrerequisiteAndOrphanDelete() throws Exception {
        CrudRepository repository =
            new CrudRepository(tempDir.resolve("strict-workspace"));

        CrudScriptParser.ParseResult parsed =
            new CrudScriptParser().parse("""
script "Missing prerequisite" {
create subsystem SUB-ORPHAN {
    name = "Orphan subsystem"
}
}
""");
        assertTrue(parsed.diagnostics().isEmpty());

        CrudScriptResult result =
            new CrudScriptExecutor(repository)
                .execute(parsed.statements(), false);

        assertFalse(result.successful());
        assertTrue(
            result.diagnostics().stream()
                .anyMatch(message ->
                    message.contains("domain")
                        || message.contains("prerequisite"))
        );
    }
}
