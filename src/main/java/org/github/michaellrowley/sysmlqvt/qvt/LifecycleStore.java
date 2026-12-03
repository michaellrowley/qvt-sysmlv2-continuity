package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LifecycleStore {
    private final Path root;
    private final ResourceSet resourceSet;
    private final EObject workspace;

    public LifecycleStore(Path root) {
        this.root = root;
        EPackage pkg = LifecycleEcoreMetamodel.packageModel();
        resourceSet = new ResourceSetImpl();
        resourceSet.getPackageRegistry().put(
            LifecycleEcoreMetamodel.NS_URI,
            pkg
        );
        resourceSet.getPackageRegistry().put("lifecycle", pkg);
        resourceSet.getResourceFactoryRegistry()
            .getExtensionToFactoryMap()
            .put("xmi", new XMIResourceFactoryImpl());

        EObject loaded = loadWorkspace();
        workspace = loaded == null ? createWorkspace(pkg) : loaded;
    }

    public EObject workspace() {
        return workspace;
    }

    public ResourceSet resourceSet() {
        return resourceSet;
    }

    public Resource sourceResource() {
        return resourceForWorkspace();
    }

    public void save() {
        try {
            Files.createDirectories(root);
            Resource resource = resourceForWorkspace();
            if (resource.getContents().isEmpty()) {
                resource.getContents().add(workspace);
            }
            resource.save(null);
        } catch (IOException exception) {
            throw new IllegalStateException(
                "Unable to save lifecycle model",
                exception
            );
        }
    }

    public void writeDerivedFiles(List<String> resultEntityRefs) {
        try {
            var entities = list(workspace, "entities");
            Map<String, List<String>> declarationsByActivity =
                new LinkedHashMap<>();
            Set<Path> legacyDirectories = new HashSet<>();
            for (EObject entity : entities) {
                String id = string(entity, "id");
                if (id == null || id.isBlank()) {
                    continue;
                }
                String kind = string(entity, "kind");
                String status = string(entity, "status");
                String activityId =
                    string(entity, "activityId");
                if (activityId == null || activityId.isBlank()) {
                    activityId = "lifecycle";
                }
                Path legacyDirectory =
                    root.resolve(activityId)
                        .resolve(kind == null
                            ? "entity"
                            : kind.toLowerCase());
                legacyDirectories.add(legacyDirectory);
                Files.deleteIfExists(legacyDirectory.resolve(
                    safeFileName(id) + ".sysml"
                ));
                declarationsByActivity
                    .computeIfAbsent(
                        activityId,
                        ignored -> new ArrayList<>()
                    )
                    .add(entitySysml(entity, kind, status));
            }

            for (Path legacyDirectory : legacyDirectories) {
                if (!Files.isDirectory(legacyDirectory)) {
                    continue;
                }
                try (var contents = Files.list(legacyDirectory)) {
                    if (contents.findAny().isEmpty()) {
                        Files.delete(legacyDirectory);
                    }
                }
            }

            for (Map.Entry<String, List<String>> activity
                : declarationsByActivity.entrySet()) {
                Path activityDirectory = root.resolve(activity.getKey());
                Files.createDirectories(activityDirectory);
                Path sysml =
                    activityDirectory.resolve("definitions.sysml");
                String packageText =
                    renderSysmlPackage(
                        sysmlActivityName(activity.getKey()),
                        String.join("\n\n", activity.getValue())
                    );
                Files.writeString(
                    sysml,
                    packageText,
                    StandardCharsets.UTF_8
                );
            }

            Set<String> generatedMachines = new HashSet<>();
            for (EObject entity : entities) {
                if (!"StateMachine".equals(entity.eClass().getName())) {
                    continue;
                }
                String id = string(entity, "id");
                if (id == null || id.isBlank()
                    || "deleted".equals(string(entity, "status"))) {
                    continue;
                }
                writeStateMachineCpp(entity, id);
                generatedMachines.add(id);
            }

            for (EObject artifact : list(workspace, "cppArtifacts")) {
                String id = string(artifact, "id");
                if (id == null || id.isBlank()) {
                    continue;
                }
                EObject stateMachine = reference(artifact, "stateMachine");
                if (stateMachine != null) {
                    if (generatedMachines.add(id)) {
                        writeStateMachineCpp(stateMachine, id);
                    }
                    continue;
                }
                if (generatedMachines.contains(id)) {
                    continue;
                }
                String language =
                    string(artifact, "language");
                Path directory =
                    root.resolve("software-implementation")
                        .resolve("cpp_implementation");
                Files.createDirectories(directory);
                CppStateMachineEmitter.GeneratedFiles generated =
                    new CppStateMachineEmitter().generate(
                        language,
                        safeFileName(id) + ".hpp",
                        string(artifact, "outputType"),
                        string(artifact, "initialState"),
                        string(artifact, "functionName"),
                        stringList(artifact, "inputParameters"),
                        stringList(artifact, "outputStates"),
                        stringList(artifact, "transitionRules")
                    );
                Files.writeString(
                    directory.resolve(safeFileName(id) + ".hpp"),
                    generated.header(),
                    StandardCharsets.UTF_8
                );
                Files.writeString(
                    directory.resolve(safeFileName(id) + ".cpp"),
                    generated.source(),
                    StandardCharsets.UTF_8
                );
            }
        } catch (IOException exception) {
            throw new IllegalStateException(
                "Unable to write lifecycle derived files",
                exception
            );
        }
    }

    private void writeStateMachineCpp(EObject machine, String id)
        throws IOException {
        List<String> inputs = list(machine, "inputs").stream()
            .map(input -> string(input, "name") + ":"
                + string(input, "type"))
            .toList();
        List<String> states = list(machine, "states").stream()
            .map(state -> string(state, "name"))
            .toList();
        List<String> transitions =
            list(machine, "transitions").stream()
                .map(transition -> string(transition, "sourceState")
                    + " -> " + string(transition, "targetState")
                    + " when " + string(transition, "guard"))
                .toList();
        Path directory =
            root.resolve("software-implementation")
                .resolve("cpp_implementation");
        Files.createDirectories(directory);
        CppStateMachineEmitter.GeneratedFiles generated =
            new CppStateMachineEmitter().generate(
                string(machine, "language"),
                safeFileName(id) + ".hpp",
                string(machine, "outputType"),
                string(machine, "initialState"),
                string(machine, "functionName"),
                inputs,
                states,
                transitions
            );
        Files.writeString(
            directory.resolve(safeFileName(id) + ".hpp"),
            generated.header(),
            StandardCharsets.UTF_8
        );
        Files.writeString(
            directory.resolve(safeFileName(id) + ".cpp"),
            generated.source(),
            StandardCharsets.UTF_8
        );
    }

    private EObject loadWorkspace() {
        Path index = root.resolve("lifecycle.xmi");
        if (!Files.isRegularFile(index)) {
            return null;
        }
        try {
            Resource resource = resourceSet.getResource(
                URI.createFileURI(index.toAbsolutePath().toString()),
                true
            );
            if (resource == null
                || resource.getContents().isEmpty()) {
                return null;
            }
            return resource.getContents().get(0);
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                "Unable to load lifecycle model " + index,
                exception
            );
        }
    }

    private EObject createWorkspace(EPackage pkg) {
        EObject result = pkg.getEFactoryInstance().create(
            LifecycleEcoreMetamodel.classFor(
                pkg,
                "LifecycleWorkspace"
            )
        );
        for (String feature : List.of(
            "entities",
            "traces",
            "operations",
            "cppArtifacts"
        )) {
            list(result, feature);
        }
        EObject resultObject = pkg.getEFactoryInstance().create(
            LifecycleEcoreMetamodel.classFor(
                pkg,
                "LifecycleResult"
            )
        );
        set(result, "result", resultObject);
        return result;
    }

    private Resource resourceForWorkspace() {
        Path index = root.resolve("lifecycle.xmi");
        URI uri = URI.createFileURI(index.toAbsolutePath().toString());
        Resource existing = resourceSet.getResource(uri, false);
        if (existing != null) {
            return existing;
        }
        Resource resource = resourceSet.createResource(uri);
        if (resource.getContents().isEmpty()) {
            resource.getContents().add(workspace);
        }
        return resource;
    }

    @SuppressWarnings("unchecked")
    private static org.eclipse.emf.common.util.EList<EObject> list(
        EObject owner,
        String featureName
    ) {
        return (org.eclipse.emf.common.util.EList<EObject>) owner.eGet(
            owner.eClass().getEStructuralFeature(featureName)
        );
    }

    private static String string(EObject object, String featureName) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
        return value == null ? null : String.valueOf(value);
    }

    private static EObject reference(EObject object, String featureName) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
        return value instanceof EObject target ? target : null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(
        EObject owner,
        String featureName
    ) {
        return List.copyOf(
            (org.eclipse.emf.common.util.EList<String>) owner.eGet(
                owner.eClass().getEStructuralFeature(featureName)
            )
        );
    }

    private static void set(
        EObject object,
        String featureName,
        Object value
    ) {
        object.eSet(
            object.eClass().getEStructuralFeature(featureName),
            value
        );
    }

    private static String entitySysml(
        EObject entity,
        String kind,
        String status
    ) {
        String id = string(entity, "id");
        String name = string(entity, "name");
        Integer revision =
            (Integer) entity.eGet(
                entity.eClass().getEStructuralFeature("revision")
            );
        String declarationName =
            sysmlIdentifier(id);
        String doc =
            name == null
                ? ""
                : "    doc /* " +
                    name.replace("*/", "* /") +
                    " */\n";
        String metadata =
            "    // lifecycle status=" +
                (status == null ? "active" : status) +
                " revision=" +
                revision +
                "\n";
        return sysmlKeyword(kind) +
            " " +
            declarationName +
            " {\n" +
            doc +
            metadata +
            "}";
    }

    private static String sysmlKeyword(String kind) {
        if (kind == null) {
            return "part def";
        }
        return switch (kind) {
            case "STAKEHOLDER_NEED", "CONCERN",
                 "CHANGE_REQUEST" -> "concern def";
            case "CONOPS", "BEHAVIOR", "ENTRYPOINT",
                 "VALIDATION_SCENARIO" -> "action def";
            case "REQUIREMENT" -> "requirement def";
            case "CONSTRAINT" -> "constraint def";
            case "INTERFACE" -> "interface def";
            case "PORT" -> "port def";
            case "DATA_TYPE" -> "attribute def";
            case "TEST_SUITE", "TEST_CASE",
                 "VERIFICATION_PLAN" -> "verification def";
            case "VERIFICATION_EVIDENCE",
                 "BASELINE", "RELEASE" -> "metadata def";
            default -> "part def";
        };
    }

    private static String sysmlActivityName(String activityId) {
        StringBuilder name = new StringBuilder("Lifecycle ");
        boolean capitalize = true;
        for (int index = 0; index < activityId.length(); index++) {
            char character = activityId.charAt(index);
            if (character == '-' || character == '_') {
                name.append(' ');
                capitalize = true;
            } else {
                name.append(
                    capitalize
                        ? Character.toUpperCase(character)
                        : character
                );
                capitalize = false;
            }
        }
        return name.toString();
    }

    private static String renderSysmlPackage(
        String packageName,
        String body
    ) {
        String template =
            readTemplate(
                "/templates/sysml/package.sysml.template"
            );
        return template
            .replace("{PACKAGE_NAME}", escapeSysmlString(packageName))
            .replace("{BODY}", indent(body, 4));
    }

    private static String readTemplate(String resourceName) {
        try (java.io.InputStream input =
                 LifecycleStore.class
                     .getResourceAsStream(resourceName)) {
            if (input == null) {
                throw new IllegalStateException(
                    "Template not found: " + resourceName
                );
            }
            return new String(
                input.readAllBytes(),
                StandardCharsets.UTF_8
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                "Unable to read template " + resourceName,
                exception
            );
        }
    }

    private static String escapeSysmlString(String value) {
        return value == null
            ? ""
            : value.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\"", "\\\"");
    }

    private static String sysmlIdentifier(String value) {
        String result =
            value == null
                ? "LifecycleEntity"
                : value.replaceAll("[^A-Za-z0-9_]", "_");
        if (result.isBlank()) {
            return "LifecycleEntity";
        }
        if (Character.isDigit(result.charAt(0))) {
            result = "_" + result;
        }
        return result;
    }

    private static String indent(String value, int spaces) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String prefix = " ".repeat(spaces);
        String[] lines = value.strip().split("\n", -1);
        StringBuilder indented = new StringBuilder();
        for (int index = 0; index < lines.length; index++) {
            if (index > 0) {
                indented.append('\n');
            }
            if (!lines[index].isBlank()) {
                indented.append(prefix);
            }
            indented.append(lines[index]);
        }
        return indented.toString();
    }

    private static String safeFileName(String value) {
        StringBuilder result = new StringBuilder();
        for (char character : value.toCharArray()) {
            result.append(
                Character.isLetterOrDigit(character)
                    || character == '-'
                    ? character
                    : '_'
            );
        }
        return result.toString();
    }
}
