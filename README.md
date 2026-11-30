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
  -> lifecycle entities, revisions, and traces
  -> stage-specific qvt/relations/*.qvtr
  -> Eclipse QVT-R trace assertions
  -> lifecycle.xmi plus derived SysML/C++ files
```

Java does not contain the lifecycle mutation policy or prerequisite rules.
Those rules are in the stage-specific QVT-O operations and QVT-R relations.

## QVT-O CRUD operators

| Operator | QVT-O lifecycle effect |
|---|---|
| `CREATE` | Create a lifecycle entity or C++ implementation |
| `REQUEST` | Read active entities or a typed result |
| `UPDATE` | Create a revision and supersede the prior lifecycle entity |
| `DELETE` | Tombstone an entity; QVT-R rejects orphaning dependants |

Script operators extend QVT-O CRUD for lifecycle milestones:

| Script operator | Lifecycle operation |
|---|---|
| `implement` | Create a C++ implementation entity |
| `baseline` | Create a baseline entity |
| `release` | Create a release entity |
| `validate` | Invoke trace-closure validation |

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

## QVT sources

- `qvt/Lifecycle.ecore` - lifecycle source metamodel
- `qvt/Trace.ecore` - trace output metamodel
- `qvt/operations/*Crud.qvto` - stage-specific C/R/U/D transaction models
- `qvt/relations/StakeholderNeeds.qvtr`
- `qvt/relations/ConopsValidation.qvtr`
- `qvt/relations/SystemArchitecture.qvtr`
- `qvt/relations/Requirements.qvtr`
- `qvt/relations/DetailedDesign.qvtr`
- `qvt/relations/SoftwareImplementation.qvtr`
- `qvt/relations/VerificationRelease.qvtr`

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
