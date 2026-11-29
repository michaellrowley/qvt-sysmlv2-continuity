# SysML v2 lifecycle CRUD

This repository uses trace-safe lifecycle CRUD scripts as the source of truth.

## Sources of truth

| Source | Role |
|---|---|
| `examples/battery_lifecycle.crud-script` | Authored lifecycle scenario and call order |
| `src/main/java/org/github/michaellrowley/sysmlqvt/crud/LifecycleActivityCatalog.java` | Lifecycle activities, phases, disciplines, and supported entity kinds |
| `qvt/CrudLifecycle.qvto` | Eclipse QVT-OML CRUD policy executed for create, request, update, and delete |
| `CrudRepository` plus `crud-index.json` / `crud-traces.json` | Persisted active entities, revisions, parent refs, and prerequisite traces |
| `CrudScriptParser` and `CrudScriptExecutor` | Script syntax, typed-ref resolution, validation, and mutation |
| Generated `.sysml`, `.hpp`, and `.cpp` files | Derived representations of persisted CRUD entities |

## QVT execution

Every direct CRUD operation and every executable `.crud-script` statement is
executed through Eclipse QVT-OML:

```text
CLI or script
  -> CrudRequest
  -> dynamic CRUD Ecore workspace
  -> qvt/CrudLifecycle.qvto
  -> Eclipse TransformationExecutor
  -> CRUD result
  -> JSON persistence and generated SysML/C++ artifacts
```

The Ecore bridge is implemented by `CrudEcoreMetamodel` and `CrudQvtEngine`.
The repository is the persistence/output adapter; `CrudLifecycle.qvto` is the
QVTo policy that receives the request and workspace state.

## Operator catalog

| Intended call flow | Script operator | C/R/U/D mapping | Arguments and parameters | Effect |
|---:|---|---|---|---|
| 1 | `create` | C - Create | `create <entity-kind> <entity-id> { key = value }`; optional `parent`, `name`, typed `$REF`/`@REF` values | Creates revision 1 after kind-specific prerequisites and parent validation |
| 2 | `request` | R - Request | `request <entity-kind> <entity-id>`; direct CLI also accepts `--include-deleted` | Resolves one entity or an activity/kind-scoped active set |
| 3 | `update` | U - Update | `update <entity-kind> <entity-id> { key = value }`; properties merge with the existing revision | Creates the next revision, supersedes prior traces, and rewires active prerequisite traces |
| 4 | `implement` | C - Create | `implement <cpp-id> for <entrypoint-id> in c++20 { entrypoint = $ENTRYPOINT; source = <<CPP ... CPP }` | Creates a C++ implementation entity and derives header/source files |
| 5 | `baseline` | C - Create | `baseline <baseline-id> { key = value }`; typically `conops`, `requirement`, or `release` refs | Creates a baseline entity |
| 6 | `release` | C - Create | `release <release-id> { key = value }`; requires `build_target` | Creates a release entity |
| 7 | `validate` | R - Request | `validate` with no arguments | Checks trace closure, dangling refs, stale kinds, and cycles |
| 8 | `delete` | D - Delete | `delete <entity-kind> <entity-id>` | Soft-deletes only if no active downstream trace depends on the entity |

The typed-ref form `$NAME` or `@NAME` resolves to the active revision of the
named entity. Lists use `[$NAME-1, $NAME-2]`.

## Lifecycle call flow

The script is ordered from stakeholder intent to operations and maintenance:

| Call stage | Lifecycle activity | Entity kinds | Required upstream refs |
|---:|---|---|---|
| 1 | Stakeholder Needs | `concern`, `stakeholder_need`, `change_request` | Stakeholder need -> `concern` |
| 2 | Concept of Operations | `conops`, `validation_scenario` | CONOPS -> stakeholder need(s); later validation scenario -> CONOPS |
| 3 | System Domain | `domain` | CONOPS |
| 4 | System Architecture | `subsystem`, `component`, `interface`, `port`, `allocation` | Subsystem/component -> domain or subsystem |
| 5 | System Requirements | `requirement`, `constraint` | Requirement -> CONOPS plus domain/subsystem; constraint -> requirement |
| 6 | Subsystem Requirements | `requirement`, `allocation` | Flow system requirements into subsystem requirements |
| 7 | Subsystem Detailed Design | `subsystem`, `behavior`, `data_type`, `interface` | Behavior -> requirement plus subsystem/domain |
| 8 | Software Requirements | `requirement`, `constraint`, `interface` | Same requirement lineage and active domain/subsystem |
| 9 | Software Architecture | `module`, `domain`, `interface`, `port` | Module/domain -> active domain/subsystem |
| 10 | Software Detailed Design | `behavior`, `entrypoint`, `data_type` | Entrypoint -> behavior plus requirement |
| 11 | Software Implementation | `cpp_implementation`, `build_target` | C++ implementation -> entrypoint; build target -> C++ implementation |
| 12 | Component Verification | `test_suite`, `test_case`, `verification_evidence` | Test -> requirement plus entrypoint/implementation/behavior |
| 13 | Subsystem Integration | `subsystem`, `component`, `allocation` | Allocate integrated components to their upstream design |
| 14 | System Integration | `domain`, `subsystem`, `deployment` | Deployment -> build target |
| 15 | System Verification | `verification_plan`, `test_case`, `verification_evidence` | Plan -> requirement; evidence -> plan plus test case |
| 16 | System Validation | `validation_scenario`, `verification_evidence` | Validation scenario -> CONOPS |
| 17 | Release | `release`, `baseline`, `build_target`, `deployment` | Release -> build target; baseline -> lineage |
| 18 | Operations and Maintenance | `change_request`, `deployment`, `release` | Change request -> requirement, CONOPS, or baseline |

## Run a script

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar script \
  --input examples/battery_lifecycle.crud-script \
  --workspace target/crud-battery \
  --dry-run

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar script \
  --input examples/battery_lifecycle.crud-script \
  --workspace target/crud-battery
```

## Direct CRUD

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar crud activities

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar crud create \
  --workspace target/crud-battery \
  --activity system-domain \
  --kind DOMAIN \
  --id DOMAIN-BMS \
  --name "Battery Management System"
```

Direct CRUD parameters:

```text
--workspace <dir>
--activity <lifecycle-activity-id>
--kind <ENTITY_KIND>
--id <entity-id>
--parent <parent-id>
--name <name>
--prop:<key> <value>          repeated
--include-deleted             request only
```

## Build and validation

```bash
scripts/build.sh
```

The executable jar is:

```text
target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar
```

Validate a SysML text input with the official Pilot implementation:

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar validate \
  --input generated.sysml \
  --pilot-library .build/pilot/SysML-v2-Pilot-Implementation/sysml.library
```

Start the SysML LSP:

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar lsp
```
