# CRUD QVT execution

`CrudLifecycle.qvto` is the executable QVT-OML lifecycle policy for the CRUD
interface.

The Java bridge:

1. Loads `qvt/CrudLifecycle.qvto` with Eclipse `TransformationExecutor`.
2. Creates dynamic Ecore objects for the workspace, entities, traces, and CRUD request.
3. Executes the `CrudLifecycle` transformation in the CRUD model extent.
4. Reads the request result fields.
5. Persists entities/traces to `crud-index.json` and `crud-traces.json`.
6. Generates derived `.sysml`, `.hpp`, and `.cpp` files.

The direct `crud` and `script` commands both reach this path. `--dry-run`
executes the same QVT policy against a virtual in-memory workspace and does not
persist or generate output files.
