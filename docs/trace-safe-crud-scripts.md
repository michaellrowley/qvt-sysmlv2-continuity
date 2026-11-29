# Trace-safe lifecycle scripts

Lifecycle scripts provide a sequential interface over Create, Request, Update,
and Delete operations. Every entity ref is typed and revision-aware.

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
