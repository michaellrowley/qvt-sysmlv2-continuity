# Lifecycle QVT-O/QVT-R

QVT-O is the authoring language and implements lifecycle C/R/U/D operations.
The model uses typed Ecore classes such as `Requirement` and `StateMachine`,
both derived from `LifecycleEntity`. Java runs the authoring transformation,
dispatches its lifecycle requests to the stage-specific QVT-O operations, and
persists the resulting model. QVT-R separately checks lifecycle traceability.

```text
QVT-O authoring program
  -> typed LifecycleOperation requests
  -> Java dispatcher
  -> stage-specific qvt/operations/*Crud.qvto
  -> typed lifecycle entities and revisions
  -> lifecycle.xmi plus generated SysML/C++

relations command
  -> stage-specific qvt/relations/*.qvtr
  -> traceability assertions
```

QVT authoring operations use the inherited `LifecycleRequest` EReferences for
cross-entity links; only each operation's own `id` is a string. The dispatcher
carries those EObject links into the stage-specific request. The text-script
syntax remains an external ID-based interface, resolved to active lifecycle
elements when requests are constructed. Persisted lifecycle links, query
results, and state-machine links are direct EReferences. State-machine
transitions and entry/fallback states therefore point to their
`StateMachineState` objects, not state-name strings.
The entrypoint is the state machine's `entrypointState` reference; it is not a
separate lifecycle entity. The generator derives the C++ state type and `step`
signature from the machine ID, typed inputs, and states rather than accepting
a signature string.

When loading older `lifecycle.xmi` files, legacy ID-valued entity links,
operation links, and state-name endpoints are migrated to direct references
in memory. Saving the workspace writes the current reference-based format;
unknown or inactive legacy targets are rejected.

## Authoring with QVT-O

Run an authoring transformation with:

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar qvto \
  --input examples/battery_lifecycle.qvto \
  --workspace target/lifecycle-battery \
  --dry-run
```

Mappings in the authoring transformation construct typed lifecycle requests.
For example, `createRequirement`, `updateRequirement`, `readRequirement`, and
`deleteRequirement` produce the corresponding CRUD operations. The
stage-specific QVT-O transformations remain responsible for lifecycle
revisions and mutation policy.

State machines are composed through their own typed mappings:

- `createStateMachine` and `updateStateMachine` create machine requests.
- `newStateMachineInput` creates a typed input declaration.
- `newStateMachineState` creates an individual state.
- `newStateMachineTransition` creates an explicit source/target transition.
- `readStateMachine` and `deleteStateMachine` map to request/delete operations.

`examples/battery_lifecycle.qvto` shows these mappings in use. It constructs a
`StateMachine` request, adds its inputs, states, and transitions, then submits
it to the software-implementation QVT-O operations. Other lifecycle entities
can be built with the same typed CRUD pattern.

## Stateful C++ generation

`StateMachine` is a `LifecycleEntity` subtype with typed input, state, and
transition children. It requires an `entrypointState` reference to one of its
states. Every transition names a source state, target state, and Boolean
guard; wildcard-source rules are not accepted. The C++20 emitter derives the
state enum and machine class names from the machine ID, and builds the
`step(inputs...) -> State` signature from the typed inputs and states. On each
call it evaluates transitions from the current state in order; if none match,
the machine remains in its current state.

Guards support declared `Real` and `Boolean` inputs, arithmetic, comparisons,
parentheses, and Boolean operators. Arbitrary C/C++ source is not accepted or
embedded in QVT-O.

## QVT-O and QVT-R responsibilities

Each lifecycle stage has its own QVT-O file for `CREATE`, `REQUEST`, `UPDATE`,
and `DELETE` operations:

- stakeholder needs
- CONOPS and validation
- system architecture
- requirements
- detailed design
- software implementation
- verification
- release and validation

The stage-specific `qvt/relations/*.qvtr` files assert traceability such as
requirement-to-stakeholder-need/domain/subsystem and
state-machine-to-behavior relations.
The `relations` command runs QVT-R explicitly; it is not run automatically by
`qvto`, `script`, or `crud`.

The older `.crud-script` parser remains available through the `script`
command. Its state-machine syntax is also stateful:

```text
state_machine SM-HEATER for BEH-HEATER in c++20 {
    input temperatureC : Real
    state HEAT
    state HOLD
    entrypoint HOLD
    transition HOLD -> HEAT when temperatureC < 24.0
    transition HEAT -> HOLD when temperatureC >= 24.0
}
```

In the legacy script, a state with no matching transition keeps its current
state; there is no fallback state.
