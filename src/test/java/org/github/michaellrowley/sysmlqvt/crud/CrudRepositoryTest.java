package org.github.michaellrowley.sysmlqvt.crud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrudRepositoryTest {
    @TempDir
    Path tempDir;

    @Test
    void createsSystemDomainAndSubsystemThenCppEntrypoint() throws Exception {
        CrudRepository repository =
            new CrudRepository(tempDir.resolve("workspace"));

        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.CONCERN,
            "CONCERN-BMS",
            null,
            "Battery safety concern",
            Map.of(),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.STAKEHOLDER_NEED,
            "NEED-BMS",
            "CONCERN-BMS",
            "Safe battery operation",
            Map.of("concern", "CONCERN-BMS"),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "concept-of-operations",
            EntityKind.CONOPS,
            "CONOPS-BMS",
            null,
            "Battery operations",
            Map.of("stakeholder_needs", List.of("NEED-BMS")),
            false
        ));
        CrudResult domain = repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-BMS",
            null,
            "Battery Management System",
            Map.of("mission", "Manage battery safety", "conops", "CONOPS-BMS"),
            false
        ));
        CrudResult subsystem = repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-architecture",
            EntityKind.SUBSYSTEM,
            "SUB-THERMAL",
            "DOMAIN-BMS",
            "Battery Thermal Control",
            Map.of("domain", "DOMAIN-BMS"),
            false
        ));
        CrudResult requirement = repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-requirements",
            EntityKind.REQUIREMENT,
            "REQ-TEMP-RANGE",
            "SUB-THERMAL",
            "Temperature range",
            Map.of(
                "statement",
                "Keep battery temperature between 20 C and 30 C.",
                "verificationMethod", "test",
                "conops", "CONOPS-BMS",
                "domain", "DOMAIN-BMS",
                "subsystem", "SUB-THERMAL"
            ),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "software-detailed-design",
            EntityKind.BEHAVIOR,
            "BEH-HEATER-CONTROL",
            "SUB-THERMAL",
            "Heater control behavior",
            Map.of(
                "requirement", "REQ-TEMP-RANGE",
                "subsystem", "SUB-THERMAL"
            ),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "software-detailed-design",
            EntityKind.ENTRYPOINT,
            "ENTRY-GENERATE-HEATER-COMMAND",
            "SUB-THERMAL",
            "Generate heater command",
            Map.of(
                "behavior", "BEH-HEATER-CONTROL",
                "requirement", "REQ-TEMP-RANGE",
                "subsystem", "SUB-THERMAL"
            ),
            false
        ));
        CrudResult entrypoint = repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "software-implementation",
            EntityKind.CPP_IMPLEMENTATION,
            "CPP-GENERATE-HEATER-COMMAND",
            "ENTRY-GENERATE-HEATER-COMMAND",
            "Generate heater command",
            Map.of(
                "language", "C++",
                "languageStandard", "C++20",
                "header", "generate_heater_command.hpp",
                "source", "generate_heater_command.cpp",
                "signature",
                "HeaterCommand generate_heater_command(double temperatureC, bool sensorValid)",
                "entrypoint", "ENTRY-GENERATE-HEATER-COMMAND"
            ),
            false
        ));

        assertTrue(domain.successful());
        assertTrue(subsystem.successful());
        assertTrue(requirement.successful());
        assertTrue(entrypoint.successful());
        List<String> cppPaths = entrypoint.outputPaths();
        assertEquals(3, cppPaths.size());
        assertTrue(Files.exists(Path.of(cppPaths.get(0))));
        assertTrue(Files.exists(Path.of(cppPaths.get(1))));
        assertTrue(Files.exists(Path.of(cppPaths.get(2))));

        String header = Files.readString(Path.of(cppPaths.get(1)));
        String source = Files.readString(Path.of(cppPaths.get(2)));
        assertTrue(header.contains("class"));
        assertTrue(header.contains("int run"));
        assertTrue(source.contains("#include"));
        assertTrue(source.contains("domain entrypoint"));
    }

    @Test
    void requestsUpdatesAndDeletesEntities() {
        CrudRepository repository =
            new CrudRepository(tempDir.resolve("workspace"));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.CONCERN,
            "CONCERN-FLIGHT",
            null,
            "Flight safety concern",
            Map.of(),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.STAKEHOLDER_NEED,
            "NEED-FLIGHT",
            "CONCERN-FLIGHT",
            "Safe flight",
            Map.of("concern", "CONCERN-FLIGHT"),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "concept-of-operations",
            EntityKind.CONOPS,
            "CONOPS-FLIGHT",
            null,
            "Flight operations",
            Map.of("stakeholder_needs", List.of("NEED-FLIGHT")),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-FLIGHT",
            null,
            "Flight Domain",
            Map.of("mission", "Navigation", "conops", "CONOPS-FLIGHT"),
            false
        ));

        CrudResult requested = repository.execute(new CrudRequest(
            CrudOperator.REQUEST,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-FLIGHT",
            null,
            null,
            Map.of(),
            false
        ));
        assertEquals(1, requested.entities().size());

        CrudResult updated = repository.execute(new CrudRequest(
            CrudOperator.UPDATE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-FLIGHT",
            null,
            "Flight and Navigation Domain",
            Map.of("mission", "Navigation and flight safety"),
            false
        ));
        assertEquals("Flight and Navigation Domain", updated.entity().name());
        assertEquals(2, updated.entity().revision());

        CrudResult deleted = repository.execute(new CrudRequest(
            CrudOperator.DELETE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-FLIGHT",
            null,
            null,
            Map.of(),
            false
        ));
        assertTrue(deleted.entity().deleted());
        assertEquals(3, deleted.entity().revision());

        CrudResult withoutDeleted = repository.execute(new CrudRequest(
            CrudOperator.REQUEST,
            "system-domain",
            EntityKind.DOMAIN,
            null,
            null,
            null,
            Map.of(),
            false
        ));
        assertFalse(
            withoutDeleted.entities().stream()
                .anyMatch(entity -> entity.deleted())
        );
    }

    @Test
    void rejectsDeletingEntityWithActiveDownstreamTraces() {
        CrudRepository repository =
            new CrudRepository(tempDir.resolve("guard-workspace"));

        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.CONCERN,
            "CONCERN-SAFETY",
            null,
            "Safety concern",
            Map.of(),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "stakeholder-needs",
            EntityKind.STAKEHOLDER_NEED,
            "NEED-SAFETY",
            "CONCERN-SAFETY",
            "Safe operation",
            Map.of("concern", "CONCERN-SAFETY"),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "concept-of-operations",
            EntityKind.CONOPS,
            "CONOPS-SAFETY",
            null,
            "Safe operations",
            Map.of("stakeholder_needs", List.of("NEED-SAFETY")),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-SAFE",
            null,
            "Safe Domain",
            Map.of("conops", "CONOPS-SAFETY"),
            false
        ));
        repository.execute(new CrudRequest(
            CrudOperator.CREATE,
            "system-architecture",
            EntityKind.SUBSYSTEM,
            "SUB-SAFE",
            "DOMAIN-SAFE",
            "Safe Subsystem",
            Map.of("domain", "DOMAIN-SAFE"),
            false
        ));

        CrudResult deleteDomain = repository.execute(new CrudRequest(
            CrudOperator.DELETE,
            "system-domain",
            EntityKind.DOMAIN,
            "DOMAIN-SAFE",
            null,
            null,
            Map.of(),
            false
        ));
        assertFalse(deleteDomain.successful());
        assertTrue(
            deleteDomain.message().contains("downstream")
        );
    }
}
