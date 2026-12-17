# SysML v2 lifecycle QVT

This repository defines a lifecycle model and QVT transformations for recording
and checking lifecycle relationships. It does **not** prescribe how a consumer
must generate SysML v2, C++, or other implementation artifacts. The included
Java runner and example generator demonstrate one way to use the model; they
are replaceable reference implementations.

## What belongs where

- **`qvt/` — lifecycle contract and rules.** `Lifecycle.ecore` defines the
  lifecycle data model. QVT-Operational transformations in `operations/`
  apply lifecycle changes; QVT-Relations transformations in `relations/`
  check lifecycle traceability. These define lifecycle behavior, not a
  consumer's target SysML metamodel or implementation language.
- **`examples/` — usage and consumer choices.** `battery_lifecycle.qvto`
  demonstrates authoring a lifecycle. `reference-generator/` contains an
  optional provider that generates one SysML v2 representation and C++20
  state-machine code. It is an example of a consumer-owned backend, not a
  required part of the lifecycle model.
- **`src/` — Java reference tooling.** The runner executes QVT with Eclipse
  QVTo, loads and saves the lifecycle model as XMI, and exposes the
  `LifecycleArtifactGenerator` extension point. Providers are discovered with
  Java `ServiceLoader`. Without a provider, the runner persists the lifecycle
  model without generating derived artifacts.

Consumers can use a different SysML v2 metamodel, target language, or
toolchain by supplying their own generator provider; lifecycle transformations
do not need to change for those choices.

## One backbone, many artefact types

The QVT lifecycle definitions act as a common backbone. Project-specific
harnesses (`LifecycleArtifactGenerator` providers) plug into it to generate
whichever artefact types a project needs, without changing the backbone.

![QVTo as a common lifecycle backbone: shared QVT-O transformations, lifecycle model, and QVT-R checks feed an extension point where project-specific harnesses generate different artefact types](docs/images/qvto-lifecycle-backbone.svg)

Only the reference harness ships in this repository; the other harnesses and
artefact types shown are illustrative examples of what a project could supply.

## Lifecycle operator flow

This example shows typical lifecycle activities and their division between
authoring, lifecycle updates, and traceability checks. The roles and order are
illustrative, not enforced by the tooling.

```mermaid
sequenceDiagram
    actor Stakeholder
    actor Systems as Systems engineer
    actor Developer as Software engineer
    actor Verifier as Verification engineer
    actor Release as Release manager
    participant Authoring as QVT-O authoring
    participant Workspace as Lifecycle workspace
    participant Relations as QVT-R checks
    participant Generator as Optional consumer generator

    Stakeholder->>Authoring: Capture concerns and stakeholder needs
    Authoring->>Workspace: Apply lifecycle transformations
    Systems->>Authoring: Add operational context, architecture, requirements, behavior
    Authoring->>Workspace: Update lifecycle model
    Developer->>Authoring: Describe implementation behavior
    Authoring->>Workspace: Store typed state-machine model
    Verifier->>Authoring: Record tests, evidence, and validation scenarios
    Authoring->>Workspace: Update lifecycle model
    Verifier->>Relations: Check lifecycle traceability
    Relations->>Workspace: Evaluate QVT-R relations
    Relations-->>Verifier: Report relation results or diagnostics
    Release->>Authoring: Record release and baseline information
    Authoring->>Workspace: Update lifecycle model
    opt Consumer chooses to generate artifacts
        Workspace->>Generator: Provide lifecycle model
        Generator-->>Developer: Emit consumer-selected artifacts
    end
```

## Run

Build and run the battery example with the optional reference generator:

```bash
scripts/build.sh
scripts/run-battery.sh

java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar relations \
  --workspace target/qvto-battery-live
```

The reference generator is packaged separately from the core runner. To run
the authoring example without artifact generation, invoke the core jar alone:

```bash
java -jar target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar qvto \
  --input examples/battery_lifecycle.qvto \
  --workspace target/lifecycle-model-only
```

See [`examples/reference-generator/README.md`](examples/reference-generator/README.md)
for the reference provider's output and assumptions.

## Build

```bash
scripts/build.sh
```

This downloads the Eclipse QVT dependencies, installs the SysML v2 Pilot
validator, runs the test suite, and packages the core runner and the separate
reference-generator jar. To run Maven directly after installing dependencies:

```bash
scripts/download-qvt-libs.sh
scripts/install-pilot-sysml.sh
mvn test package
```
