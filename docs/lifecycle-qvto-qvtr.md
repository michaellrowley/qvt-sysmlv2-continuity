# Lifecycle QVT-O/QVT-R

QVT-O is the authoring language and implements lifecycle C/R/U/D operations.
The model uses typed Ecore classes such as `Requirement` and `StateMachine`,
both derived from `LifecycleEntity`. Java runs the authoring transformation,
dispatches its lifecycle requests to the stage-specific QVT-O operations, and
persists the resulting model. QVT-R separately checks lifecycle traceability.
The generation details below describe only the optional reference provider in
`examples/reference-generator/`; they are not requirements of the lifecycle
model or QVT transformations.

```text
QVT-O authoring program
  -> typed LifecycleOperation requests
  -> Java dispatcher
  -> stage-specific qvt/operations/*Crud.qvto
  -> typed lifecycle entities and revisions
  -> lifecycle.xmi
  -> optional consumer-defined artifact generators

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
separate lifecycle entity. The reference C++ generator derives its state type
and `step` signature from the machine ID, typed inputs, and states rather than
accepting a signature string.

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
- `newStateMachineVariable` creates a machine-scoped variable declaration
  with a `Real` or `Boolean` type and an initial value.
- `newStateMachineState` creates an individual state.
- `newStateMachineTransition` creates an explicit source/target transition.
- `newStateMachineAssignment` creates an update for a transition; attach it to
  the transition's `assignments` collection.
- `fallbackState`, when set to one of the machine's states, is emitted in
  SysML by the reference provider as a transition for each other state when
  none of that state's explicit transitions is enabled.
- `readStateMachine` and `deleteStateMachine` map to request/delete operations.

`examples/battery_lifecycle.qvto` shows these mappings in use. It constructs a
`StateMachine` request, adds its inputs, states, and transitions, then submits
it to the software-implementation QVT-O operations. Other lifecycle entities
can be built with the same typed CRUD pattern.

Concerns, stakeholder needs, CONOPS, and requirements store their `statement`
as text, including line breaks. An update that omits `statement` keeps the
previous text. Lifecycle CRUD does not interpret Gherkin.

### Behavior requirements

Use the ordered `Behavior` requirement collection on `LifecycleEntity` and
`LifecycleRequest` (also inherited by `LifecycleOperation`):

```qvto
behaviorOperation.requirementRefs += firstRequirement.entity;
behaviorOperation.requirementRefs += secondRequirement.entity;
```

In the text-script interface, use `requirements = [@REQ-A, @REQ-B]`. On
update, a supplied collection replaces the existing links; omitting it keeps
them. To remove all links, use `clearRequirements := true` in QVT-O or
`requirements = []` in the text script. All targets must be requirements.

Existing single-link Behavior requests using `requirementRef` (or
`requirement` in the text script) still work. Loading saved workspaces
promotes a Behavior's old `requirementRef` to `requirementRefs`, and saving
writes only the native collection for that Behavior. Other entity kinds keep
their singular `requirementRef`. XMI consumers should read `requirementRefs`
on Behavior and accept `requirementRef` when reading older files.

### Migrating authored executable scenarios

`LifecycleWorkspace.scenarios` and its `ExecutableScenario`, `ScenarioStep`,
`ScenarioInput`, and `ScenarioAssertion` types remain loadable and are not
automatically removed or converted. The [T4X middleware default-branch
scenario code](https://github.com/michaellrowley/T4X-middleware/blob/HEAD/T4X-DEV/src/scenarios.js)
still reads and writes this format, so removing these types now would break
existing projects. This does not affect the separate `VALIDATION_SCENARIO`
lifecycle entity.

For each authored scenario, create one `REQUIREMENT` with a Gherkin
`statement`. Identify the machine from the legacy `machineId`, follow its
`behaviorRef`, and add the requirement to that Behavior's `requirementRefs`
without dropping its other links. Translate fixture setup, ordered inputs,
and expected assertions into the corresponding Gherkin steps using T4X Dev's
supported vocabulary. Preserve any original trace intent in the migrated
requirements. Confirm T4X Dev derives and runs an equivalent test from the
requirement alone before removing the old authored scenario. Retire the
legacy metamodel only once consumers and existing projects have migrated.

State-machine variables are scoped to one machine. Their `type` is the
`StateMachineValueType` enum (`Real` or `Boolean`), and `initialValue` stores
the corresponding literal as text (`Real`: numeric text; `Boolean`: `true` or
`false`). Variable names must be distinct from each other and from input names.
A transition guard can refer to an input value or the current value of a
declared variable by name. When a transition is enabled, all of its assignment
expressions are evaluated against the pre-transition inputs and variable
values, and each expression must produce its target variable's type; their
results are then committed simultaneously with the state change. Thus one
assignment cannot observe another assignment from the same transition. A
transition must not assign the same variable more than once. If no transition
is taken, variable values remain unchanged.

## SysML data types

`DATA_TYPE` entities generate `attribute def` declarations. Use `base_type`
for a built-in or qualified SysML type, or `base_type_ref` to specialize
another lifecycle data type; the latter is an entity ID at the script
boundary and a direct EReference in the persisted model. Do not set both.
Action signatures, constraint variables, and state-machine inputs can use
the generated data type name, with cross-activity imports generated as needed.

State-machine `outputType` continues to name the C++ enum. Set
`output_type_ref` to bind the SysML `result` attribute to a lifecycle data
type without conflating that type with the C++ enum. For C++ guard evaluation,
custom state-machine input types resolve through their base types to `Real`
or `Boolean`; other C++ input representations remain unsupported.

## SysML architecture composition

Part-like lifecycle entities generate `part def` declarations and
package-level `part` usages. A part-like entity's `parentRef`,
`SUBSYSTEM.domainRef`, and `DOMAIN.subsystemRefs` additionally generate a
nested `part` usage inside the owning definition, typed by the child
definition. Equivalent domain/subsystem links produce only one nested usage.
When the owner and child are in different activity packages, the owner package
imports the child definition.

## SysML ports, interfaces, and connections

`PORT.parentRef` nests a typed port usage inside its owning part definition.
`INTERFACE.sourcePortRef` and `targetPortRef` generate typed `end port`
declarations; the same references on a `CONNECTION` generate typed connection
ends. A connection with both endpoint references also generates a package-level
`connection` usage that connects the owning part and port usages.

Set `CONNECTION.interfaceRef` to emit an `interface` usage typed by the
referenced interface definition. The interface must define both typed ends,
and those port references must match the connected endpoint ports. Endpoints
must be active `PORT` entities nested under part definitions; interface ends
must reference active `PORT` entities. Incomplete endpoints, mismatched
interface ends, and references to other entity kinds are rejected instead of
being emitted as generic dependencies. Connections without endpoint references
or an interface contract retain their generic connection definition. At the
authoring boundary, `source_port`, `target_port`, and `interface` accept
lifecycle entity IDs; persisted links are EReferences.

## SysML requirement derivation

An active `REQUIREMENT.stakeholderNeedRefs` link generates a SysML
`#derivation connection`: the referenced `STAKEHOLDER_NEED` usage is its
`#original` end, and the requirement usage is its `#derive` end. An active
`REQUIREMENT.requirementRef` link uses the referenced requirement as the
`#original` and the source requirement as the `#derive` end. The exporter emits
the corresponding `concern` and `requirement` usages and imports the
`RequirementDerivation` library and referenced package as needed.
`REQUIREMENT.domainRef` and `subsystemRefs` preserve the requirement's model
subjects. Since SysML permits only one `subject` in a requirement definition,
`domainRef` is used when present; otherwise the first subsystem reference is
the subject. Additional subsystem references are emitted as typed
`LifecycleRequirementSubsystemSubject` metadata relationships. Each reference
must target an active `DOMAIN` or `SUBSYSTEM`, respectively. Invalid targets
are rejected instead of being flattened into generic dependencies.

## SysML requirement satisfaction

Each `BEHAVIOR.requirementRefs` link and `ENTRYPOINT.requirementRef` generate native
`satisfy requirement ... by ...` statements. The exporter instantiates the
referenced action definition as an `action` usage, types the requirement usage
from the referenced `REQUIREMENT` definition, and imports the target package
when needed. A non-requirement target is rejected.

## SysML requirement constraints

`CONSTRAINT.requirementRef` places a typed `require constraint` usage inside
the referenced requirement definition, for example
`require constraint Temperature_limit_required : Temperature_limit;`, using
the linked `constraint def`.
When the constraint definition is in another activity package, the requirement
package imports that package. Non-requirement targets are rejected instead of
being emitted as generic dependencies.

## SysML performed actions

`DOMAIN.conopsRef`, `SUBSYSTEM.conopsRef`, `ENTRYPOINT.behaviorRef`,
`TEST_SUITE.entrypointRef`, `TEST_CASE.entrypointRef`,
`VALIDATION_SCENARIO.conopsRef`, and `StateMachine.entrypointRef` generate
typed `perform action` usages inside the owning `part def`, `action def`,
`verification def`, or `state def`, respectively. The owner package imports
the referenced action definition when needed, and targets of the wrong
lifecycle kind are rejected rather than emitted as dependencies.
`BEHAVIOR.subsystemRefs` and `ENTRYPOINT.subsystemRefs` place the corresponding
action usage inside each referenced subsystem `part def`; those subsystem
packages import the action definition packages.

## SysML allocations and release metadata

`BUILD_TARGET.cppImplementationRef` generates a native SysML `allocation`
from a state usage of the implementation to the build-target part usage. If
`BUILD_TARGET.allocationRef` is set, that allocation usage is typed by the
referenced `ALLOCATION` definition; otherwise the allocation remains untyped.
`DOMAIN.allocationRef` allocates its `conopsRef` action to the domain part,
while `SUBSYSTEM.allocationRef` allocates its owning domain's CONOPS action
to the nested subsystem part. These references use the `allocation`,
`cpp_implementation`, `build_target`, and `deployment` script properties
and persist as EReferences.

`RELEASE.buildTargetRef` and `deploymentRef` generate typed metadata usages
about the referenced build-target part usage and deployment definition,
respectively. `VALIDATION_SCENARIO` supports the same metadata references.
Missing allocation endpoints, unsupported owners, and references to the
wrong lifecycle kinds are rejected rather than flattened into generic
dependencies.

## Typed lifecycle references

Concern, operational-context, and lifecycle associations use typed SysML
metadata usages whose `about` clause names both relationship endpoints:
`STAKEHOLDER_NEED.concernRef` links to zero or more `CONCERN` entities.
Change requests still accept at most one concern. `CONOPS.stakeholderNeedRefs`
links a CONOPS definition to each
stakeholder need; `REQUIREMENT`, `RELEASE`, and `BASELINE` `conopsRef` links
retain their operational context; `RELEASE.requirementRef` and
`BASELINE.requirementRef` use owner-specific typed roles to associate a
requirement with the release or baseline; and `BASELINE.releaseRef`,
`RELEASE.baselineRef`, `STAKEHOLDER_NEED.changeRequestRef`, and
`CHANGE_REQUEST.changeRequestRef` retain release associations and change
request links/lineage. These links remain direct EReferences in the persisted
model, while authoring scripts use lifecycle IDs. Unsupported owners and
wrong target kinds are rejected rather than emitted as generic dependencies.
Any other unmapped lifecycle reference fails generation with a diagnostic
identifying its source, feature, and target.

`concernRef` keeps its XMI name and now reads as a collection on
`LifecycleEntity` and `LifecycleRequest`; existing single-reference XMI
loads as a one-element list. QVTo authors can add targets with
`concernRef += target`; existing `concernRef := target` assignments still
work for one target. Text scripts accept `concern = $CONCERN-A` or
`concern = [$CONCERN-A, $CONCERN-B]`. On a stakeholder-need update, a supplied
list replaces the previous links; omission preserves them. Use
`concern = []` in a text script or `clearConcerns := true` on a QVTo request
to remove all links.

## Workspace payloads

Native QVTo programs can populate three workspace containment lists before
CRUD operations materialize lifecycle entities:

| Workspace feature | Contained payload |
| --- | --- |
| `scenarios` | `ExecutableScenario` (`id`, `name`, `machineId`) contains `ScenarioStep` objects (`id`, `fixture`). Each step contains `ScenarioInput` (`input`, `value`) and `ScenarioAssertion` (`id`, `check`, `value`, `requirementId`). |
| `requestEndpoints` | `RequestEndpoint` (`id`, `name`, `subsystemId`, `requestType`, `replyType`). |
| `domainConopsLinks` | `DomainConopsLink` (`domainId`, `conopsId`) records additional links without replacing the Domain's primary `conopsRef`. |

These payloads preserve the T4X Dev schema and round-trip through
`lifecycle.xmi`. Payload IDs are strings so they can refer to entities that
have not been materialized yet. The runner persists the payloads; consumers
still interpret and validate them. T4X Dev must stop applying its runtime
`scenarioMetamodel` extension when it adopts this native schema.

## SysML verification objectives

`TEST_SUITE.requirementRef`, `TEST_CASE.requirementRef`,
`VERIFICATION_PLAN.requirementRef`, and `VALIDATION_SCENARIO.requirementRef`
generate an `objective` containing
`verify requirement : <RequirementDefinition>;` inside the corresponding
verification definition. The requirement's activity package is imported when
needed, and non-requirement targets are rejected.

`TEST_CASE.testSuiteRef` nests a typed `verification` usage inside the
referenced test-suite definition. Each test case also retains its package-level
verification usage. `VERIFICATION_EVIDENCE.verificationPlanRef` and
`VERIFICATION_EVIDENCE.testCaseRef` generate typed metadata usages whose
`about` target is the corresponding verification usage; cross-package
references import the package that owns the target usage. Since SysML
verification objectives are requirement-based, a validation scenario's
`conopsRef` is represented as a performed action alongside its requirement
objective. Invalid target kinds are rejected instead of becoming generic
dependencies.

## Persisted lifecycle traces

Active `LifecycleTrace` records generate a typed SysML metadata usage that
retains the trace ID, kind, and both endpoints:

```sysml
metadata def LifecycleTraceStakeholderNeedToConcern;
metadata <'TRACE-NEED-CONCERN'> TRACE_NEED_CONCERN
    : LifecycleTraceStakeholderNeedToConcern about Need, Concern;
```

The supported relation kinds and endpoint kinds are:

| Kind | Source | Target |
|---|---|---|
| `StakeholderNeedToConcern` | `STAKEHOLDER_NEED` | `CONCERN` |
| `ChangeRequestLineage` | `CHANGE_REQUEST` | `CONCERN` |
| `ConopsToStakeholderNeeds` | `CONOPS` | `STAKEHOLDER_NEED` |
| `ValidationScenarioToConops` | `VALIDATION_SCENARIO` | `CONOPS` |
| `RequirementToStakeholderNeed` | `REQUIREMENT` | `STAKEHOLDER_NEED` |
| `RequirementToDomainOrSubsystem` | `REQUIREMENT` | `DOMAIN` or `SUBSYSTEM` |
| `ConstraintToRequirement` | `CONSTRAINT` | `REQUIREMENT` |
| `BehaviorToRequirement` | `BEHAVIOR` | `REQUIREMENT` |
| `EntrypointToBehaviorAndRequirement` | `ENTRYPOINT` | `BEHAVIOR` or `REQUIREMENT` |
| `DomainToConops` | `DOMAIN` | `CONOPS` |
| `SubsystemToDomain` | `SUBSYSTEM` | `DOMAIN` |
| `CppImplementationToEntrypoint` | `CPP_IMPLEMENTATION` | `ENTRYPOINT` |
| `BuildTargetToCppImplementation` | `BUILD_TARGET` | `CPP_IMPLEMENTATION` |
| `VerificationEvidenceToPlanAndTest` | `VERIFICATION_EVIDENCE` | `VERIFICATION_PLAN` or `TEST_CASE` |
| `ReleaseToBuildTarget` | `RELEASE` | `BUILD_TARGET` |

The legacy `test` kind remains accepted for older workspaces; its endpoints
must still resolve to active lifecycle elements. Unknown kinds, missing or
inactive endpoints, and source/target kind mismatches fail generation rather
than silently dropping the trace.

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

The SysML exporter emits an explicit `fallbackState` as guarded fall-through
transitions, or as an unguarded transition when a state has no explicit
transitions. An unconditional explicit transition needs no extra fallback
transition. This affects only the SysML output; the C++20 emitter keeps its
current state when no explicit transition guard matches.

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
