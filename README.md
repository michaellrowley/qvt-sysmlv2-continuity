# SysML v2 lifecycle QVT-O/R

The lifecycle is defined by Eclipse QVT:

- **QVT-O** implements C/R/U/D lifecycle transactions.
- **QVT-R** asserts lifecycle traceability and prerequisite relations.
- Java loads the EMF/Ecore model, invokes Eclipse QVT engines, persists
  the transformed model, and serializes derived SysML/C++ artifacts.

## Architecture

```text
Lifecycle script or CRUD request
  -> thin Java adapter
  -> dynamic Lifecycle Ecore model
  -> stage-specific qvt/operations/*Crud.qvto
  -> Eclipse QVT-OML
  -> lifecycle entities and revisions
  -> lifecycle.xmi plus derived SysML/C++ files (unless dry-run)

relations command
  -> Eclipse QVT-R using stage-specific qvt/relations/*.qvtr
  -> traceability relation result
```

Java does not contain the lifecycle mutation policy or prerequisite rules.
Those rules are in the stage-specific QVT-O operations and QVT-R relations.
The `relations` command runs QVT-R explicitly; it is not invoked automatically
by `script` or `crud`.

## QVT-O CRUD operators

| Operator | QVT-O lifecycle effect |
|---|---|
| `CREATE` | Create a lifecycle entity |
| `REQUEST` | Read references to active entities |
| `UPDATE` | Create a revision and supersede the prior lifecycle entity |
| `DELETE` | Tombstone an entity |

Additional script operators:

| Script operator | Lifecycle operation |
|---|---|
| `implement` | Create a C++ implementation entity |
| `baseline` | Parsed but not implemented; use `create baseline` |
| `release` | Parsed but not implemented; use `create release` |
| `validate` | Currently returns success without checking trace closure; use `relations` |

## Lifecycle operator flow

These roles and the ordering are illustrative, not enforced by the tool.
Lifecycle operations can be grouped in a script or issued individually with
`crud`; `implement` and `validate` are script-only. An arrow may group
multiple calls, which execute in the order submitted. Arrows from Operations to
the workspace name the QVT-O mappings applied to the model.

```mermaid
sequenceDiagram
    actor Stakeholder
    actor Systems as Systems engineer
    actor Developer as Software engineer
    actor Verifier as Verification engineer
    actor Release as Release manager
    participant Operations as Lifecycle CLI / QVT-O
    participant Workspace as Lifecycle workspace
    participant Relations as Relations CLI / QVT-R

    Note over Operations,Workspace: Normal runs persist each operation, dry runs do not
    Stakeholder->>Operations: create concern, create stakeholder_need
    Operations->>Workspace: createConcern(), createStakeholderNeed()
    Systems->>Operations: create conops referencing stakeholder needs
    Operations->>Workspace: createConops()
    Systems->>Operations: create domain, create subsystem
    Operations->>Workspace: createArchitectureEntity() for each
    Systems->>Operations: create requirement
    Operations->>Workspace: createRequirement()
    Systems->>Operations: create behavior, create entrypoint for requirement
    Operations->>Workspace: createBehavior(), createEntrypoint()
    Developer->>Operations: implement CPP_ID for ENTRYPOINT_ID in c++20
    Operations->>Workspace: implementCpp()
    Developer->>Operations: create build_target for implementation
    Operations->>Workspace: createBuildTarget()
    Verifier->>Operations: create test_suite, create test_case, create verification_plan
    Operations->>Workspace: createVerificationEntity() for each
    Verifier->>Operations: create verification_evidence
    Operations->>Workspace: createVerificationEntity()
    Verifier->>Operations: create validation_scenario
    Operations->>Workspace: createValidationScenario()
    Verifier->>Relations: relations --workspace PATH
    Relations->>Workspace: Read lifecycle model
    Relations-->>Verifier: execution result or diagnostic
    Release->>Operations: create release for build_target, create baseline for release
    Operations->>Workspace: createReleaseValidationEntity() for each
    Verifier->>Operations: validate (script placeholder, no trace check)
    Verifier->>Relations: relations --workspace PATH
    Relations->>Workspace: Read lifecycle model
    Relations-->>Verifier: execution result or diagnostic
    opt Iterate on a requirement (example for any role)
        alt Read an active requirement
            Systems->>Operations: request requirement
            Operations->>Workspace: readRequirementEntity()
        else Create a revision
            Systems->>Operations: update requirement
            Operations->>Workspace: updateRequirementEntity()
        else Tombstone a requirement
            Systems->>Operations: delete requirement
            Operations->>Workspace: deleteRequirementEntity()
        end
        Verifier->>Relations: relations --workspace PATH
        Relations->>Workspace: Read lifecycle model
        Relations-->>Verifier: execution result or diagnostic
    end
```

## Run

```bash
scripts/build.sh

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar script \
  --input examples/battery_lifecycle.crud-script \
  --workspace target/lifecycle-battery \
  --dry-run

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar script \
  --input examples/battery_lifecycle.crud-script \
  --workspace target/lifecycle-battery

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar relations \
  --workspace target/lifecycle-battery
```

Direct CRUD requests use the same QVT-O bridge:

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar crud create \
  --workspace target/lifecycle-battery \
  --kind DOMAIN \
  --id DOMAIN-BMS \
  --name "Battery Management System"
```

## Generated outputs

SysML v2 and C++ are emitted only from templates:

- `src/main/resources/templates/sysml/package.sysml.template`
- `src/main/resources/templates/cpp/header.hpp.template`
- `src/main/resources/templates/cpp/implementation.cpp.template`

Generated files are toolchain-validated:

- SysML v2 is checked with the bundled Pilot SysML interactive profiler.
- C++ is checked with Clang `-std=c++20 -fsyntax-only`.

Missing C++ source or a missing C++ signature fails generation; placeholder
headers and success-shaped fallback implementations are not emitted.

## Build

```bash
scripts/download-qvt-libs.sh
mvn test package
```
