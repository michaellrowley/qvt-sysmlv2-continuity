package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.m2m.qvt.oml.BasicModelExtent;
import org.eclipse.m2m.qvt.oml.ExecutionContextImpl;
import org.eclipse.m2m.qvt.oml.ExecutionDiagnostic;
import org.eclipse.m2m.qvt.oml.ModelExtent;
import org.eclipse.m2m.qvt.oml.TransformationExecutor;
import org.github.michaellrowley.sysmlqvt.crud.CrudEntity;
import org.github.michaellrowley.sysmlqvt.crud.CrudRequest;
import org.github.michaellrowley.sysmlqvt.crud.CrudTraceLink;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CrudQvtEngine {
    public record Result(
        boolean successful,
        String diagnostic,
        String resultEntityId,
        int resultRevision,
        String resultStatus,
        List<String> resultEntityIds,
        List<String> resultTraceRefs
    ) {
    }

    public Result execute(
        List<CrudEntity> entities,
        List<CrudTraceLink> traces,
        CrudRequest request
    ) {
        Path transformation;
        try {
            transformation = resolveTransformation();
        } catch (IOException exception) {
            return new Result(
                false,
                "Unable to load CRUD QVTo transformation: " +
                    exception.getMessage(),
                null,
                0,
                null,
                List.of(),
                List.of()
            );
        }

        String stage = "load";
        try {
            EPackage crudPackage = CrudEcoreMetamodel.crudPackage();
            ResourceSet resourceSet = new ResourceSetImpl();
            resourceSet.getResourceFactoryRegistry()
                .getExtensionToFactoryMap()
                .put("xmi", new XMIResourceFactoryImpl());
            resourceSet.getPackageRegistry()
                .put(CrudEcoreMetamodel.CRUD_NS, crudPackage);
            resourceSet.getPackageRegistry()
                .put("crud", crudPackage);

            EObject workspace = createWorkspace(
                resourceSet,
                entities,
                traces,
                request
            );
            ModelExtent crudExtent =
                new BasicModelExtent(
                    new ArrayList<EObject>(List.of(workspace))
                );

            URI transformationUri =
                URI.createFileURI(
                    transformation.toAbsolutePath().toFile().getAbsolutePath()
                );
            TransformationExecutor executor =
                new TransformationExecutor(
                    transformationUri,
                    org.eclipse.emf.ecore.EPackage.Registry.INSTANCE
                );

            Diagnostic loadDiagnostic = executor.loadTransformation();
            if (loadDiagnostic.getSeverity() >= Diagnostic.ERROR) {
                List<String> diagnostics = new ArrayList<>();
                diagnostics.add(
                    "Eclipse QVTd load failed: " +
                        loadDiagnostic.getMessage()
                );
                for (Diagnostic child : loadDiagnostic.getChildren()) {
                    diagnostics.add("  " + child.getMessage());
                }
                executor.cleanup();
                return new Result(
                    false,
                    String.join("\n", diagnostics),
                    null,
                    0,
                    null,
                    List.of(),
                    List.of()
                );
            }

            ExecutionContextImpl context = new ExecutionContextImpl();
            context.setConfigProperty("keepModeling", true);
            stage = "execute";
            ExecutionDiagnostic execution =
                executor.execute(
                    context,
                    new ModelExtent[]{crudExtent}
                );

            if (execution.getSeverity() != Diagnostic.OK) {
                List<String> diagnostics = new ArrayList<>();
                diagnostics.add(
                    "Eclipse QVTd failed: " + execution.getMessage()
                );
                for (Diagnostic child : execution.getChildren()) {
                    diagnostics.add("  " + child.getMessage());
                }
                executor.cleanup();
                return new Result(
                    false,
                    String.join("\n", diagnostics),
                    null,
                    0,
                    null,
                    List.of(),
                    List.of()
                );
            }

            EObject requestObject =
                (EObject) workspace.eGet(
                    workspace.eClass().getEStructuralFeature("request")
                );

            boolean successful =
                Boolean.TRUE.equals(
                    requestObject.eGet(
                        requestObject.eClass()
                            .getEStructuralFeature("success")
                    )
                );
            String diagnostic = stringAttribute(
                requestObject,
                "diagnostic"
            );
            String resultEntityId = stringAttribute(
                requestObject,
                "resultEntityId"
            );
            Number revision =
                numberAttribute(requestObject, "resultRevision");
            String resultStatus = stringAttribute(
                requestObject,
                "resultStatus"
            );
            List<String> resultEntityIds = stringList(
                requestObject,
                "resultEntityIds"
            );
            List<String> resultTraceRefs = stringList(
                requestObject,
                "resultTraceRefs"
            );

            executor.cleanup();
            return new Result(
                successful,
                diagnostic,
                resultEntityId,
                revision == null ? 0 : revision.intValue(),
                resultStatus,
                resultEntityIds,
                resultTraceRefs
            );
        } catch (RuntimeException | LinkageError exception) {
            return new Result(
                false,
                "Eclipse QVTd " + stage + " failed for " +
                    transformation + ": " + exception.getMessage(),
                null,
                0,
                null,
                List.of(),
                List.of()
            );
        }
    }

    private EObject createWorkspace(
        ResourceSet resourceSet,
        List<CrudEntity> entities,
        List<CrudTraceLink> traces,
        CrudRequest request
    ) {
        EPackage pkg =
            resourceSet.getPackageRegistry()
                .getEPackage(CrudEcoreMetamodel.CRUD_NS);
        if (pkg == null) {
            pkg = CrudEcoreMetamodel.crudPackage();
        }

        EObject workspace = createObject(pkg, "CrudWorkspace");
        org.eclipse.emf.common.util.EList<EObject> entityList =
            list(workspace, "entities");
        for (CrudEntity entity : entities) {
            EObject object = createObject(pkg, "CrudEntity");
            set(object, "id", entity.id());
            set(object, "kind", entity.kind().name());
            set(object, "activityId", entity.activityId());
            set(object, "parentId", entity.parentId());
            set(object, "name", entity.name());
            set(object, "status", entity.status());
            set(object, "revision", entity.revision());
            set(object, "createdAt", entity.createdAt());
            set(object, "updatedAt", entity.updatedAt());
            set(object, "ref", entity.ref());
            set(object, "properties", new LinkedHashMap<>(entity.properties()));
            setStrings(
                object,
                "prerequisiteRefs",
                prerequisiteRefs(entity.properties())
            );
            entityList.add(object);
        }

        org.eclipse.emf.common.util.EList<EObject> traceList =
            list(workspace, "traces");
        for (CrudTraceLink trace : traces) {
            EObject object = createObject(pkg, "CrudTrace");
            set(object, "id", trace.id());
            set(object, "kind", trace.kind());
            set(object, "sourceRef", trace.sourceRef());
            set(object, "targetRef", trace.targetRef());
            set(object, "status", trace.status());
            traceList.add(object);
        }

        EObject requestObject = createObject(pkg, "CrudRequest");
        set(requestObject, "operator", request.operator().name());
        set(requestObject, "activityId", request.activityId());
        set(requestObject, "kind",
            request.kind() == null ? null : request.kind().name());
        set(requestObject, "id", request.id());
        set(requestObject, "parentId", request.parentId());
        set(requestObject, "name", request.name());
        set(requestObject, "includeDeleted", request.includeDeleted());
        set(requestObject, "properties",
            new LinkedHashMap<>(request.properties()));
        setStrings(
            requestObject,
            "prerequisiteRefs",
            prerequisiteRefs(request.properties())
        );
        set(requestObject, "success", false);
        set(requestObject, "diagnostic", "");
        set(requestObject, "resultEntityId", "");
        set(requestObject, "resultRevision", 0);
        set(requestObject, "resultStatus", "");
        setStrings(requestObject, "resultEntityIds", List.of());
        setStrings(requestObject, "resultTraceRefs", List.of());

        workspace.eSet(
            workspace.eClass().getEStructuralFeature("request"),
            requestObject
        );
        return workspace;
    }

    private static EObject createObject(EPackage pkg, String className) {
        return pkg.getEFactoryInstance().create(
            CrudEcoreMetamodel.classFor(pkg, className)
        );
    }

    private static org.eclipse.emf.common.util.EList<EObject> list(
        EObject owner,
        String featureName
    ) {
        Object value = owner.eGet(
            owner.eClass().getEStructuralFeature(featureName)
        );
        @SuppressWarnings("unchecked")
        org.eclipse.emf.common.util.EList<EObject> result =
            (org.eclipse.emf.common.util.EList<EObject>) value;
        return result;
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

    private static void setStrings(
        EObject object,
        String featureName,
        List<String> values
    ) {
        org.eclipse.emf.common.util.EList<String> target =
            stringListObject(object, featureName);
        target.clear();
        target.addAll(values);
    }

    @SuppressWarnings("unchecked")
    private static org.eclipse.emf.common.util.EList<String> stringListObject(
        EObject object,
        String featureName
    ) {
        return (org.eclipse.emf.common.util.EList<String>) object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
    }

    private static String stringAttribute(
        EObject object,
        String featureName
    ) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
        return value == null ? "" : String.valueOf(value);
    }

    private static Number numberAttribute(
        EObject object,
        String featureName
    ) {
        Object value = object.eGet(
            object.eClass().getEStructuralFeature(featureName)
        );
        return value instanceof Number number ? number : null;
    }

    private static List<String> stringList(
        EObject object,
        String featureName
    ) {
        org.eclipse.emf.common.util.EList<String> values =
            stringListObject(object, featureName);
        return List.copyOf(values);
    }

    private static List<String> prerequisiteRefs(
        Map<String, Object> properties
    ) {
        Object value = properties.get("prerequisiteRefs");
        if (value instanceof Iterable<?> iterable) {
            List<String> refs = new ArrayList<>();
            for (Object item : iterable) {
                refs.add(String.valueOf(item));
            }
            return refs;
        }
        List<String> refs = new ArrayList<>();
        for (String key : List.of(
            "concern",
            "stakeholder_need",
            "stakeholder_needs",
            "conops",
            "domain",
            "subsystem",
            "component",
            "module",
            "requirement",
            "constraint",
            "interface",
            "port",
            "behavior",
            "entrypoint",
            "cpp_implementation",
            "cppImplementation",
            "build_target",
            "buildTarget",
            "test_suite",
            "test_case",
            "testCase",
            "verification_plan",
            "verificationPlan",
            "verification_evidence",
            "baseline",
            "release",
            "target",
            "parent"
        )) {
            Object candidate = properties.get(key);
            if (candidate instanceof Iterable<?> iterable) {
                for (Object item : iterable) {
                    String text = String.valueOf(item);
                    refs.add(text);
                }
            } else if (candidate != null) {
                String text = String.valueOf(candidate);
                if (!text.isBlank()) {
                    refs.add(text);
                }
            }
        }
        return refs;
    }

    private static Path resolveTransformation() throws IOException {
        Path local = Path.of("qvt/CrudLifecycle.qvto");
        if (Files.isRegularFile(local)) {
            return local.toAbsolutePath();
        }

        try (InputStream input =
                 CrudQvtEngine.class.getResourceAsStream(
                     "/qvt/CrudLifecycle.qvto"
                 )) {
            if (input == null) {
                throw new IOException(
                    "Transformation resource not found: " +
                        "/qvt/CrudLifecycle.qvto"
                );
            }
            Path directory =
                Files.createTempDirectory("crud-qvt-");
            Path output = directory.resolve("CrudLifecycle.qvto");
            Files.copy(
                input,
                output,
                StandardCopyOption.REPLACE_EXISTING
            );
            return output;
        }
    }
}
