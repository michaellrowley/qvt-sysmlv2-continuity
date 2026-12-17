package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;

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

    public Path root() {
        return root;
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
                "Unable to save lifecycle model: " + exception,
                exception
            );
        }
    }

    public void validateGenerators(LifecycleOperation operation) {
        for (LifecycleArtifactGenerator generator :
            ServiceLoader.load(LifecycleArtifactGenerator.class)) {
            generator.validate(root, workspace, operation);
        }
    }

    public void generateArtifacts(List<String> resultEntityRefs) {
        for (LifecycleArtifactGenerator generator :
            ServiceLoader.load(LifecycleArtifactGenerator.class)) {
            generator.generate(root, workspace, resultEntityRefs);
        }
    }

    private EObject loadWorkspace() {
        Path index = root.resolve("lifecycle.xmi");
        if (!Files.isRegularFile(index)) {
            return null;
        }
        try {
            Resource resource = resourceSet.createResource(
                URI.createFileURI(index.toAbsolutePath().toString())
            );
            if (resource == null) {
                throw new IllegalStateException(
                    "No XMI resource factory for lifecycle model " + index
                );
            }
            resource.load(
                new ByteArrayInputStream(
                    LifecycleXmiMigration.migrate(Files.readAllBytes(index))
                ),
                null
            );
            if (resource.getContents().isEmpty()) {
                return null;
            }
            EObject loaded = resource.getContents().get(0);
            for (String feature : List.of("entities", "operations")) {
                for (EObject owner : list(loaded, feature)) {
                    if ("BEHAVIOR".equals(owner.eGet(
                        owner.eClass().getEStructuralFeature("kind")))) {
                        var legacy = owner.eClass().getEStructuralFeature("requirementRef");
                        if (owner.eGet(legacy) instanceof EObject requirement) {
                            list(owner, "requirementRefs").add(requirement);
                            owner.eUnset(legacy);
                        }
                    }
                }
            }
            return loaded;
        } catch (IOException | RuntimeException exception) {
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
}