# Lifecycle QVT-O/QVT-R

CRUD is a model for lifecycle transactions, not a Java repository
implementation. Each lifecycle stage has its own QVT-O file:

- stakeholder needs
- CONOPS and validation
- system architecture
- requirements
- detailed design
- software implementation
- verification
- release and validation

```text
script / crud request
  -> thin Java operation adapter
  -> Lifecycle Ecore model
  -> stage-specific qvt/operations/*Crud.qvto
  -> Eclipse QVT-OML
  -> lifecycle entities and revisions
  -> stage-specific qvt/relations/*.qvtr
  -> lifecycle trace assertions
```

## QVT-O

The stage-specific QVT-O files perform:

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

The stage-specific `qvt/relations/*.qvtr` files assert:

- stakeholder need -> concern and change-request lineage
- CONOPS -> stakeholder needs and validation scenarios
- domain/subsystem -> CONOPS/domain
- requirement/constraint -> domain/subsystem/requirement
- behavior/entrypoint -> requirement/behavior
- C++ implementation/build target -> entrypoint/implementation
- verification evidence/release -> plan/test/build target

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
