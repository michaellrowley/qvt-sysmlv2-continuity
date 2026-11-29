# Trace-safe lifecycle scripts

Lifecycle scripts provide a sequential interface over Create, Request, Update,
and Delete operations. Every entity ref is typed and revision-aware.

Every script statement is executed through Eclipse QVT-OML:

```text
CrudScriptExecutor
  -> CrudRequest
  -> dynamic CRUD Ecore workspace
  -> qvt/CrudLifecycle.qvto
  -> Eclipse TransformationExecutor
  -> CrudQvtEngine result
  -> CrudRepository persistence
```

## Script syntax

```text
create <entity-kind> <entity-id> {
    key = value
    key = $OTHER-ENTITY
    key = [$ENTITY-1, $ENTITY-2]
}

request <entity-kind> <entity-id>
update <entity-kind> <entity-id> {
    key = value
}
delete <entity-kind> <entity-id>

implement <cpp-id> for <entrypoint-id> in c++20 {
    entrypoint = $ENTRYPOINT-ID
    source = <<CPP
// C++ source
CPP
}

validate
```

## Operator catalog

| Intended call flow | Operator | C/R/U/D | Arguments and parameters | Result |
|---:|---|---|---|---|
| 1 | `create` | C | `create <entity-kind> <entity-id> { key = value }`; typed refs may be `$REF`, `@REF`, or a list | Creates a new active revision after prerequisite and parent checks |
| 2 | `request` | R | `request <entity-kind> <entity-id>`; direct CLI adds `--include-deleted` | Returns one entity or an activity/kind-scoped set |
| 3 | `update` | U | `update <entity-kind> <entity-id> { key = value }` | Creates a new revision and rewires active prerequisite traces |
| 4 | `implement` | C | `implement <cpp-id> for <entrypoint-id> in c++20 { entrypoint = $REF; source = <<CPP ... CPP }` | Creates a C++ implementation and derived `.sysml`, `.hpp`, and `.cpp` files |
| 5 | `baseline` | C | `baseline <baseline-id> { conops/requirement/release = $REF }` | Creates a baseline entity |
| 6 | `release` | C | `release <release-id> { build_target = $REF }` | Creates a release entity |
| 7 | `validate` | R | `validate` | Checks full trace closure and reports dangling refs or cycles |
| 8 | `delete` | D | `delete <entity-kind> <entity-id>` | Soft-deletes an entity only when no active downstream trace depends on it |

The lifecycle call flow is stakeholder needs, CONOPS, domain and architecture,
requirements and detailed design, implementation, verification and validation,
release/baseline, and operations and maintenance.

## Typed entities

Supported entity kinds include:

- `stakeholder_need`
- `concern`
- `conops`
- `domain`
- `subsystem`
- `component`
- `module`
- `requirement`
- `constraint`
- `interface`
- `port`
- `behavior`
- `entrypoint`
- `data_type`
- `cpp_implementation`
- `build_target`
- `test_suite`
- `test_case`
- `verification_plan`
- `verification_evidence`
- `validation_scenario`
- `allocation`
- `deployment`
- `baseline`
- `release`
- `change_request`

## Prerequisite rules

| Entity | Required upstream entities |
|---|---|
| Stakeholder need | Concern |
| CONOPS | Stakeholder need(s) |
| Domain | CONOPS |
| Subsystem | Domain |
| Component/module | Subsystem or domain |
| Requirement | CONOPS plus domain or subsystem |
| Constraint | Requirement |
| Interface/port | Domain or subsystem |
| Behavior | Requirement plus domain/subsystem |
| Entrypoint | Behavior plus requirement |
| C++ implementation | Entrypoint |
| Build target | C++ implementation |
| Test suite/test case | Requirement plus implementation/entrypoint |
| Verification plan | Requirement |
| Verification evidence | Verification plan plus test case |
| Validation scenario | CONOPS |
| Allocation | Behavior/entrypoint/C++ implementation plus target |
| Deployment | Build target plus target |
| Baseline | CONOPS, requirement, or release lineage |
| Release | Build target |
| Change request | Requirement, CONOPS, or baseline |

## Trace behavior

Each create operation materializes active prerequisite traces:

```text
source prerequisite ref
  -> target dependent ref
```

Update operations supersede traces from the prior revision and create active
traces for the new revision. Delete operations are rejected when an active
downstream entity or trace depends on the target.

Before applying a script, `validate` verifies:

- Every prerequisite ref exists.
- Every prerequisite is active.
- Every entity kind matches its prerequisite kind.
- No trace cycle exists.
- No active entity has a dangling prerequisite.
- No active downstream entity remains after deleting an ancestor.
