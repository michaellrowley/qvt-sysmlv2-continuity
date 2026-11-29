# Lifecycle QVT sources

## QVT-O

`LifecycleCrud.qvto` implements lifecycle C/R/U/D operations over the
`urn:qvt:lifecycle` Ecore metamodel. Java creates one operation transaction,
loads this transformation with Eclipse `TransformationExecutor`, and persists
the mutated lifecycle model.

## QVT-R

`LifecycleTraceability.qvtr` declares lifecycle trace relations:

- stakeholder need -> concern
- CONOPS -> stakeholder need
- domain -> CONOPS
- requirement -> domain/subsystem
- behavior -> requirement
- entrypoint -> behavior and requirement
- C++ implementation -> entrypoint
- build target -> C++ implementation
- verification evidence -> plan and test case
- validation scenario -> CONOPS
- release -> build target

Java invokes QVT-R explicitly through `relations --workspace <dir>`.
