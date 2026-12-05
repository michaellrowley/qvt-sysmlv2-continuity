# Lifecycle QVT sources

## QVT-O

Stage-specific files under `qvt/operations/` implement lifecycle C/R/U/D
operations over the `urn:qvt:lifecycle` Ecore metamodel. Java creates one
operation transaction, routes it to the matching stage transformation, loads
it with Eclipse `TransformationExecutor`, and persists the mutated lifecycle
model. They do not prescribe how lifecycle data is rendered into SysML or
implementation-language artifacts.

Artifact generation is an optional consumer extension. The reference provider
and its SysML/C++ assumptions live under `examples/reference-generator/`;
consumers can supply a different `LifecycleArtifactGenerator` provider
without changing these QVT transformations.

## QVT-R

Stage-specific relation files declare lifecycle trace assertions:

- `relations/StakeholderNeeds.qvtr`
- `relations/ConopsValidation.qvtr`
- `relations/SystemArchitecture.qvtr`
- `relations/Requirements.qvtr`
- `relations/DetailedDesign.qvtr`
- `relations/SoftwareImplementation.qvtr`
- `relations/VerificationRelease.qvtr`

Java invokes QVT-R explicitly through `relations --workspace <dir>`.
