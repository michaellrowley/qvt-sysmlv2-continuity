# SysML v2 lifecycle QVT-O/R

The lifecycle is defined by Eclipse QVT:

- **QVT-O** is the authoring language and implements C/R/U/D lifecycle
  transactions through typed operations.
- **QVT-R** asserts lifecycle traceability and prerequisite relations.
- Java provides a reference runner for the QVT transformations and persists
  the transformed lifecycle model.
- Artifact generation is consumer-defined. The optional generator API accepts
  providers; the bundled provider under `examples/reference-generator/` emits
  one SysML v2 representation and C++20 state-machine code.

## Architecture

```text
QVT-O authoring program or legacy CRUD request
  -> typed LifecycleOperation requests
  -> Java reference runner
  -> stage-specific qvt/operations/*Crud.qvto
  -> Eclipse QVT-OML
  -> lifecycle model and revisions
  -> lifecycle.xmi
  -> optional LifecycleArtifactGenerator providers
  -> consumer-selected artifacts

relations command
  -> Eclipse QVT-R using stage-specific qvt/relations/*.qvtr
  -> traceability relation result
```

Java does not contain the lifecycle mutation policy or prerequisite rules.
Those rules are in the stage-specific QVT-O operations and QVT-R relations.
The `relations` command runs QVT-R explicitly; it is not invoked automatically
by `qvto`, `script`, or `crud`.

The lifecycle model and QVT transformations define lifecycle data and
traceability, not a required SysML concrete syntax or implementation language.
The Java sources under `src/` are a reference runner, not the normative
contract. Consumers may install their own `LifecycleArtifactGenerator`
provider to map the lifecycle model to a different SysML metamodel, target
language, or toolchain. The provider interface is discovered with Java
`ServiceLoader`; without a provider, QVT operations only persist the lifecycle
model.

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
| `state_machine` | Map a semantic state machine; an installed generator may emit an implementation |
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
    Systems->>Operations: create behavior linked to requirement
    Operations->>Workspace: createBehavior()
    Developer->>Operations: createStateMachine() with entrypoint state
    Operations->>Workspace: typed state-machine mapping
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

java -cp "target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar:target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT-reference-generator.jar" \
  org.github.michaellrowley.sysmlqvt.Main qvto \
  --input examples/battery_lifecycle.qvto \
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

## Reference generator

The bundled example provider is not part of the lifecycle contract. It is
packaged separately from `examples/reference-generator/` and demonstrates one
possible mapping from the lifecycle model to generated files:

It emits activity-scoped SysML v2 files and C++20 state-machine code, and
validates those files with the SysML Pilot implementation and Clang. Its
assumptions and emitted syntax are documented in
[`examples/reference-generator/README.md`](examples/reference-generator/README.md).
Consumers can replace it or add another provider without changing the QVT
transformations.

## Build

```bash
scripts/download-qvt-libs.sh
mvn test package
```
