# SysML v2 lifecycle QVT-O/R

The lifecycle is defined by Eclipse QVT:

- **QVT-O** is the authoring language and implements C/R/U/D lifecycle
  transactions through typed operations.
- **QVT-R** asserts lifecycle traceability and prerequisite relations.
- Java loads the EMF/Ecore model, invokes Eclipse QVT engines, persists
  the transformed model, and serializes derived SysML/C++ artifacts.

## Architecture

```text
QVT-O authoring program or legacy CRUD request
  -> typed LifecycleOperation requests
  -> thin Java dispatcher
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
by `qvto`, `script`, or `crud`.

The QVT-O authoring API uses typed mappings such as `createRequirement` and
`createStateMachine`, with separate mappings for reads, updates, and deletes.
State machines are composed from typed inputs, states, and transitions before
the request is dispatched to the software-implementation QVT-O operations.

## QVT-O CRUD operators

| Operator | QVT-O lifecycle effect |
|---|---|
| `CREATE` | Create a lifecycle entity |
| `REQUEST` | Read references to active entities |
| `UPDATE` | Create a revision and supersede the prior lifecycle entity |
| `DELETE` | Tombstone an entity |

Additional operators supported by the legacy script format:

| Script operator | Lifecycle operation |
|---|---|
| `state_machine` | Map a semantic state machine and emit a C++ implementation |
| `baseline` | Parsed but not implemented; use `create baseline` |
| `release` | Parsed but not implemented; use `create release` |
| `validate` | Currently returns success without checking trace closure; use `relations` |

## Lifecycle operator flow

These roles and the ordering are illustrative, not enforced by the tool.
Lifecycle operations can be grouped in a QVT-O authoring program or issued
individually with `crud`; `state_machine` and `validate` remain legacy-script
operators. An arrow may group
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
    Developer->>Operations: createStateMachine(), add states and transitions
    Operations->>Workspace: typed state-machine mapping then emit stateful C++20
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

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar qvto \
  --input examples/battery_lifecycle.qvto \
  --workspace target/lifecycle-battery

# Optional compatibility path for older .crud-script files
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar script \
  --input examples/battery_lifecycle.crud-script \
  --workspace target/lifecycle-battery \
  --dry-run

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

SysML v2 and C++ are generated from lifecycle models:

- `src/main/resources/templates/sysml/package.sysml.template`
- the semantic state-machine model and constrained C++20 emitter

SysML definitions are grouped into one `definitions.sysml` file per lifecycle
activity folder; `lifecycle.xmi` stores the complete typed model.
Definitions use their lifecycle names and carry lifecycle IDs in SysML identity
tags. Cross-package references are emitted as named SysML dependencies with the
necessary package imports, rather than as string-valued `*Ref` attributes.
Superseded and deleted revisions remain in `lifecycle.xmi` but are omitted from
the current generated SysML snapshot.

Generated files are toolchain-validated:

- SysML v2 is checked with the bundled Pilot SysML interactive profiler.
- C++ is checked with Clang `-std=c++20 -fsyntax-only`.

The `validate` command loads all activity packages together so cross-package
imports and dependency endpoints resolve in the same SysML model.

The C++ emitter accepts typed inputs, output states, ordered guards and a
required initial state. Each generated machine object retains its current state
between calls; a call with no matching transition keeps the current state.
Transitions name their source and target state, and unsupported expressions or
incomplete machines fail generation. Arbitrary C++ source is not embedded in
the lifecycle model.

Requirements may provide a `constraint` Boolean expression and
`constraint_variables` declarations such as `temperatureC:Real`. These
generate typed SysML requirement attributes and a `require constraint` clause;
natural-language statements are never translated into inferred equations.

## Build

```bash
scripts/download-qvt-libs.sh
mvn test package
```
