# Reference artifact generator

This directory contains one consumer-owned implementation of
`LifecycleArtifactGenerator`. It demonstrates how to map the lifecycle Ecore
model to a particular SysML v2 output and C++20 state-machine implementation.
Neither output format nor these generation rules are required by the QVT
lifecycle contract.

The provider is registered through
`META-INF/services/org.github.michaellrowley.sysmlqvt.qvt.LifecycleArtifactGenerator`.
The Java reference runner discovers providers with `ServiceLoader`. Consumers
can replace this provider or register additional ones to target another SysML
metamodel, implementation language, or toolchain. With no provider installed,
the runner persists `lifecycle.xmi` without generating derived files.

## Outputs from the battery example

Run `scripts/run-battery.sh` to execute the example with this provider on the
classpath.

- Activity-scoped SysML v2 definitions are written to
  `examples/battery_lifecycle_output/<activity>/definitions.sysml`.
- State-machine C++20 source and headers are written to
  `examples/battery_lifecycle_output/software-implementation/cpp_implementation/`.

The package template is in `src/main/resources/templates/sysml/`, and the
constrained C++20 emitter is in `src/main/java/` relative to this directory.
The current provider derives generated declarations and relationships from
active lifecycle entities and their typed references. It does not translate
natural-language requirement statements into equations or embed arbitrary
implementation source in the lifecycle model.

The repository build packages this provider separately as
`*-reference-generator.jar`; the core runner jar does not contain it. Add that
jar to the classpath when running the example if you want its outputs.
Consumers implementing another generator do not need to modify the runner's
persistence or QVT dispatch code.
