package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.m2m.qvt.oml.BasicModelExtent;
import org.eclipse.m2m.qvt.oml.ExecutionContextImpl;
import org.eclipse.m2m.qvt.oml.ExecutionDiagnostic;
import org.eclipse.m2m.qvt.oml.ModelExtent;
import org.eclipse.m2m.qvt.oml.TransformationExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LifecycleScriptTest {
    @TempDir
    Path tempDir;

    @Test
    void preservesOperationalStatementsThroughCrudAndXmi() throws Exception {
        LifecycleStore store = new LifecycleStore(tempDir);
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        String original = "Scenario: Original\n  Given an operator\n  Then keep working";
        String revised = "Scenario: Revised\n  Given a change\n  Then preserve <text> & spacing";
        for (String kind : List.of("CONCERN", "STAKEHOLDER_NEED", "CONOPS")) {
            for (LifecycleOperation op : List.of(
                new LifecycleOperation("CREATE", kind, kind, null, kind,
                    Map.of("statement", original), 1),
                new LifecycleOperation("UPDATE", kind, kind, null, "Renamed",
                    Map.of(), 2),
                new LifecycleOperation("UPDATE", kind, kind, null, null,
                    Map.of("statement", revised), 3)
            )) {
                var result = engine.execute(store, List.of(op));
                assertTrue(result.successful(), result.diagnostic());
                var read = engine.execute(store, List.of(new LifecycleOperation(
                    "REQUEST", kind, kind, null, null, Map.of(), 4)));
                assertTrue(read.successful(), read.diagnostic());
                assertEquals(List.of(kind), read.resultEntityRefs());
                assertEquals(op.line() == 3 ? revised : original,
                    entityString(activeEntity(store.workspace(), kind), "statement"));
            }
        }

        var index = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .newDocumentBuilder().parse(tempDir.resolve("lifecycle.xmi").toFile());
        var entities = index.getElementsByTagName("entities");
        int activeStatements = 0;
        for (int i = 0; i < entities.getLength(); i++) {
            var entity = (org.w3c.dom.Element) entities.item(i);
            if ("active".equals(entity.getAttribute("status"))) {
                assertEquals(revised, entity.getAttribute("statement"));
                activeStatements++;
            }
        }
        assertEquals(3, activeStatements);
        var reloaded = new LifecycleStore(tempDir);
        for (String kind : List.of("CONCERN", "STAKEHOLDER_NEED", "CONOPS")) {
            assertEquals(revised,
                entityString(activeEntity(reloaded.workspace(), kind), "statement"));
        }
    }

    @Test
    void materializesAndRebindsMultipleBehaviorRequirements() throws Exception {
        Path source = tempDir.resolve("behavior.qvto");
        Files.writeString(source, """
            modeltype LIFECYCLE uses lifecycle('urn:qvt:lifecycle');
            transformation BehaviorRequirements(inout lifecycle : LIFECYCLE);

            main() {
              var workspace := lifecycle.objects()[LifecycleWorkspace]->asSequence()->first();
              var first := object LifecycleEntity { id := 'REQ-A'; };
              var second := object LifecycleEntity { id := 'REQ-B'; };
              workspace.operations += object LifecycleOperation {
                operator := 'CREATE'; kind := 'REQUIREMENT'; id := first.id;
                name := 'First requirement'; entity := first;
              };
              workspace.operations += object LifecycleOperation {
                operator := 'CREATE'; kind := 'REQUIREMENT'; id := second.id;
                name := 'Second requirement'; entity := second;
              };
              workspace.operations += object LifecycleOperation {
                operator := 'CREATE'; kind := 'BEHAVIOR'; id := 'BEHAVIOR-A';
                name := 'Shared behavior'; requirementRefs += first;
                requirementRefs += second;
              };
            }
            """);
        LifecycleStore store = new LifecycleStore(tempDir);
        var result = new LifecycleQvtProgram().execute(store, source, false);
        assertTrue(result.successful(), result.diagnostic());

        var raw = store.resourceSet().createResource(URI.createURI("memory:/raw.xmi"));
        try (var input = Files.newInputStream(tempDir.resolve("lifecycle.xmi"))) {
            raw.load(input, Map.of());
        }
        EObject rawWorkspace = raw.getContents().get(0);
        assertEquals(
            List.of(activeEntity(rawWorkspace, "REQ-A"), activeEntity(rawWorkspace, "REQ-B")),
            eobjects(activeEntity(rawWorkspace, "BEHAVIOR-A"), "requirementRefs")
        );
        String sysml = Files.readString(tempDir.resolve(
            "subsystem-detailed-design/definitions.sysml"));
        assertTrue(sysml.contains("satisfy requirement BEHAVIOR_A_satisfies_REQ_A"));
        assertTrue(sysml.contains("satisfy requirement BEHAVIOR_A_satisfies_REQ_B"));

        LifecycleStore reloaded = new LifecycleStore(tempDir);
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        EObject first = activeEntity(reloaded.workspace(), "REQ-A");
        EObject behavior = activeEntity(reloaded.workspace(), "BEHAVIOR-A");
        var updated = engine.execute(reloaded, List.of(
            operation("UPDATE", "REQUIREMENT", "REQ-B"),
            operation("REQUEST", "BEHAVIOR", "BEHAVIOR-A")
        ));
        assertTrue(updated.successful(), updated.diagnostic());
        assertEquals(List.of("REQ-B", "BEHAVIOR-A"), updated.resultEntityRefs());
        assertEquals(List.of(first, activeEntity(reloaded.workspace(), "REQ-B")),
            eobjects(behavior, "requirementRefs"));

        var replaced = engine.execute(reloaded, List.of(new LifecycleOperation(
            "UPDATE", "BEHAVIOR", "BEHAVIOR-A", null, null,
            Map.of("requirements", "[@REQ-B]"), 1)));
        assertTrue(replaced.successful(), replaced.diagnostic());
        assertEquals(List.of(activeEntity(reloaded.workspace(), "REQ-B")),
            eobjects(activeEntity(reloaded.workspace(), "BEHAVIOR-A"), "requirementRefs"));

        var cleared = engine.execute(reloaded, List.of(new LifecycleOperation(
            "UPDATE", "BEHAVIOR", "BEHAVIOR-A", null, null,
            Map.of("requirements", "[]"), 1)));
        assertTrue(cleared.successful(), cleared.diagnostic());
        assertTrue(eobjects(activeEntity(reloaded.workspace(), "BEHAVIOR-A"),
            "requirementRefs").isEmpty());
    }

    @Test
    void migratesLegacySingleBehaviorRequirement() throws Exception {
        Files.writeString(tempDir.resolve("lifecycle.xmi"), """
            <lifecycle:LifecycleWorkspace xmlns:lifecycle="urn:qvt:lifecycle">
              <entities id="REQ-A" kind="REQUIREMENT" name="Requirement" status="active"/>
              <entities id="BEHAVIOR-A" kind="BEHAVIOR" name="Behavior" status="active"
                  requirementRef="//@entities.0"/>
              <entities id="REQ-B" kind="REQUIREMENT" name="Derived requirement" status="active"
                  requirementRef="//@entities.0"/>
              <result success="true"/>
            </lifecycle:LifecycleWorkspace>
            """);
        LifecycleStore store = new LifecycleStore(tempDir);
        EObject requirement = activeEntity(store.workspace(), "REQ-A");
        EObject behavior = activeEntity(store.workspace(), "BEHAVIOR-A");
        assertEquals(List.of(requirement), eobjects(behavior, "requirementRefs"));
        assertNull(entityReference(behavior, "requirementRef"));
        assertSame(requirement,
            entityReference(activeEntity(store.workspace(), "REQ-B"), "requirementRef"));

        var result = new LifecycleQvtEngine().execute(store, List.of(new LifecycleOperation(
            "UPDATE", "BEHAVIOR", "BEHAVIOR-A", null, null,
            Map.of("requirement", "@REQ-B"), 1)));
        assertTrue(result.successful(), result.diagnostic());
        LifecycleStore reloaded = new LifecycleStore(tempDir);
        assertEquals(List.of(activeEntity(reloaded.workspace(), "REQ-B")),
            eobjects(activeEntity(reloaded.workspace(), "BEHAVIOR-A"), "requirementRefs"));
    }

    @Test
    void qvtOperationsModelLinksAsEObjectReferences() {
        var lifecyclePackage = LifecycleEcoreMetamodel.packageModel();
        EClass operation = LifecycleEcoreMetamodel.classFor(
            lifecyclePackage,
            "LifecycleOperation"
        );
        EClass request = LifecycleEcoreMetamodel.classFor(
            lifecyclePackage,
            "LifecycleRequest"
        );

        assertNull(operation.getEStructuralFeature("subsystemId"));
        assertTrue(
            operation.getEStructuralFeature("subsystemRef") instanceof EReference
        );
        assertNull(operation.getEStructuralFeature("entrypointRef"));
        assertNull(operation.getEStructuralFeature("signature"));
        assertTrue(
            LifecycleEcoreMetamodel.classFor(
                LifecycleEcoreMetamodel.packageModel(),
                "StateMachine"
            ).getEStructuralFeature("entrypointState") instanceof EReference
        );
        assertTrue(
            request.getEStructuralFeature("baseTypeRef") instanceof EReference
        );
        assertTrue(
            request.getEStructuralFeature("outputTypeRef") instanceof EReference
        );
    }

    @Test
    void emitsExplicitSysmlMetadataRolesForConcernLifecycleKinds()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("lifecycle-roles"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONCERN",
                        "CONCERN-ROLE",
                        null,
                        "ConcernRole",
                        java.util.Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-ROLE",
                        null,
                        "NeedRole",
                        java.util.Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CHANGE_REQUEST",
                        "CHANGE-ROLE",
                        null,
                        "ChangeRole",
                        java.util.Map.of(),
                        3
                    )
                )
            );

        assertTrue(result.successful(), result.diagnostic());
        String stakeholderNeeds = Files.readString(
            tempDir.resolve(
                "lifecycle-roles/stakeholder-needs/definitions.sysml"
            )
        );
        assertTrue(stakeholderNeeds.contains(
            "metadata def LifecycleConcernRole;"));
        assertTrue(stakeholderNeeds.contains(
            "metadata LifecycleConcernRole about ConcernRole;"));
        assertTrue(stakeholderNeeds.contains(
            "metadata def LifecycleStakeholderNeedRole;"));
        assertTrue(stakeholderNeeds.contains(
            "metadata LifecycleStakeholderNeedRole about NeedRole;"));

        String changeRequests = Files.readString(
            tempDir.resolve(
                "lifecycle-roles/operations-maintenance/definitions.sysml"
            )
        );
        assertTrue(changeRequests.contains(
            "metadata def LifecycleChangeRequestRole;"));
        assertTrue(changeRequests.contains(
            "metadata LifecycleChangeRequestRole about ChangeRole;"));
    }

    @Test
    void mapsEveryAcceptedLifecycleKindAndCreatesRootPartUsages()
        throws Exception {
        Map<String, String> expectedKeywords = Map.ofEntries(
            Map.entry("STAKEHOLDER_NEED", "concern def"),
            Map.entry("CONCERN", "concern def"),
            Map.entry("CHANGE_REQUEST", "concern def"),
            Map.entry("CONOPS", "action def"),
            Map.entry("VALIDATION_SCENARIO", "verification def"),
            Map.entry("DOMAIN", "part def"),
            Map.entry("SUBSYSTEM", "part def"),
            Map.entry("COMPONENT", "part def"),
            Map.entry("MODULE", "part def"),
            Map.entry("INTERFACE", "interface def"),
            Map.entry("PORT", "port def"),
            Map.entry("ALLOCATION", "allocation def"),
            Map.entry("REQUIREMENT", "requirement def"),
            Map.entry("CONSTRAINT", "constraint def"),
            Map.entry("BEHAVIOR", "action def"),
            Map.entry("DATA_TYPE", "attribute def"),
            Map.entry("CONNECTION", "connection def"),
            Map.entry("BUILD_TARGET", "part def"),
            Map.entry("TEST_SUITE", "verification def"),
            Map.entry("TEST_CASE", "verification def"),
            Map.entry("VERIFICATION_PLAN", "verification def"),
            Map.entry("VERIFICATION_EVIDENCE", "metadata def"),
            Map.entry("DEPLOYMENT", "metadata def"),
            Map.entry("RELEASE", "metadata def"),
            Map.entry("BASELINE", "metadata def")
        );
        List<LifecycleOperation> operations = new ArrayList<>();
        int operationIndex = 1;
        for (String kind : expectedKeywords.keySet()) {
            String id = kind + "-NATIVE";
            if ("CPP_IMPLEMENTATION".equals(kind)) {
                operations.add(new LifecycleOperation(
                    "IMPLEMENT_STATE_MACHINE",
                    kind,
                    id,
                    null,
                    id,
                    Map.of(
                        "language",
                        "c++20",
                        "inputParameters",
                        "value:Real",
                        "entrypointState",
                        "OFF",
                        "outputStates",
                        "OFF\nON",
                        "transitionRules",
                        "OFF -> ON when value > 0"
                    ),
                    operationIndex++
                ));
            } else {
                operations.add(new LifecycleOperation(
                    "CREATE",
                    kind,
                    id,
                    null,
                    id,
                    Map.of(),
                    operationIndex++
                ));
            }
        }

        Path workspace = tempDir.resolve("native-kinds");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        for (LifecycleOperation operation : operations) {
            LifecycleQvtEngine.Result result =
                engine.execute(store, List.of(operation));
            assertTrue(
                result.successful(),
                operation.kind() + ": " + result.diagnostic()
            );
        }
        StringBuilder generated = new StringBuilder();
        try (var files = Files.walk(workspace)) {
            for (Path file : files
                .filter(path ->
                    path.getFileName().toString().equals("definitions.sysml")
                )
                .toList()) {
                generated.append(Files.readString(file)).append('\n');
            }
        }
        String generatedText = generated.toString();
        for (Map.Entry<String, String> expected
            : expectedKeywords.entrySet()) {
            String id = expected.getKey() + "-NATIVE";
            String name = expected.getKey() + "_NATIVE";
            assertTrue(
                generatedText.contains(
                    expected.getValue() + " <'" + id + "'> " + name + " {"
                ),
                expected.getKey() + " should map to "
                    + expected.getValue()
            );
        }
        for (String kind : List.of(
            "DOMAIN",
            "SUBSYSTEM",
            "COMPONENT",
            "MODULE",
            "BUILD_TARGET"
        )) {
            String name = kind + "_NATIVE";
            assertTrue(
                generatedText.contains(
                    "part " + name + "_instance : " + name + ";"
                ),
                kind + " should have a root part usage"
            );
        }
        assertTrue(generatedText.contains(
            "end source : Ports::Port;"));
        assertTrue(generatedText.contains(
            "end target : Ports::Port;"));
    }

    @Test
    void emitsStructuredVerificationContent() throws Exception {
        Path workspace = tempDir.resolve("verification-content");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    operation("CREATE", "DOMAIN", "DOMAIN-SUBJECT"),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-BACKUP",
                        null,
                        "BackupDomain",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_CASE",
                        "TC-VERIFICATION",
                        null,
                        "Thermal response",
                        Map.of(
                            "expected", "HEAT",
                            "subject", "DOMAIN-SUBJECT"
                        ),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_EVIDENCE",
                        "VE-VERIFICATION",
                        null,
                        "Thermal test result",
                        Map.of(
                            "result", "PASS",
                            "evidence", "reports/thermal-run.json"
                        ),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VALIDATION_SCENARIO",
                        "VAL-VERIFICATION",
                        null,
                        "Cold-start validation",
                        Map.of(
                            "expected", "nominal",
                            "subject", "DOMAIN-SUBJECT"
                        ),
                        5
                    )
                )
            );

        assertTrue(result.successful(), result.diagnostic());
        LifecycleQvtEngine.Result testCaseUpdate =
            new LifecycleQvtEngine().execute(
                store,
                List.of(new LifecycleOperation(
                    "UPDATE",
                    "TEST_CASE",
                    "TC-VERIFICATION",
                    null,
                    null,
                    Map.of("subject", "DOMAIN-BACKUP"),
                    6
                ))
            );
        assertTrue(testCaseUpdate.successful(), testCaseUpdate.diagnostic());
        LifecycleQvtEngine.Result evidenceUpdate =
            new LifecycleQvtEngine().execute(
                store,
                List.of(new LifecycleOperation(
                    "UPDATE",
                    "VERIFICATION_EVIDENCE",
                    "VE-VERIFICATION",
                    null,
                    null,
                    Map.of("evidence", "reports/thermal-run-updated.json"),
                    7
                ))
            );
        assertTrue(evidenceUpdate.successful(), evidenceUpdate.diagnostic());
        LifecycleQvtEngine.Result validationUpdate =
            new LifecycleQvtEngine().execute(
                store,
                List.of(new LifecycleOperation(
                    "UPDATE",
                    "VALIDATION_SCENARIO",
                    "VAL-VERIFICATION",
                    null,
                    null,
                    Map.of("subject", "DOMAIN-BACKUP"),
                    8
                ))
            );
        assertTrue(
            validationUpdate.successful(),
            validationUpdate.diagnostic()
        );

        String componentVerification = Files.readString(
            workspace.resolve(
                "component-verification/definitions.sysml"
            )
        );
        assertTrue(componentVerification.contains(
            "attribute expectedOutcome : String = \"HEAT\";"));
        assertTrue(componentVerification.contains(
            "subject underTest : BackupDomain;"));
        assertTrue(componentVerification.contains(
            "verification Thermal_response_usage : Thermal_response {"));
        assertTrue(componentVerification.contains(
            "subject underTest = BackupDomain_instance;"));
        assertFalse(componentVerification.contains("dependency "));

        String systemVerification = Files.readString(
            workspace.resolve("system-verification/definitions.sysml")
        );
        assertTrue(systemVerification.contains(
            "attribute verdict : VerificationCases::VerdictKind = "
                + "VerificationCases::VerdictKind::pass;"
        ));
        assertTrue(systemVerification.contains(
            "attribute evidence : String = "
                + "\"reports/thermal-run-updated.json\";"
        ));
        assertTrue(systemVerification.contains(
            "VerificationCases::VerdictKind::pass;"
        ));

        String validation = Files.readString(
            workspace.resolve("system-validation/definitions.sysml")
        );
        assertTrue(validation.contains(
            "verification def <'VAL-VERIFICATION'> "
                + "Cold_start_validation {"
        ));
        assertTrue(validation.contains(
            "subject underTest : BackupDomain;"
        ));
        assertTrue(validation.contains(
            "attribute expectedOutcome : String = \"nominal\";"
        ));
        EObject testCase = activeEntity(
            store.workspace(),
            "TC-VERIFICATION"
        );
        assertSame(
            activeEntity(store.workspace(), "DOMAIN-BACKUP"),
            entityReference(testCase, "subjectRef")
        );
        assertSame(
            activeEntity(store.workspace(), "DOMAIN-BACKUP"),
            entityReference(
                activeEntity(store.workspace(), "VAL-VERIFICATION"),
                "subjectRef"
            )
        );
        assertEquals(
            "reports/thermal-run-updated.json",
            entityString(
                activeEntity(store.workspace(), "VE-VERIFICATION"),
                "evidence"
            )
        );
    }

    @Test
    void rejectsUnknownVerificationVerdicts() {
        Path workspace = tempDir.resolve("invalid-verification-verdict");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(new LifecycleOperation(
                    "CREATE",
                    "VERIFICATION_EVIDENCE",
                    "VE-INVALID",
                    null,
                    "Invalid evidence",
                    Map.of("result", "unknown"),
                    1
                ))
            );

        assertFalse(result.successful());
        assertTrue(result.diagnostic().contains(
            "Invalid verification verdict for lifecycle element VE-INVALID"
        ));
    }

    @Test
    void rejectsUnknownLifecycleKindsInsteadOfDefaultingToPartDefinitions()
        throws Exception {
        Path workspace = tempDir.resolve("unknown-kind");
        LifecycleStore store = new LifecycleStore(workspace);
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(operation("CREATE", "DOMAIN", "DOMAIN-UNKNOWN"))
            );
        assertTrue(result.successful(), result.diagnostic());

        Path model = workspace.resolve("lifecycle.xmi");
        String original = Files.readString(model);
        String invalidKind = original.replace(
            "kind=\"DOMAIN\"",
            "kind=\"UNKNOWN_KIND\""
        );
        assertFalse(original.equals(invalidKind));
        Files.writeString(model, invalidKind);

        IllegalArgumentException exception = assertThrows(
            IllegalArgumentException.class,
            () -> new LifecycleStore(workspace).generateArtifacts(List.of())
        );
        assertTrue(exception.getMessage().contains(
            "No explicit SysML definition mapping for lifecycle kind "
                + "UNKNOWN_KIND"
        ));
    }

    @Test
    void parsesConnectionLifecycleKind() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "Connection" {
create connection CONN-TEST
}
""");
        assertTrue(script.diagnostics().isEmpty(),
            script.diagnostics().toString());
        assertEquals("CONNECTION", script.operations().get(0).kind());
    }

    @Test
    void parsesSemanticStateMachine() {
        LifecycleScript script =
            new LifecycleScriptParser().parse("""
script "State machine" {
state_machine SM-TEST for BEH-TEST in c++20 {
    input value : Real
    input enabled : Boolean
    state READY
    state SAFE_OFF
    entrypoint SAFE_OFF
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
        assertEquals("BEH-TEST", operation.property("behavior"));
        assertEquals("SAFE_OFF", operation.property("entrypointState"));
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
                    "entrypointState",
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
    void qvtoCopiesStateMachineVariablesGuardsAndAssignmentsThroughXmi()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("state-machine-variables"));
        EPackage pkg = LifecycleEcoreMetamodel.packageModel();
        EObject machine = createLifecycleObject(pkg, "StateMachine");
        EObject input = createLifecycleObject(pkg, "StateMachineInput");
        EObject total = createLifecycleObject(pkg, "StateMachineVariable");
        EObject enabled = createLifecycleObject(pkg, "StateMachineVariable");
        EObject idle = createLifecycleObject(pkg, "StateMachineState");
        EObject running = createLifecycleObject(pkg, "StateMachineState");
        EObject transition =
            createLifecycleObject(pkg, "StateMachineTransition");
        EObject increment =
            createLifecycleObject(pkg, "StateMachineAssignment");
        EObject disable =
            createLifecycleObject(pkg, "StateMachineAssignment");
        EEnum variableType = (EEnum)
            total.eClass().getEStructuralFeature("type").getEType();

        setLifecycleFeature(machine, "id", "SM-VARIABLES");
        setLifecycleFeature(machine, "kind", "CPP_IMPLEMENTATION");
        setLifecycleFeature(machine, "activityId", "software-implementation");
        setLifecycleFeature(machine, "language", "c++20");
        setLifecycleFeature(machine, "entrypointState", idle);
        setLifecycleFeature(input, "name", "input");
        setLifecycleFeature(input, "type", "Real");
        setLifecycleFeature(total, "name", "total");
        setLifecycleFeature(
            total,
            "type",
            variableType.getEEnumLiteral("Real").getInstance()
        );
        setLifecycleFeature(total, "initialValue", "0.0");
        setLifecycleFeature(enabled, "name", "enabled");
        setLifecycleFeature(
            enabled,
            "type",
            variableType.getEEnumLiteral("Boolean").getInstance()
        );
        setLifecycleFeature(enabled, "initialValue", "true");
        setLifecycleFeature(idle, "name", "IDLE");
        setLifecycleFeature(running, "name", "RUNNING");
        setLifecycleFeature(transition, "sourceState", idle);
        setLifecycleFeature(transition, "targetState", running);
        setLifecycleFeature(transition, "guard", "enabled and input > total");
        setLifecycleFeature(increment, "variableRef", total);
        setLifecycleFeature(increment, "value", "total + input");
        setLifecycleFeature(disable, "variableRef", enabled);
        setLifecycleFeature(disable, "value", "false");
        addLifecycleObject(machine, "inputs", input);
        addLifecycleObject(machine, "variables", total);
        addLifecycleObject(machine, "variables", enabled);
        addLifecycleObject(machine, "states", idle);
        addLifecycleObject(machine, "states", running);
        addLifecycleObject(transition, "assignments", increment);
        addLifecycleObject(transition, "assignments", disable);
        addLifecycleObject(machine, "transitions", transition);

        EObject request = createLifecycleObject(pkg, "LifecycleRequest");
        setLifecycleFeature(request, "operator", "IMPLEMENT_STATE_MACHINE");
        setLifecycleFeature(request, "kind", "CPP_IMPLEMENTATION");
        setLifecycleFeature(request, "id", "SM-VARIABLES");
        setLifecycleFeature(request, "language", "c++20");
        setLifecycleFeature(request, "entity", machine);
        addLifecycleObject(store.workspace(), "operations", request);

        TransformationExecutor executor = new TransformationExecutor(
            URI.createFileURI(
                Path.of("qvt/operations/SoftwareImplementationCrud.qvto")
                    .toAbsolutePath()
                    .toString()
            ),
            store.resourceSet().getPackageRegistry()
        );
        Diagnostic load = executor.loadTransformation();
        assertTrue(load.getSeverity() < Diagnostic.ERROR, load.getMessage());
        ModelExtent extent = new BasicModelExtent(
            new ArrayList<>(List.of(store.workspace()))
        );
        ExecutionContextImpl context = new ExecutionContextImpl();
        context.setConfigProperty("keepModeling", true);
        ExecutionDiagnostic execution = executor.execute(
            context,
            new ModelExtent[]{extent}
        );
        executor.cleanup();
        assertEquals(
            Diagnostic.OK,
            execution.getSeverity(),
            execution.getMessage()
        );
        EObject result = (EObject) store.workspace().eGet(
            store.workspace().eClass().getEStructuralFeature("result")
        );
        assertTrue(Boolean.TRUE.equals(
            result.eGet(result.eClass().getEStructuralFeature("success"))
        ));

        store.save();
        LifecycleStore reloaded = new LifecycleStore(store.root());
        EObject persistedMachine =
            activeEntity(reloaded.workspace(), "SM-VARIABLES");
        List<EObject> persistedVariables =
            eobjects(persistedMachine, "variables");
        EObject persistedTotal = persistedVariables.stream()
            .filter(variable -> "total".equals(entityString(variable, "name")))
            .findFirst()
            .orElseThrow();
        EObject persistedEnabled = persistedVariables.stream()
            .filter(variable -> "enabled".equals(entityString(variable, "name")))
            .findFirst()
            .orElseThrow();
        EObject persistedTransition =
            eobjects(persistedMachine, "transitions").get(0);
        List<EObject> persistedAssignments =
            eobjects(persistedTransition, "assignments");

        assertEquals("Real", entityString(persistedTotal, "type"));
        assertEquals("0.0", entityString(persistedTotal, "initialValue"));
        assertEquals("Boolean", entityString(persistedEnabled, "type"));
        assertEquals("true", entityString(persistedEnabled, "initialValue"));
        assertEquals(
            "enabled and input > total",
            entityString(persistedTransition, "guard")
        );
        assertEquals(2, persistedAssignments.size());
        assertSame(
            persistedTotal,
            entityReference(persistedAssignments.get(0), "variableRef")
        );
        assertEquals(
            "total + input",
            entityString(persistedAssignments.get(0), "value")
        );
        assertSame(
            persistedEnabled,
            entityReference(persistedAssignments.get(1), "variableRef")
        );
        assertEquals(
            "false",
            entityString(persistedAssignments.get(1), "value")
        );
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
    void preservesDataTypeBaseTypesAcrossCrud() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("data-type-crud"));
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        LifecycleQvtEngine.Result created = engine.execute(
            store,
            List.of(new LifecycleOperation(
                "CREATE",
                "DATA_TYPE",
                "TYPE-TEMP",
                null,
                "TemperatureC",
                Map.of("base_type", "Real"),
                1
            ))
        );
        assertTrue(created.successful(), created.diagnostic());

        LifecycleQvtEngine.Result updated = engine.execute(
            store,
            List.of(new LifecycleOperation(
                "UPDATE",
                "DATA_TYPE",
                "TYPE-TEMP",
                null,
                "ThermalValue",
                Map.of(),
                2
            ))
        );
        assertTrue(updated.successful(), updated.diagnostic());

        EObject activeDataType = eobjects(store.workspace(), "entities")
            .stream()
            .filter(entity ->
                "DATA_TYPE".equals(entityString(entity, "kind"))
                    && "TYPE-TEMP".equals(entityString(entity, "id"))
                    && "active".equals(entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
        assertEquals("Real", entityString(activeDataType, "baseType"));
        assertTrue(Files.readString(
            tempDir.resolve(
                "data-type-crud/subsystem-detailed-design/definitions.sysml"
            )
        ).contains(
            "attribute def <'TYPE-TEMP'> ThermalValue :> Real"
        ));

        LifecycleQvtEngine.Result deleted = engine.execute(
            store,
            List.of(operation("DELETE", "DATA_TYPE", "TYPE-TEMP"))
        );
        assertTrue(deleted.successful(), deleted.diagnostic());
        EObject deletedDataType = eobjects(store.workspace(), "entities")
            .stream()
            .filter(entity ->
                "DATA_TYPE".equals(entityString(entity, "kind"))
                    && "TYPE-TEMP".equals(entityString(entity, "id"))
                    && "deleted".equals(entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
        assertEquals("Real", entityString(deletedDataType, "baseType"));
    }

    @Test
    void preservesNativeConstraintDefinitionsAcrossCrud() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("constraint-definitions"));
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        LifecycleOperation create = new LifecycleOperation(
            "CREATE",
            "CONSTRAINT",
            "CNST-MAX-TEMP",
            null,
            "Maximum temperature constraint",
            Map.of(
                "statement",
                "The system must keep temperature below the limit.",
                "constraint",
                "temperatureC <= 90.0",
                "constraint_variables",
                "temperatureC:Real"
            ),
            1
        );
        LifecycleQvtEngine.Result created =
            engine.execute(store, List.of(create));
        assertTrue(created.successful(), created.diagnostic());

        LifecycleQvtEngine.Result updated = engine.execute(
            store,
            List.of(new LifecycleOperation(
                "UPDATE",
                "CONSTRAINT",
                "CNST-MAX-TEMP",
                null,
                "Updated thermal threshold",
                Map.of(),
                2
            ))
        );
        assertTrue(updated.successful(), updated.diagnostic());

        EObject activeConstraint = eobjects(store.workspace(), "entities")
            .stream()
            .filter(entity ->
                "CONSTRAINT".equals(entityString(entity, "kind"))
                    && "CNST-MAX-TEMP".equals(
                        entityString(entity, "id"))
                    && "active".equals(
                        entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
        assertEquals(
            "temperatureC <= 90.0",
            entityString(activeConstraint, "constraintExpression")
        );
        assertEquals(
            "temperatureC:Real",
            entityString(activeConstraint, "constraintVariables")
        );

        String definitions = Files.readString(
            tempDir.resolve(
                "constraint-definitions/system-requirements/"
                    + "definitions.sysml"
            )
        );
        assertTrue(definitions.contains(
            "constraint def <'CNST-MAX-TEMP'> Updated_thermal_threshold"));
        assertTrue(definitions.contains(
            "doc /* The system must keep temperature below the limit. */"));
        assertTrue(definitions.contains("attribute temperatureC : Real;"));
        assertTrue(definitions.contains(
            "constraint {\n            temperatureC <= 90.0\n        }"
        ));
        assertFalse(definitions.contains(
            "attribute constraintExpression : String"));

        LifecycleQvtEngine.Result deleted = engine.execute(
            store,
            List.of(operation("DELETE", "CONSTRAINT", "CNST-MAX-TEMP"))
        );
        assertTrue(deleted.successful(), deleted.diagnostic());
        EObject deletedConstraint = eobjects(store.workspace(), "entities")
            .stream()
            .filter(entity ->
                "CONSTRAINT".equals(entityString(entity, "kind"))
                    && "CNST-MAX-TEMP".equals(
                        entityString(entity, "id"))
                    && "deleted".equals(
                        entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
        assertEquals(
            "temperatureC <= 90.0",
            entityString(deletedConstraint, "constraintExpression")
        );
        assertEquals(
            "temperatureC:Real",
            entityString(deletedConstraint, "constraintVariables")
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
            requirements.contains("RequirementToStakeholderNeed"));
        assertTrue(
            requirements.contains("RequirementToDomainOrSubsystem"));
        assertTrue(
            implementation.contains("StateMachineToBehavior"));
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
    void rendersPartOwnershipAsNestedUsagesAndDeduplicatesDomainLinks()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("nested-part-ownership"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-OWNER",
                        null,
                        "Vehicle",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "SUBSYSTEM",
                        "SUBSYSTEM-CHILD",
                        null,
                        "Powertrain",
                        Map.of("domain", "DOMAIN-OWNER"),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "COMPONENT",
                        "COMPONENT-CHILD",
                        "DOMAIN-OWNER",
                        "DriveUnit",
                        Map.of(),
                        3
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject domain = activeEntity(store.workspace(), "DOMAIN-OWNER");
        EObject subsystem =
            activeEntity(store.workspace(), "SUBSYSTEM-CHILD");
        domain.eSet(
            domain.eClass().getEStructuralFeature("subsystemRefs"),
            List.of(subsystem)
        );
        domain.eSet(
            domain.eClass().getEStructuralFeature("activityId"),
            "architecture-domain"
        );
        subsystem.eSet(
            subsystem.eClass().getEStructuralFeature("activityId"),
            "architecture-subsystem"
        );
        EObject component =
            activeEntity(store.workspace(), "COMPONENT-CHILD");
        component.eSet(
            component.eClass().getEStructuralFeature("activityId"),
            "implementation-detail"
        );
        store.save();
        store.generateArtifacts(result.resultEntityRefs());

        String domainDefinition = Files.readString(
            tempDir.resolve(
                "nested-part-ownership/architecture-domain/definitions.sysml"
            )
        );
        String subsystemDefinition = Files.readString(
            tempDir.resolve(
                "nested-part-ownership/architecture-subsystem/"
                    + "definitions.sysml"
            )
        );
        String componentDefinition = Files.readString(
            tempDir.resolve(
                "nested-part-ownership/implementation-detail/"
                    + "definitions.sysml"
            )
        );
        assertTrue(domainDefinition.contains(
            "part def <'DOMAIN-OWNER'> Vehicle {"));
        assertTrue(subsystemDefinition.contains(
            "part def <'SUBSYSTEM-CHILD'> Powertrain {"));
        assertTrue(componentDefinition.contains(
            "part def <'COMPONENT-CHILD'> DriveUnit {"));
        String nestedSubsystem =
            "part Powertrain_instance : Powertrain;";
        assertTrue(domainDefinition.contains(nestedSubsystem));
        assertEquals(
            domainDefinition.indexOf(nestedSubsystem),
            domainDefinition.lastIndexOf(nestedSubsystem)
        );
        assertTrue(domainDefinition.contains(
            "part DriveUnit_instance : DriveUnit;"));
        assertTrue(domainDefinition.contains(
            "part Vehicle_instance : Vehicle;"));
        assertTrue(subsystemDefinition.contains(
            "part Powertrain_instance : Powertrain;"));
        assertTrue(componentDefinition.contains(
            "part DriveUnit_instance : DriveUnit;"));
        assertTrue(domainDefinition.contains(
            "private import 'Lifecycle Architecture Subsystem'::*;"));
        assertTrue(domainDefinition.contains(
            "private import 'Lifecycle Implementation Detail'::*;"));
        String allDefinitions =
            domainDefinition + subsystemDefinition + componentDefinition;
        assertFalse(allDefinitions.contains(
            "dependency SUBSYSTEM-CHILD_domainRef_DOMAIN-OWNER"));
        assertFalse(allDefinitions.contains(
            "dependency DOMAIN-OWNER_subsystemRefs_SUBSYSTEM-CHILD"));
        assertFalse(allDefinitions.contains(
            "dependency COMPONENT-CHILD_parentRef_DOMAIN-OWNER"));
    }

    @Test
    void rejectsDerivationFromNonStakeholderNeed() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("invalid-derivation"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-INVALID",
                        null,
                        "Invalid source",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "REQUIREMENT",
                        "REQ-INVALID",
                        null,
                        "Invalid derivation",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject requirement =
            activeEntity(store.workspace(), "REQ-INVALID");
        EObject domain = activeEntity(store.workspace(), "DOMAIN-INVALID");
        requirement.eSet(
            requirement.eClass().getEStructuralFeature(
                "stakeholderNeedRefs"
            ),
            List.of(domain)
        );
        store.save();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(failure.getMessage().contains(
            "target must be a stakeholder need"));
    }

    @Test
    void rejectsSatisfactionOfNonRequirementTarget() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("invalid-satisfaction"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-NON-REQUIREMENT",
                        null,
                        "Non-requirement target",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "BEHAVIOR",
                        "BEHAVIOR-NON-REQUIREMENT",
                        null,
                        "Behavior with invalid target",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject behavior =
            activeEntity(store.workspace(), "BEHAVIOR-NON-REQUIREMENT");
        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-NON-REQUIREMENT"
        );
        behavior.eSet(
            behavior.eClass().getEStructuralFeature("requirementRef"),
            domain
        );
        store.save();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(failure.getMessage().contains(
            "target must be a requirement"));
    }

    @Test
    void rejectsConstraintAssociationWithNonRequirementTarget()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(
                tempDir.resolve("invalid-constraint-association")
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-NOT-REQUIREMENT",
                        null,
                        "Not a requirement",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONSTRAINT",
                        "CONSTRAINT-NOT-REQUIREMENT",
                        null,
                        "Invalid constraint association",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject constraint =
            activeEntity(store.workspace(), "CONSTRAINT-NOT-REQUIREMENT");
        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-NOT-REQUIREMENT"
        );
        constraint.eSet(
            constraint.eClass().getEStructuralFeature("requirementRef"),
            domain
        );
        store.save();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(failure.getMessage().contains(
            "target must be a requirement"));
    }

    @Test
    void rejectsConopsReferencesWithInvalidTargetKinds()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("invalid-performed-actions"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-PERFORMED-ACTION",
                        null,
                        "Domain without a concept",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONCERN",
                        "CONCERN-PERFORMED-ACTION",
                        null,
                        "Not a concept of operations",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-PERFORMED-ACTION"
        );
        EObject concern = activeEntity(
            store.workspace(),
            "CONCERN-PERFORMED-ACTION"
        );
        domain.eSet(
            domain.eClass().getEStructuralFeature("conopsRef"),
            concern
        );
        store.save();
        IllegalStateException conopsFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(conopsFailure.getMessage().contains(
            "target must be a CONOPS"));
    }

    @Test
    void rejectsConcernReferenceToWrongLifecycleKind() throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("invalid-concern-reference"));
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONOPS",
                        "CONOPS-NOT-CONCERN",
                        null,
                        "Not a concern",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "STAKEHOLDER_NEED",
                        "NEED-INVALID-CONCERN",
                        null,
                        "Invalid concern reference",
                        Map.of("concern", "CONOPS-NOT-CONCERN"),
                        2
                    )
                )
            );

        assertFalse(result.successful());
        assertTrue(result.diagnostic().contains(
            "target must be a CONCERN"));
    }

    @Test
    void rejectsVerificationObjectiveForNonRequirementTarget()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(
                tempDir.resolve("invalid-verification-objective")
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-NOT-REQUIREMENT",
                        null,
                        "Not a requirement",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_SUITE",
                        "SUITE-NOT-REQUIREMENT",
                        null,
                        "Invalid test suite",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject suite =
            activeEntity(store.workspace(), "SUITE-NOT-REQUIREMENT");
        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-NOT-REQUIREMENT"
        );
        suite.eSet(
            suite.eClass().getEStructuralFeature("requirementRef"),
            domain
        );
        store.save();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(failure.getMessage().contains(
            "target must be a requirement"));
    }

    @Test
    void rejectsVerificationRelationshipsWithInvalidTargetKinds()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(
                tempDir.resolve("invalid-verification-relationships")
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-INVALID-VERIFICATION",
                        null,
                        "Invalid verification target",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_SUITE",
                        "SUITE-INVALID-VERIFICATION",
                        null,
                        "Test suite",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "TEST_CASE",
                        "CASE-INVALID-VERIFICATION",
                        null,
                        "Test case",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_PLAN",
                        "PLAN-INVALID-VERIFICATION",
                        null,
                        "Verification plan",
                        Map.of(),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VERIFICATION_EVIDENCE",
                        "EVIDENCE-INVALID-VERIFICATION",
                        null,
                        "Verification evidence",
                        Map.of(),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "VALIDATION_SCENARIO",
                        "SCENARIO-INVALID-VERIFICATION",
                        null,
                        "Validation scenario",
                        Map.of(),
                        6
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-INVALID-VERIFICATION"
        );
        EObject testCase = activeEntity(
            store.workspace(),
            "CASE-INVALID-VERIFICATION"
        );
        EObject evidence = activeEntity(
            store.workspace(),
            "EVIDENCE-INVALID-VERIFICATION"
        );
        EObject scenario = activeEntity(
            store.workspace(),
            "SCENARIO-INVALID-VERIFICATION"
        );

        testCase.eSet(
            testCase.eClass().getEStructuralFeature("testSuiteRef"),
            domain
        );
        store.save();
        IllegalStateException hierarchyFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(hierarchyFailure.getMessage().contains(
            "target must be a TEST_SUITE"));

        testCase.eSet(
            testCase.eClass().getEStructuralFeature("testSuiteRef"),
            null
        );
        evidence.eSet(
            evidence.eClass().getEStructuralFeature("testCaseRef"),
            domain
        );
        store.save();
        IllegalStateException testCaseEvidenceFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(testCaseEvidenceFailure.getMessage().contains(
            "target must be a TEST_CASE"));

        evidence.eSet(
            evidence.eClass().getEStructuralFeature("testCaseRef"),
            null
        );
        evidence.eSet(
            evidence.eClass().getEStructuralFeature("verificationPlanRef"),
            domain
        );
        store.save();
        IllegalStateException planEvidenceFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(planEvidenceFailure.getMessage().contains(
            "target must be a VERIFICATION_PLAN"));

        evidence.eSet(
            evidence.eClass().getEStructuralFeature("verificationPlanRef"),
            null
        );
        scenario.eSet(
            scenario.eClass().getEStructuralFeature("conopsRef"),
            domain
        );
        store.save();
        IllegalStateException conopsFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(conopsFailure.getMessage().contains(
            "target must be a CONOPS"));
    }

    @Test
    void rejectsPortAndConnectionRelationshipsWithInvalidTargetKinds()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(
                tempDir.resolve("invalid-port-connections")
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-PORT-OWNER",
                        null,
                        "Port owner",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-PORT-WRONG",
                        null,
                        "Wrong endpoint",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "PORT",
                        "PORT-OWNER",
                        "DOMAIN-PORT-OWNER",
                        "Port",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "PORT",
                        "PORT-OTHER",
                        "DOMAIN-PORT-WRONG",
                        "Other port",
                        Map.of(),
                        4
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "PORT",
                        "PORT-INVALID-OWNER",
                        null,
                        "Port with invalid owner",
                        Map.of(),
                        5
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "INTERFACE",
                        "INTERFACE-INVALID-END",
                        null,
                        "Interface with invalid end",
                        Map.of(),
                        6
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "CONNECTION",
                        "CONNECTION-INVALID-END",
                        null,
                        "Connection with invalid end",
                        Map.of(),
                        7
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject ownerPort = activeEntity(store.workspace(), "PORT-OWNER");
        EObject otherPort = activeEntity(store.workspace(), "PORT-OTHER");
        EObject invalidOwnerPort =
            activeEntity(store.workspace(), "PORT-INVALID-OWNER");
        EObject wrongEndpoint = activeEntity(
            store.workspace(),
            "DOMAIN-PORT-WRONG"
        );
        EObject interfaceEntity =
            activeEntity(store.workspace(), "INTERFACE-INVALID-END");
        EObject connection =
            activeEntity(store.workspace(), "CONNECTION-INVALID-END");

        invalidOwnerPort.eSet(
            invalidOwnerPort.eClass().getEStructuralFeature("parentRef"),
            ownerPort
        );
        store.save();
        IllegalStateException ownerFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(ownerFailure.getMessage().contains(
            "target must be a part definition"));

        invalidOwnerPort.eSet(
            invalidOwnerPort.eClass().getEStructuralFeature("parentRef"),
            null
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("sourcePortRef"),
            wrongEndpoint
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("targetPortRef"),
            ownerPort
        );
        store.save();
        IllegalStateException connectionEndpointFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(connectionEndpointFailure.getMessage().contains(
            "target must be a PORT"));

        connection.eSet(
            connection.eClass().getEStructuralFeature("sourcePortRef"),
            null
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("targetPortRef"),
            null
        );
        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("sourcePortRef"),
            wrongEndpoint
        );
        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("targetPortRef"),
            ownerPort
        );
        store.save();
        IllegalStateException interfaceEndpointFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(interfaceEndpointFailure.getMessage().contains(
            "target must be a PORT"));

        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("sourcePortRef"),
            null
        );
        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("targetPortRef"),
            null
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("sourcePortRef"),
            ownerPort
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("targetPortRef"),
            ownerPort
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("interfaceRef"),
            wrongEndpoint
        );
        store.save();
        IllegalStateException interfaceTypeFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(interfaceTypeFailure.getMessage().contains(
            "target must be an INTERFACE"));

        connection.eSet(
            connection.eClass().getEStructuralFeature("interfaceRef"),
            null
        );
        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("sourcePortRef"),
            ownerPort
        );
        interfaceEntity.eSet(
            interfaceEntity.eClass().getEStructuralFeature("targetPortRef"),
            otherPort
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("sourcePortRef"),
            ownerPort
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("targetPortRef"),
            ownerPort
        );
        connection.eSet(
            connection.eClass().getEStructuralFeature("interfaceRef"),
            interfaceEntity
        );
        store.save();
        IllegalStateException mismatchedInterfaceFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(mismatchedInterfaceFailure.getMessage().contains(
            "endpoint ports must match the interface's typed ends"));
    }

    @Test
    void rejectsAllocationImplementationAndReleaseLinksWithoutEndpoints()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(
                tempDir.resolve("invalid-native-allocations")
            );
        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-NATIVE-LINKS",
                        null,
                        "Domain",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "ALLOCATION",
                        "ALLOCATION-NATIVE-LINKS",
                        null,
                        "Allocation",
                        Map.of(),
                        2
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "BUILD_TARGET",
                        "BUILD-TARGET-NATIVE-LINKS",
                        null,
                        "Build target",
                        Map.of(),
                        3
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "RELEASE",
                        "RELEASE-NATIVE-LINKS",
                        null,
                        "Release",
                        Map.of(),
                        4
                    )
                )
            );
        assertTrue(result.successful(), result.diagnostic());

        EObject domain = activeEntity(
            store.workspace(),
            "DOMAIN-NATIVE-LINKS"
        );
        EObject allocation = activeEntity(
            store.workspace(),
            "ALLOCATION-NATIVE-LINKS"
        );
        EObject buildTarget = activeEntity(
            store.workspace(),
            "BUILD-TARGET-NATIVE-LINKS"
        );
        EObject release = activeEntity(
            store.workspace(),
            "RELEASE-NATIVE-LINKS"
        );

        buildTarget.eSet(
            buildTarget.eClass().getEStructuralFeature(
                "cppImplementationRef"
            ),
            domain
        );
        store.save();
        IllegalStateException implementationFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(implementationFailure.getMessage().contains(
            "target must be a CPP_IMPLEMENTATION"));

        buildTarget.eSet(
            buildTarget.eClass().getEStructuralFeature(
                "cppImplementationRef"
            ),
            null
        );
        domain.eSet(
            domain.eClass().getEStructuralFeature("allocationRef"),
            domain
        );
        store.save();
        IllegalStateException allocationTargetFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(allocationTargetFailure.getMessage().contains(
            "target must be an ALLOCATION"));

        domain.eSet(
            domain.eClass().getEStructuralFeature("allocationRef"),
            allocation
        );
        store.save();
        IllegalStateException domainEndpointFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(domainEndpointFailure.getMessage().contains(
            "action endpoint is required"));

        domain.eSet(
            domain.eClass().getEStructuralFeature("allocationRef"),
            null
        );
        buildTarget.eSet(
            buildTarget.eClass().getEStructuralFeature("allocationRef"),
            allocation
        );
        store.save();
        IllegalStateException implementationEndpointFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(implementationEndpointFailure.getMessage().contains(
            "action endpoint is required"));

        buildTarget.eSet(
            buildTarget.eClass().getEStructuralFeature("allocationRef"),
            null
        );
        release.eSet(
            release.eClass().getEStructuralFeature("buildTargetRef"),
            domain
        );
        store.save();
        IllegalStateException buildTargetFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(buildTargetFailure.getMessage().contains(
            "target must be a BUILD_TARGET"));

        release.eSet(
            release.eClass().getEStructuralFeature("buildTargetRef"),
            null
        );
        release.eSet(
            release.eClass().getEStructuralFeature("deploymentRef"),
            domain
        );
        store.save();
        IllegalStateException deploymentFailure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(result.resultEntityRefs())
        );
        assertTrue(deploymentFailure.getMessage().contains(
            "target must be a DEPLOYMENT"));
    }

    @Test
    void executesBatteryQvtoExampleWithSemanticStateMachine()
        throws Exception {
        Path workspace = tempDir.resolve("battery-example");
        LifecycleQvtEngine.Result result =
            new LifecycleQvtProgram().execute(
                new LifecycleStore(workspace),
                Path.of("examples/battery_lifecycle.qvto"),
                false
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
        assertTrue(
            cpp.contains("stateMachineVariable_heatCycleCount_"),
            cpp
        );
        assertTrue(cpp.contains(
            "stateMachineVariable_sensorFaultLatched_ = nextValue"
        ));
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
        EObject entrypointState =
            entityReference(machine, "entrypointState");
        assertTrue(entrypointState != null);
        assertEquals("HOLD", entityString(entrypointState, "name"));
        List<EObject> states = eobjects(machine, "states");
        assertTrue(states.contains(entrypointState));
        for (EObject transition : eobjects(machine, "transitions")) {
            assertTrue(states.contains(
                entityReference(transition, "sourceState")
            ));
            assertTrue(states.contains(
                entityReference(transition, "targetState")
            ));
        }
        EObject subsystem = activeEntity(store.workspace(), "SUB-THERMAL");
        EObject behavior = activeEntity(
            store.workspace(),
            "BEH-HEATER-CONTROL"
        );
        EObject temperatureRequirement = activeEntity(
            store.workspace(),
            "REQ-TEMP-RANGE"
        );
        EObject sensorFaultRequirement = activeEntity(
            store.workspace(),
            "REQ-SENSOR-FAULT"
        );
        EObject safetyNeed = activeEntity(
            store.workspace(),
            "NEED-BMS-SAFETY"
        );
        EObject sensorNeed = activeEntity(
            store.workspace(),
            "NEED-BMS-SENSOR-FAULT"
        );
        assertSame(
            safetyNeed,
            eobjects(temperatureRequirement, "stakeholderNeedRefs").get(0)
        );
        assertSame(
            sensorNeed,
            eobjects(sensorFaultRequirement, "stakeholderNeedRefs").get(0)
        );
        assertSame(
            subsystem,
            eobjects(behavior, "subsystemRefs").get(0)
        );
        assertSame(
            temperatureRequirement,
            eobjects(behavior, "requirementRefs").get(0)
        );
        assertSame(behavior, entityReference(machine, "behaviorRef"));
        assertSame(
            subsystem,
            eobjects(temperatureRequirement, "subsystemRefs").get(0)
        );
        EObject artifact = eobjects(store.workspace(), "cppArtifacts").stream()
            .filter(candidate ->
                "SM-GEN-HEATER-COMMAND".equals(
                    entityString(candidate, "id")
                ))
            .findFirst()
            .orElseThrow();
        assertSame(machine, entityReference(artifact, "stateMachine"));
        assertNull(
            artifact.eClass().getEStructuralFeature("entrypointRef")
        );
        assertEquals(4, eobjects(machine, "states").size());
        assertEquals(2, eobjects(machine, "inputs").size());
        List<EObject> variables = eobjects(machine, "variables");
        assertEquals(2, variables.size());
        EObject heatCycleCount = variables.stream()
            .filter(variable ->
                "heatCycleCount".equals(entityString(variable, "name")))
            .findFirst()
            .orElseThrow();
        EObject sensorFaultLatched = variables.stream()
            .filter(variable ->
                "sensorFaultLatched".equals(entityString(variable, "name")))
            .findFirst()
            .orElseThrow();
        assertEquals("Real", entityString(heatCycleCount, "type"));
        assertEquals("0.0", entityString(heatCycleCount, "initialValue"));
        assertEquals("Boolean", entityString(sensorFaultLatched, "type"));
        assertEquals(
            "false",
            entityString(sensorFaultLatched, "initialValue")
        );
        EObject holdToHeat = eobjects(machine, "transitions").stream()
            .filter(transition ->
                "HOLD".equals(entityString(
                    entityReference(transition, "sourceState"),
                    "name"
                ))
                    && "HEAT".equals(entityString(
                        entityReference(transition, "targetState"),
                        "name"
                    ))
            )
            .findFirst()
            .orElseThrow();
        List<EObject> holdToHeatAssignments =
            eobjects(holdToHeat, "assignments");
        assertEquals(2, holdToHeatAssignments.size());
        assertSame(
            heatCycleCount,
            entityReference(holdToHeatAssignments.get(0), "variableRef")
        );
        assertEquals(
            "heatCycleCount + 1.0",
            entityString(holdToHeatAssignments.get(0), "value")
        );
        assertSame(
            sensorFaultLatched,
            entityReference(holdToHeatAssignments.get(1), "variableRef")
        );
        assertEquals(
            "false",
            entityString(holdToHeatAssignments.get(1), "value")
        );
        LifecycleStore variableRoundTrip = new LifecycleStore(workspacePath);
        EObject reloadedMachine = activeEntity(
            variableRoundTrip.workspace(),
            "SM-GEN-HEATER-COMMAND"
        );
        EObject reloadedHeatCycleCount =
            eobjects(reloadedMachine, "variables").stream()
                .filter(variable ->
                    "heatCycleCount".equals(entityString(variable, "name")))
                .findFirst()
                .orElseThrow();
        EObject reloadedHoldToHeat =
            eobjects(reloadedMachine, "transitions").stream()
                .filter(transition ->
                    "HOLD".equals(entityString(
                        entityReference(transition, "sourceState"),
                        "name"
                    ))
                        && "HEAT".equals(entityString(
                            entityReference(transition, "targetState"),
                            "name"
                        ))
                )
                .findFirst()
                .orElseThrow();
        assertSame(
            reloadedHeatCycleCount,
            entityReference(
                eobjects(reloadedHoldToHeat, "assignments").get(0),
                "variableRef"
            )
        );
        assertEquals(14, eobjects(machine, "transitions").size());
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
        assertTrue(generated.contains(
            "state_ == SmGenHeaterCommandState::HOLD"
        ));
        String header = Files.readString(
            workspacePath.resolve(
                "software-implementation/cpp_implementation/"
                    + "SM-GEN-HEATER-COMMAND.hpp"
            )
        );
        assertTrue(header.contains(
            "SmGenHeaterCommandState step("
                + "double temperatureC, bool sensorValid)"
        ));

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
                + "Sensor_fault_safe_off_REQ_SENSOR_FAULT"));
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
            "private import 'Lifecycle Stakeholder Needs'::*;"));
        assertTrue(requirements.contains(
            "private import RequirementDerivation::*;"));
        assertTrue(requirements.contains(
            "metadata <'REQ-TEMP-RANGE_conopsRef_CONOPS-BMS-THERMAL'>"));
        assertTrue(requirements.contains(
            " : LifecycleOperationalContext about "));
        assertFalse(requirements.contains(
            "dependency REQ_TEMP_RANGE_conopsRef_CONOPS_BMS_THERMAL"));
        assertTrue(requirements.contains(
            "end #original ::> Battery_safe_operating_range_usage;"));
        assertTrue(requirements.contains(
            "end #derive ::> Battery_temperature_range_usage;"));
        assertTrue(requirements.contains(
            "end #original ::> Sensor_fault_safe_off_usage;"));
        assertTrue(requirements.contains(
            "end #derive ::> "
                + "Sensor_fault_safe_off_REQ_SENSOR_FAULT_usage;"));
        assertFalse(requirements.contains(
            "dependency REQ_TEMP_RANGE_stakeholderNeedRefs_"
                + "NEED_BMS_SAFETY"));
        assertFalse(requirements.contains(
            "dependency REQ_SENSOR_FAULT_stakeholderNeedRefs_"
                + "NEED_BMS_SENSOR_FAULT"));
        assertTrue(requirements.contains(
            "subject domainSubject_DOMAIN_BMS : "));
        assertTrue(requirements.contains(
            " : LifecycleRequirementSubsystemSubject about "));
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
            "enum def SmGenHeaterCommandState"));
        assertTrue(softwareImplementation.contains(
            "state def <'SM-GEN-HEATER-COMMAND'> "
                + "SM_GEN_HEATER_COMMAND"));
        assertTrue(softwareImplementation.contains(
            "metadata def LifecycleStateMachineBehaviorReference;"));
        assertTrue(softwareImplementation.contains(
            "SM-GEN-HEATER-COMMAND_behaviorRef_BEH-HEATER-CONTROL"));
        assertFalse(softwareImplementation.contains(
            "dependency SM_GEN_HEATER_COMMAND_entrypointRef_"
                + "ENTRY_GENERATE_HEATER_COMMAND"));
        assertFalse(
            softwareImplementation.contains("attribute entrypointRef"));
        assertTrue(softwareImplementation.contains(
            "in attribute temperatureC : Real;"));
        assertTrue(softwareImplementation.contains(
            "out attribute result : SmGenHeaterCommandState;"));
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

        LifecycleStore reloaded = new LifecycleStore(workspacePath);
        EObject persistedMachine = eobjects(
            reloaded.workspace(),
            "entities"
        ).stream()
            .filter(entity ->
                "StateMachine".equals(entity.eClass().getName()))
            .findFirst()
            .orElseThrow();
        EObject persistedEntrypointState =
            entityReference(persistedMachine, "entrypointState");
        assertEquals("HOLD", entityString(persistedEntrypointState, "name"));
        assertTrue(eobjects(persistedMachine, "states")
            .contains(persistedEntrypointState));
        EObject persistedTemperatureRequirement = activeEntity(
            reloaded.workspace(),
            "REQ-TEMP-RANGE"
        );
        EObject persistedSafetyNeed = activeEntity(
            reloaded.workspace(),
            "NEED-BMS-SAFETY"
        );
        assertSame(
            persistedSafetyNeed,
            eobjects(
                persistedTemperatureRequirement,
                "stakeholderNeedRefs"
            ).get(0)
        );
    }

    @Test
    void persistsNativeWorkspaceExtensionsAndMultipleConcernReferences()
        throws Exception {
        Path source = tempDir.resolve("workspace-extensions.qvto");
        Files.writeString(source, """
            modeltype LIFECYCLE uses lifecycle('urn:qvt:lifecycle');
            transformation WorkspaceExtensions(inout lifecycle : LIFECYCLE);

            main() {
              var workspace : LifecycleWorkspace :=
                lifecycle.objects()[LifecycleWorkspace]->asSequence()->first();
              var first := object LifecycleEntity { id := 'CONCERN-A'; };
              var second := object LifecycleEntity { id := 'CONCERN-B'; };
              workspace.scenarios += object ExecutableScenario {
                id := 'SCENARIO-1';
                name := 'Warmup';
                machineId := 'SM-LATER';
                steps += object ScenarioStep {
                  id := 'STEP-1';
                  fixture := 'reset';
                  inputs += object ScenarioInput { input := 'temperature'; value := '18'; };
                  assertions += object ScenarioAssertion {
                    id := 'ASSERT-1'; check := 'heater'; value := 'on';
                    requirementId := 'REQ-LATER';
                  };
                };
              };
              workspace.requestEndpoints += object RequestEndpoint {
                id := 'ENDPOINT-1'; name := 'Read'; subsystemId := 'SUB-LATER';
                requestType := 'ReadTemperature'; replyType := 'Temperature';
              };
              workspace.domainConopsLinks += object DomainConopsLink {
                domainId := 'DOMAIN-LATER'; conopsId := 'CONOPS-LATER';
              };
              workspace.operations += object LifecycleRequest {
                operator := 'CREATE'; kind := 'CONCERN'; id := first.id;
                name := 'Temperature'; entity := first;
              };
              workspace.operations += object LifecycleRequest {
                operator := 'CREATE'; kind := 'CONCERN'; id := second.id;
                name := 'Energy'; entity := second;
              };
              workspace.operations += object LifecycleRequest {
                operator := 'CREATE'; kind := 'STAKEHOLDER_NEED'; id := 'NEED-1';
                name := 'Warm efficiently'; concernRef += first; concernRef += second;
              };
            }
            """);
        Path workspacePath = tempDir.resolve("workspace-extensions");
        LifecycleQvtEngine.Result result = new LifecycleQvtProgram().execute(
            new LifecycleStore(workspacePath), source, false
        );
        assertTrue(result.successful(), result.diagnostic());

        EObject workspace = new LifecycleStore(workspacePath).workspace();
        EObject need = activeEntity(workspace, "NEED-1");
        List<EObject> concerns = List.of(
            activeEntity(workspace, "CONCERN-A"),
            activeEntity(workspace, "CONCERN-B")
        );
        assertEquals(concerns, eobjects(need, "concernRef"));
        assertEquals(concerns, eobjects(
            eobjects(workspace, "operations").get(0), "concernRef"
        ));
        String sysml = Files.readString(workspacePath.resolve(
            "stakeholder-needs/definitions.sysml"
        ));
        assertTrue(sysml.contains("NEED-1_concernRef_CONCERN-A"));
        assertTrue(sysml.contains("NEED-1_concernRef_CONCERN-B"));

        EObject scenario = eobjects(workspace, "scenarios").get(0);
        assertEquals("SM-LATER", entityString(scenario, "machineId"));
        EObject step = eobjects(scenario, "steps").get(0);
        assertEquals("reset", entityString(step, "fixture"));
        EObject input = eobjects(step, "inputs").get(0);
        assertEquals("temperature", entityString(input, "input"));
        assertEquals("18", entityString(input, "value"));
        EObject assertion = eobjects(step, "assertions").get(0);
        assertEquals("REQ-LATER", entityString(assertion, "requirementId"));
        EObject endpoint = eobjects(workspace, "requestEndpoints").get(0);
        assertEquals("SUB-LATER", entityString(endpoint, "subsystemId"));
        assertEquals("ReadTemperature", entityString(endpoint, "requestType"));
        assertEquals("Temperature", entityString(endpoint, "replyType"));
        EObject link = eobjects(workspace, "domainConopsLinks").get(0);
        assertEquals("DOMAIN-LATER", entityString(link, "domainId"));
        assertEquals("CONOPS-LATER", entityString(link, "conopsId"));
    }

    @Test
    void updatesStakeholderConcernListsWithoutChangingChangeRequestCardinality() {
        LifecycleStore store = new LifecycleStore(tempDir.resolve("concern-lists"));
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        LifecycleScript script = new LifecycleScriptParser().parse("""
            create concern CONCERN-A {
              name = Temperature
            }
            create concern CONCERN-B {
              name = Energy
            }
            create stakeholder_need NEED-1 {
              name = Warm efficiently
            }
            update stakeholder_need NEED-1 {
              concern = [$CONCERN-A, $CONCERN-B]
            }
            update stakeholder_need NEED-1 {
              name = Warm safely and efficiently
            }
            """);
        assertTrue(script.diagnostics().isEmpty(), script.diagnostics().toString());
        LifecycleQvtEngine.Result result = engine.execute(store, script.operations());
        assertTrue(result.successful(), result.diagnostic());
        assertEquals(List.of(
            activeEntity(store.workspace(), "CONCERN-A"),
            activeEntity(store.workspace(), "CONCERN-B")
        ), eobjects(activeEntity(store.workspace(), "NEED-1"), "concernRef"));

        result = engine.execute(store, List.of(new LifecycleOperation(
            "UPDATE", "STAKEHOLDER_NEED", "NEED-1", null, null,
            Map.of("concern", "$CONCERN-B"), 1
        )));
        assertTrue(result.successful(), result.diagnostic());
        assertEquals(List.of(activeEntity(store.workspace(), "CONCERN-B")),
            eobjects(activeEntity(store.workspace(), "NEED-1"), "concernRef"));

        LifecycleScript clear = new LifecycleScriptParser().parse("""
            update stakeholder_need NEED-1 {
              concern = []
            }
            """);
        assertTrue(clear.diagnostics().isEmpty(), clear.diagnostics().toString());
        result = engine.execute(store, clear.operations());
        assertTrue(result.successful(), result.diagnostic());
        assertTrue(eobjects(activeEntity(store.workspace(), "NEED-1"), "concernRef")
            .isEmpty());

        result = engine.execute(store, List.of(new LifecycleOperation(
            "CREATE", "CHANGE_REQUEST", "CHANGE-1", null, "Change",
            Map.of("concern", "[$CONCERN-A, $CONCERN-B]"), 1
        )));
        assertFalse(result.successful());
        assertTrue(result.diagnostic().contains("Only stakeholder needs"));
    }

    @Test
    void resolvesBoundaryIdsIntoDirectReferencesAndRebindsRevisions() {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("direct-references"));
        LifecycleQvtEngine engine = new LifecycleQvtEngine();
        LifecycleOperation need = new LifecycleOperation(
            "CREATE",
            "STAKEHOLDER_NEED",
            "NEED-DIRECT",
            null,
            "Direct reference need",
            java.util.Map.of("concern", "CONCERN-DIRECT"),
            1
        );
        LifecycleQvtEngine.Result created = engine.execute(
            store,
            List.of(
                operation("CREATE", "CONCERN", "CONCERN-DIRECT"),
                need
            )
        );
        assertTrue(created.successful(), created.diagnostic());

        EObject previousConcern =
            activeEntity(store.workspace(), "CONCERN-DIRECT");
        EObject activeNeed = activeEntity(store.workspace(), "NEED-DIRECT");
        assertSame(
            previousConcern,
            eobjects(activeNeed, "concernRef").get(0)
        );

        LifecycleQvtEngine.Result updated = engine.execute(
            store,
            List.of(operation("UPDATE", "CONCERN", "CONCERN-DIRECT"))
        );
        assertTrue(updated.successful(), updated.diagnostic());
        EObject currentConcern =
            activeEntity(store.workspace(), "CONCERN-DIRECT");
        activeNeed = activeEntity(store.workspace(), "NEED-DIRECT");
        assertTrue(previousConcern != currentConcern);
        assertEquals(List.of(currentConcern), eobjects(activeNeed, "concernRef"));

        LifecycleQvtEngine.Result requested = engine.execute(
            store,
            List.of(operation("REQUEST", "STAKEHOLDER_NEED", "NEED-DIRECT"))
        );
        assertTrue(requested.successful(), requested.diagnostic());
        assertEquals(List.of("NEED-DIRECT"), requested.resultEntityRefs());
        EObject result = (EObject) store.workspace().eGet(
            store.workspace().eClass().getEStructuralFeature("result")
        );
        assertSame(
            activeNeed,
            eobjects(result, "resultEntityRefs").get(0)
        );
    }

    @Test
    void rejectsUnknownBoundaryReferenceIds() {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("unknown-reference"));
        LifecycleOperation invalid = new LifecycleOperation(
            "CREATE",
            "STAKEHOLDER_NEED",
            "NEED-UNKNOWN",
            null,
            "Need with missing concern",
            java.util.Map.of("concern", "CONCERN-MISSING"),
            1
        );

        LifecycleQvtEngine.Result result =
            new LifecycleQvtEngine().execute(store, List.of(invalid));

        assertFalse(result.successful());
        assertTrue(result.diagnostic().contains("CONCERN-MISSING"));
        assertTrue(eobjects(store.workspace(), "entities").isEmpty());
        assertFalse(Files.exists(
            tempDir.resolve("unknown-reference/lifecycle.xmi")
        ));
    }

    @Test
    void rejectsUnmappedLifecycleRelationshipsWithEndpointDiagnostic()
        throws Exception {
        LifecycleStore store =
            new LifecycleStore(tempDir.resolve("unmapped-reference"));
        LifecycleQvtEngine.Result generated =
            new LifecycleQvtEngine().execute(
                store,
                List.of(
                    new LifecycleOperation(
                        "CREATE",
                        "CONCERN",
                        "CONCERN-UNMAPPED",
                        null,
                        "Unsupported relationship source",
                        Map.of(),
                        1
                    ),
                    new LifecycleOperation(
                        "CREATE",
                        "DOMAIN",
                        "DOMAIN-UNMAPPED",
                        null,
                        "Unsupported relationship target",
                        Map.of(),
                        2
                    )
                )
            );
        assertTrue(generated.successful(), generated.diagnostic());

        EObject concern =
            activeEntity(store.workspace(), "CONCERN-UNMAPPED");
        EObject domain = activeEntity(store.workspace(), "DOMAIN-UNMAPPED");
        concern.eSet(
            concern.eClass().getEStructuralFeature("requirementRef"),
            domain
        );

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> store.generateArtifacts(generated.resultEntityRefs())
        );
        assertTrue(failure.getMessage().contains(
            "CONCERN-UNMAPPED.requirementRef -> DOMAIN-UNMAPPED"
        ));
        assertTrue(failure.getMessage().contains(
            "no native mapping is defined"
        ));
    }

    @Test
    void migratesLegacyStringReferencesWhenLoadingWorkspace()
        throws Exception {
        Path workspacePath = tempDir.resolve("legacy-workspace");
        Files.createDirectories(workspacePath);
        Files.writeString(
            workspacePath.resolve("lifecycle.xmi"),
            """
                <?xml version="1.0" encoding="UTF-8"?>
                <lifecycle:LifecycleWorkspace
                    xmi:version="2.0"
                    xmlns:xmi="http://www.omg.org/XMI"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    xmlns:lifecycle="urn:qvt:lifecycle">
                  <entities id="CONCERN-LEGACY" kind="CONCERN"
                      name="Legacy concern" status="active" revision="1"/>
                  <entities id="DOMAIN-LEGACY" kind="DOMAIN"
                      name="Legacy domain" status="active" revision="1"/>
                  <entities id="SUBSYSTEM-LEGACY" kind="SUBSYSTEM"
                      name="Legacy subsystem" status="active" revision="1"
                      parentId="DOMAIN-LEGACY"/>
                  <entities id="NEED-LEGACY" kind="STAKEHOLDER_NEED"
                      name="Legacy need" status="active" revision="1"
                      concernRef="CONCERN-LEGACY"/>
                  <entities id="CONOPS-LEGACY" kind="CONOPS"
                      name="Legacy CONOPS" status="active" revision="1">
                    <stakeholderNeedRefs>NEED-LEGACY</stakeholderNeedRefs>
                  </entities>
                  <entities xsi:type="lifecycle:StateMachine"
                      id="SM-LEGACY" kind="CPP_IMPLEMENTATION"
                      name="Legacy state machine" status="active"
                      revision="1" initialState="OFF">
                    <inputParameters>value:Real</inputParameters>
                    <outputStates>OFF</outputStates>
                    <outputStates>ON</outputStates>
                    <transitionRules>OFF -&gt; ON when value &gt; 0.0</transitionRules>
                  </entities>
                  <operations xsi:type="lifecycle:LifecycleOperation"
                      operator="CREATE" kind="STAKEHOLDER_NEED"
                      id="NEED-LEGACY" parentId="DOMAIN-LEGACY"
                      concernId="CONCERN-LEGACY"
                      subsystemId="SUBSYSTEM-LEGACY"/>
                  <traces id="TRACE-LEGACY" kind="test"
                      sourceRef="NEED-LEGACY"
                      targetRef="CONCERN-LEGACY" status="active"/>
                  <cppArtifacts id="SM-LEGACY"
                      entrypointRef="CONCERN-LEGACY"
                      stateMachine="//@entities.5"/>
                  <result success="true" diagnostic="">
                    <resultEntityRefs>NEED-LEGACY</resultEntityRefs>
                  </result>
                </lifecycle:LifecycleWorkspace>
                """
        );

        LifecycleStore store = new LifecycleStore(workspacePath);
        EObject concern = activeEntity(store.workspace(), "CONCERN-LEGACY");
        EObject need = activeEntity(store.workspace(), "NEED-LEGACY");
        EObject subsystem =
            activeEntity(store.workspace(), "SUBSYSTEM-LEGACY");
        EObject conops = activeEntity(store.workspace(), "CONOPS-LEGACY");
        EObject machine = activeEntity(store.workspace(), "SM-LEGACY");
        EObject operation =
            eobjects(store.workspace(), "operations").get(0);
        EObject trace = eobjects(store.workspace(), "traces").get(0);
        EObject artifact =
            eobjects(store.workspace(), "cppArtifacts").get(0);
        EObject result = (EObject) store.workspace().eGet(
            store.workspace().eClass().getEStructuralFeature("result")
        );

        assertEquals(List.of(concern), eobjects(need, "concernRef"));
        assertSame(
            activeEntity(store.workspace(), "DOMAIN-LEGACY"),
            entityReference(subsystem, "parentRef")
        );
        assertSame(
            need,
            eobjects(conops, "stakeholderNeedRefs").get(0)
        );
        EObject entrypointState =
            entityReference(machine, "entrypointState");
        assertEquals("OFF", entityString(entrypointState, "name"));
        EObject input = eobjects(machine, "inputs").get(0);
        assertEquals("value", entityString(input, "name"));
        assertEquals("Real", entityString(input, "type"));
        EObject transition = eobjects(machine, "transitions").get(0);
        assertSame(
            entrypointState,
            entityReference(transition, "sourceState")
        );
        assertSame(
            eobjects(machine, "states").get(1),
            entityReference(transition, "targetState")
        );
        assertSame(
            activeEntity(store.workspace(), "DOMAIN-LEGACY"),
            entityReference(operation, "parentRef")
        );
        assertEquals(List.of(concern), eobjects(operation, "concernRef"));
        assertSame(
            subsystem,
            entityReference(operation, "subsystemRef")
        );
        assertSame(need, entityReference(trace, "sourceRef"));
        assertSame(concern, entityReference(trace, "targetRef"));
        assertNull(
            artifact.eClass().getEStructuralFeature("entrypointRef")
        );
        assertSame(machine, entityReference(artifact, "stateMachine"));
        assertSame(need, eobjects(result, "resultEntityRefs").get(0));

        store.save();
        LifecycleStore reloaded = new LifecycleStore(workspacePath);
        EObject reloadedNeed =
            activeEntity(reloaded.workspace(), "NEED-LEGACY");
        EObject reloadedConcern =
            activeEntity(reloaded.workspace(), "CONCERN-LEGACY");
        assertEquals(
            List.of(reloadedConcern),
            eobjects(reloadedNeed, "concernRef")
        );
    }

    @Test
    void loadsCheckedInBatteryLifecycleOutputWithDirectReferences() {
        LifecycleStore store =
            new LifecycleStore(Path.of("examples/battery_lifecycle_output"));
        EObject concern = activeEntity(
            store.workspace(),
            "CONCERN-BMS-SAFETY"
        );
        EObject need = activeEntity(
            store.workspace(),
            "NEED-BMS-SAFETY"
        );
        EObject machine = activeEntity(
            store.workspace(),
            "SM-GEN-HEATER-COMMAND"
        );
        EObject behavior = activeEntity(
            store.workspace(),
            "BEH-HEATER-CONTROL"
        );
        EObject artifact =
            eobjects(store.workspace(), "cppArtifacts").get(0);

        assertEquals(List.of(concern), eobjects(need, "concernRef"));
        assertSame(behavior, entityReference(machine, "behaviorRef"));
        assertEquals(
            "HOLD",
            entityString(entityReference(machine, "entrypointState"), "name")
        );
        assertSame(machine, entityReference(artifact, "stateMachine"));
        assertTrue(eobjects(store.workspace(), "entities").stream()
            .filter(entity ->
                "ENTRYPOINT".equals(entityString(entity, "kind")))
            .allMatch(entity ->
                "deleted".equals(entityString(entity, "status"))));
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
                    "entrypointState", "HOLD",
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
            "state_ == CppTemplateValidState::HOLD"));
        assertTrue(Files.readString(header).contains(
            "CppTemplateValidState state() const noexcept"));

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
                "Heater",
                "HOLD",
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
    BatteryLifecycle::HeaterMachine machine;
    using BatteryLifecycle::HeaterState;
    assert(machine.state() == HeaterState::HOLD);
    assert(machine.step(20.0) == HeaterState::HEAT);
    assert(machine.step(22.0) == HeaterState::HEAT);
    assert(machine.step(25.0) == HeaterState::HOLD);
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
    void generatedStateMachineAppliesVariableUpdatesSimultaneously()
        throws Exception {
        Path directory = tempDir.resolve("stateful-cpp-variables");
        Files.createDirectories(directory);
        CppStateMachineEmitter.GeneratedFiles generated =
            new CppStateMachineEmitter().generate(
                "c++20",
                "Counter.hpp",
                "Counter",
                "IDLE",
                List.of("increment:Real", "permitted:Boolean"),
                List.of("IDLE", "DONE"),
                List.of(
                    new CppStateMachineEmitter.VariableDeclaration(
                        "count", "Real", "1.0"),
                    new CppStateMachineEmitter.VariableDeclaration(
                        "limit", "Real", "5.0"),
                    new CppStateMachineEmitter.VariableDeclaration(
                        "active", "Boolean", "true")
                ),
                List.of(
                    new CppStateMachineEmitter.Transition(
                        "IDLE",
                        "DONE",
                        "permitted and active and count < limit",
                        List.of(
                            new CppStateMachineEmitter.Assignment(
                                "count", "count + increment"),
                            new CppStateMachineEmitter.Assignment(
                                "limit", "count + 5.0"),
                            new CppStateMachineEmitter.Assignment(
                                "active", "false")
                        )
                    ),
                    new CppStateMachineEmitter.Transition(
                        "DONE",
                        "IDLE",
                        "count == 2.0 and limit == 6.0 and not active",
                        List.of(
                            new CppStateMachineEmitter.Assignment(
                                "count", "count + increment"),
                            new CppStateMachineEmitter.Assignment(
                                "limit", "limit + 1.0"),
                            new CppStateMachineEmitter.Assignment(
                                "active", "true")
                        )
                    )
                )
            );
        Files.writeString(
            directory.resolve("Counter.hpp"),
            generated.header()
        );
        Files.writeString(
            directory.resolve("Counter.cpp"),
            generated.source()
        );
        Path harness = directory.resolve("variable_test.cpp");
        Files.writeString(harness, """
#include "Counter.hpp"
#include <cassert>

int main() {
    BatteryLifecycle::CounterMachine machine;
    using BatteryLifecycle::CounterState;
    assert(machine.step(1.0, true) == CounterState::DONE);
    assert(machine.step(1.0, true) == CounterState::IDLE);
    assert(machine.step(1.0, true) == CounterState::DONE);
    return 0;
}
""");
        Path executable = directory.resolve("variable_test");
        Process compile = new ProcessBuilder(
            "/opt/homebrew/opt/llvm/bin/clang++",
            "-std=c++20",
            directory.resolve("Counter.cpp").toString(),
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
                "entrypointState", "OFF",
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

    private static EObject createLifecycleObject(
        EPackage pkg,
        String className
    ) {
        return pkg.getEFactoryInstance().create(
            LifecycleEcoreMetamodel.classFor(pkg, className)
        );
    }

    private static void setLifecycleFeature(
        EObject object,
        String featureName,
        Object value
    ) {
        object.eSet(
            object.eClass().getEStructuralFeature(featureName),
            value
        );
    }

    @SuppressWarnings("unchecked")
    private static void addLifecycleObject(
        EObject object,
        String featureName,
        EObject value
    ) {
        ((List<EObject>) object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        )).add(value);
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

    private static EObject entityReference(
        EObject object,
        String feature
    ) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(feature)
        );
        return value instanceof EObject target ? target : null;
    }

    private static EObject activeEntity(EObject workspace, String id) {
        return eobjects(workspace, "entities").stream()
            .filter(entity -> id.equals(entityString(entity, "id")))
            .filter(entity ->
                "active".equalsIgnoreCase(entityString(entity, "status")))
            .findFirst()
            .orElseThrow();
    }
}
