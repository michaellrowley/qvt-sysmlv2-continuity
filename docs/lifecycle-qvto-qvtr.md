# Lifecycle QVT-O/QVT-R

CRUD is a model for lifecycle transactions, not a Java repository
implementation.

```text
script / crud request
  -> thin Java operation adapter
  -> Lifecycle Ecore model
  -> LifecycleCrud.qvto
  -> Eclipse QVT-OML
  -> lifecycle entities and revisions
  -> LifecycleTraceability.qvtr
  -> lifecycle trace assertions
```

## QVT-O

`qvt/LifecycleCrud.qvto` performs:

- `CREATE`
- `REQUEST`
- `UPDATE`
- `DELETE`
- lifecycle milestone creation
- C++ implementation creation

Java only constructs the operation model, invokes Eclipse
`TransformationExecutor`, persists `lifecycle.xmi`, and writes derived
SysML/C++ files.

## QVT-R

`qvt/LifecycleTraceability.qvtr` asserts:

- stakeholder need -> concern
- CONOPS -> stakeholder need
- domain -> CONOPS
- subsystem -> domain
- requirement -> domain/subsystem
- behavior -> requirement
- entrypoint -> behavior/requirement
- C++ implementation -> entrypoint
- build target -> C++ implementation
- verification evidence -> plan/test case
- validation scenario -> CONOPS
- release -> build target
- baseline -> lifecycle lineage

## Script syntax

```text
create <entity-kind> <entity-id> {
    key = value
    key = $OTHER-ENTITY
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
