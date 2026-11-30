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
import java.util.List;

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
            List<String> entityDeclarations = new ArrayList<>();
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
                Path activityDirectory =
                    root.resolve(activityId)
                        .resolve(kind == null
                            ? "entity"
                            : kind.toLowerCase());
                Files.createDirectories(activityDirectory);
                Path sysml = activityDirectory.resolve(
                    safeFileName(id) + ".sysml"
                );
                String declaration =
                    entitySysml(entity, kind, status);
                String packageText =
                    renderSysmlPackage(
                        sysmlKindName(kind),
                        declaration
                    );
                Files.writeString(
                    sysml,
                    packageText,
                    StandardCharsets.UTF_8
                );
                entityDeclarations.add(
                    declaration
                );
            }

            for (EObject artifact : list(workspace, "cppArtifacts")) {
                String id = string(artifact, "id");
                if (id == null || id.isBlank()) {
                    continue;
                }
                String entrypointRef =
                    string(artifact, "entrypointRef");
                String language =
                    string(artifact, "language");
                String header =
                    string(artifact, "header");
                String source =
                    string(artifact, "source");
                String signature =
                    string(artifact, "signature");
                Path directory =
                    root.resolve("software-implementation")
                        .resolve("cpp_implementation");
                Files.createDirectories(directory);
                String headerType =
                    cppTypeName(id);
                String declaration =
                    cppDeclaration(signature);
                if (signature == null || signature.isBlank()) {
                    throw new IllegalStateException(
                        "C++ implementation signature is required for " +
                            id
                    );
                }
                if (source == null || source.isBlank()) {
                    throwTemplateSourceMissing(id);
                }
                String headerText =
                    headerTemplate(
                        "BatteryLifecycle",
                        cppEnumerations(source),
                        declaration == null
                            ? ""
                            : declaration
                    );
                String implementationText =
                    cppTemplate(
                        "BatteryLifecycle",
                        safeFileName(id) + ".hpp",
                        cppImplementationSource(source)
                    );
                Files.writeString(
                    directory.resolve(safeFileName(id) + ".hpp"),
                    headerText,
                    StandardCharsets.UTF_8
                );
                Files.writeString(
                    directory.resolve(safeFileName(id) + ".cpp"),
                    implementationText,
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
                : "        doc /* " +
                    name.replace("*/", "* /") +
                    " */\n";
        String metadata =
            "        // lifecycle status=" +
                (status == null ? "active" : status) +
                " revision=" +
                revision +
                "\n";
        return "    " +
            sysmlKeyword(kind) +
            " " +
            declarationName +
            " {\n" +
            doc +
            metadata +
            "    }";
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

    private static String sysmlKindName(String kind) {
        if (kind == null) {
            return "Lifecycle";
        }
        return switch (kind) {
            case "STAKEHOLDER_NEED",
                 "CONCERN",
                 "CHANGE_REQUEST" -> "Lifecycle Stakeholder";
            case "CONOPS",
                 "VALIDATION_SCENARIO",
                 "BEHAVIOR",
                 "ENTRYPOINT" -> "Lifecycle Behavior";
            case "REQUIREMENT",
                 "CONSTRAINT" -> "Lifecycle Requirements";
            case "TEST_SUITE",
                 "TEST_CASE",
                 "VERIFICATION_PLAN",
                 "VERIFICATION_EVIDENCE" ->
                "Lifecycle Verification";
            case "BASELINE",
                 "RELEASE" -> "Lifecycle Release";
            default -> "Lifecycle Architecture";
        };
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

    private static String headerTemplate(
        String namespace,
        String enumerations,
        String declarations
    ) {
        String template =
            readTemplate(
                "/templates/cpp/header.hpp.template"
            );
        return template
            .replace("{NAMESPACE}", cppNamespace(namespace))
            .replace("{ENUMERATIONS}", enumerations)
            .replace("{DECLARATIONS}", declarations);
    }

    private static String cppTemplate(
        String namespace,
        String headerName,
        String implementation
    ) {
        String template =
            readTemplate(
                "/templates/cpp/implementation.cpp.template"
            );
        return template
            .replace("{NAMESPACE}", cppNamespace(namespace))
            .replace("{HEADER_NAME}", escapeCppString(headerName))
            .replace("{IMPLEMENTATION}", indent(implementation, 4));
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

    private static String cppDeclaration(String signature) {
        if (signature == null || signature.isBlank()) {
            return null;
        }
        String trimmed = signature.trim();
        if (!trimmed.endsWith(";")) {
            trimmed = trimmed + ";";
        }
        return "    " + trimmed;
    }

    private static String cppEnumerations(String source) {
        if (source == null || source.isBlank()) {
            return "";
        }
        java.util.regex.Matcher enumClass =
            java.util.regex.Pattern.compile(
                "(?ms)enum\\s+class\\s+([A-Za-z_]\\w*)\\s*\\{[^}]*\\};"
            ).matcher(source);
        java.util.regex.Matcher enumPlain =
            java.util.regex.Pattern.compile(
                "(?ms)enum\\s+(?!class(?:\\s|\\{))([A-Za-z_]\\w*)\\s*\\{[^}]*\\};"
            ).matcher(source);
        StringBuilder result = new StringBuilder();
        while (enumClass.find()) {
            result.append("    ")
                .append(enumClass.group().trim()
                    .replaceFirst(
                        "^enum",
                        "enum"
                    ))
                .append("\n");
        }
        while (enumPlain.find()) {
            result.append("    ")
                .append(enumPlain.group().trim())
                .append("\n");
        }
        return result.toString();
    }

    private static String cppImplementationSource(String source) {
        String result = source;
        result =
            result.replaceAll(
                "(?ms)enum\\s+class\\s+[A-Za-z_]\\w*\\s*\\{[^}]*\\};",
                ""
            );
        result =
            result.replaceAll(
                "(?ms)enum\\s+(?!class(?:\\s|\\{))[A-Za-z_]\\w*\\s*\\{[^}]*\\};",
                ""
            );
        result =
            result.replaceAll(
                "(?m)^\\s*#include\\s*[^\\r\\n]*$\\r?\\n?",
                ""
            );
        result = stripNamespaceWrapper(result, "BatteryLifecycle");
        return result.trim() + "\n";
    }

    private static String stripNamespaceWrapper(
        String source,
        String namespace
    ) {
        String result =
            source.replaceAll(
                "(?m)^\\s*namespace\\s+" +
                    java.util.regex.Pattern.quote(
                        cppIdentifier(namespace)
                    ) +
                    "\\s*\\{\\s*$\\n?",
                ""
            );
        result =
            result.replaceAll(
                "(?m)^\\s*}\\s*//\\s*namespace\\s+" +
                    java.util.regex.Pattern.quote(
                        cppIdentifier(namespace)
                    ) +
                    "\\s*$\\n?",
                ""
            );
        return result;
    }

    private static String cppTypeName(String value) {
        if (value == null || value.isBlank()) {
            return "LifecycleValue";
        }
        String[] parts =
            value.toLowerCase().replaceAll("[^a-zA-Z0-9]+", "_")
                .split("_");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            result.append(Character.toUpperCase(part.charAt(0)));
            result.append(part.substring(1));
        }
        if (result.isEmpty()) {
            return "LifecycleValue";
        }
        return result.toString();
    }

    private static String cppNamespace(String value) {
        return cppIdentifier(value);
    }

    private static void throwTemplateSourceMissing(
        String id
    ) {
        throw new IllegalStateException(
            "C++ implementation source is required for " +
                id
        );
    }

    private static String cppIdentifier(String value) {
        String result =
            value == null
                ? ""
                : value.replaceAll("[^A-Za-z0-9_]", "_");
        if (result.isBlank()
            || Character.isDigit(result.charAt(0))) {
            result = "_" + result;
        }
        return result;
    }

    private static String escapeCppString(String value) {
        return value == null
            ? ""
            : value.replace("\\", "\\\\")
                .replace("\"", "\\\"");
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
        return prefix +
            value.replace("\n", "\n" + prefix).trim();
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
