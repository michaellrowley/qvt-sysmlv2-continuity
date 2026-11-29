package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

import java.lang.reflect.Method;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class LifecycleQvtrEngine {
    public record Result(
        boolean successful,
        String diagnostic,
        List<String> traceRefs
    ) {
    }

    public Result execute(
        LifecycleStore store,
        Path transformation
    ) {
        try {
            setupQvtr();

            Object projectManager =
                Class.forName(
                    "org.eclipse.ocl.pivot.resource.BasicProjectManager"
                ).getField("CLASS_PATH").get(null);

            Object qvti =
                Class.forName(
                    "org.eclipse.qvtd.pivot.qvtimperative.utilities.QVTimperative"
                ).getMethod(
                    "newInstance",
                    Class.forName(
                        "org.eclipse.ocl.pivot.resource.ProjectManager"
                    ),
                    org.eclipse.emf.ecore.resource.ResourceSet.class
                ).invoke(
                    null,
                    projectManager,
                    store.resourceSet()
                );

            Object environmentFactory =
                qvti.getClass()
                    .getMethod("getEnvironmentFactory")
                    .invoke(qvti);

            registerLifecycleMetamodel(
                environmentFactory
            );

            registerLifecycleMetamodel(
                environmentFactory
            );

            Object options =
                Class.forName(
                    "org.eclipse.qvtd.compiler.DefaultCompilerOptions"
                ).getConstructor().newInstance();

            URI txURI =
                URI.createFileURI(
                    transformation.toAbsolutePath().toString()
                );
            Object chain =
                Class.forName(
                    "org.eclipse.qvtd.compiler.QVTrCompilerChain"
                ).getConstructor(
                    Class.forName(
                        "org.eclipse.qvtd.pivot.qvtimperative.evaluation.QVTiEnvironmentFactory"
                    ),
                    URI.class,
                    URI.class,
                    Class.forName(
                        "org.eclipse.qvtd.compiler.CompilerOptions"
                    )
                ).newInstance(
                    environmentFactory,
                    txURI,
                    txURI,
                    options
                );

            Object configurations =
                Class.forName(
                    "org.eclipse.qvtd.compiler.internal.common.SimpleConfigurations"
                ).getConstructor(String.class)
                    .newInstance("lifecycle");

            Object imperativeTransformation =
                chain.getClass()
                    .getMethod(
                        "compile",
                        Class.forName(
                            "org.eclipse.qvtd.compiler.internal.common.TypedModelsConfigurations"
                        )
                    )
                    .invoke(chain, configurations);

            Object entryPoint =
                Class.forName(
                    "org.eclipse.qvtd.pivot.qvtimperative.utilities.QVTimperativeUtil"
                ).getMethod(
                    "getDefaultEntryPoint",
                    Class.forName(
                        "org.eclipse.qvtd.pivot.qvtimperative.ImperativeTransformation"
                    )
                ).invoke(null, imperativeTransformation);

            Class<?> modeFactory =
                Class.forName(
                    "org.eclipse.qvtd.runtime.evaluation.ModeFactory"
                );
            Object lazyMode =
                modeFactory.getField("LAZY").get(null);

            Object executor =
                Class.forName(
                    "org.eclipse.qvtd.pivot.qvtimperative.evaluation.BasicQVTiExecutor"
                ).getConstructor(
                    Class.forName(
                        "org.eclipse.qvtd.pivot.qvtimperative.evaluation.QVTiEnvironmentFactory"
                    ),
                    Class.forName(
                        "org.eclipse.qvtd.pivot.qvtimperative.evaluation.EntryPoint"
                    ),
                    modeFactory
                ).newInstance(
                    environmentFactory,
                    entryPoint,
                    lazyMode
                );

            Object modelsManager =
                executor.getClass()
                    .getMethod("getModelsManager")
                    .invoke(executor);

            Object lifecycleInstance =
                modelsManager.getClass()
                    .getMethod(
                        "getTypedModelInstance",
                        String.class
                    )
                    .invoke(modelsManager, "lifecycle");

            lifecycleInstance.getClass()
                .getMethod(
                    "addInputResource",
                    org.eclipse.emf.ecore.resource.Resource.class
                )
                .invoke(
                    lifecycleInstance,
                    store.sourceResource()
                );

            Resource traceResource =
                store.resourceSet().createResource(
                    URI.createURI("urn:qvt:trace-output.xmi")
                );
            Object traceInstance =
                modelsManager.getClass()
                    .getMethod(
                        "getTypedModelInstance",
                        String.class
                    )
                    .invoke(modelsManager, "traces");

            traceInstance.getClass()
                .getMethod(
                    "addOutputResource",
                    org.eclipse.emf.ecore.resource.Resource.class
                )
                .invoke(
                    traceInstance,
                    traceResource
                );

            executor.getClass()
                .getMethod("checkModels")
                .invoke(executor);
            Object success =
                executor.getClass()
                    .getMethod("execute")
                    .invoke(executor);

            modelsManager.getClass()
                .getMethod(
                    "saveModels",
                    Map.class
                )
                .invoke(modelsManager, null);
            executor.getClass()
                .getMethod("dispose")
                .invoke(executor);

            boolean successful =
                Boolean.TRUE.equals(success);

            List<String> traceRefs =
                mergeTraceOutput(store, traceResource);

            if (!successful) {
                return new Result(
                    false,
                    "QVT-R trace execution failed",
                    traceRefs
                );
            }
            return new Result(
                true,
                "",
                traceRefs
            );
        } catch (ReflectiveOperationException |
                 RuntimeException exception) {
            Throwable cause =
                exception instanceof java.lang.reflect.InvocationTargetException
                    ? exception.getCause()
                    : exception;
            return new Result(
                false,
                "QVT-R execution unavailable: " +
                    (cause == null
                        ? exception.getMessage()
                        : cause.getMessage()),
                List.of()
            );
        } catch (Exception exception) {
            return new Result(
                false,
                "QVT-R execution unavailable: " +
                    exception.getMessage(),
                List.of()
            );
        }
    }

    private void registerLifecycleMetamodel(
        Object environmentFactory
    ) throws Exception {
        ResourceSet rs =
            (ResourceSet) environmentFactory.getClass()
                .getMethod("getResourceSet")
                .invoke(environmentFactory);
        EPackage pkg =
            LifecycleEcoreMetamodel.packageModel();
        rs.getPackageRegistry().put(
            LifecycleEcoreMetamodel.NS_URI,
            pkg
        );
        rs.getPackageRegistry().put("lifecycle", pkg);

        try {
            Class<?> genModelPackage =
                Class.forName(
                    "org.eclipse.emf.codegen.ecore.genmodel.GenModelPackage"
                );
            Object instance =
                genModelPackage.getField("eINSTANCE").get(null);
            String nsURI =
                (String) genModelPackage
                    .getField("eNS_URI")
                    .get(instance);
            rs.getPackageRegistry().put(
                nsURI,
                (EPackage) instance
            );
        } catch (Exception ignored) {
        }

        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.qvtd.runtime/model/QVTtrace.ecore",
            "/model/QVTtrace.ecore"
        );
        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.qvtd.runtime/model/QVTruntimeLibrary.oclstdlib",
            "/model/QVTruntimeLibrary.oclstdlib"
        );
        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.qvtd.runtime/model/QVTtrace.genmodel",
            "/model/QVTtrace.genmodel"
        );
        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.qvtd.runtime/model/QVTruntimeLibrary.genmodel",
            "/model/QVTruntimeLibrary.genmodel"
        );
    }

    private void mapPlatformResource(
        ResourceSet rs,
        String platformUri,
        String classpathResource
    ) throws IOException {
        try (InputStream input =
                 LifecycleQvtrEngine.class
                     .getResourceAsStream(classpathResource)) {
            if (input == null) {
                return;
            }
            Path directory =
                Files.createTempDirectory(
                    "qvtd-runtime-"
                );
            String fileName =
                classpathResource.substring(
                    classpathResource.lastIndexOf('/') + 1
                );
            Path file =
                directory.resolve(fileName);
            Files.copy(
                input,
                file,
                StandardCopyOption.REPLACE_EXISTING
            );
            rs.getURIConverter()
                .getURIMap()
                .put(
                    URI.createURI(platformUri),
                    URI.createFileURI(
                        file.toAbsolutePath().toString()
                    )
                );
        }
    }

    private void setupQvtr() throws Exception {
        for (String className : List.of(
            "org.eclipse.qvtd.xtext.qvtrelation.QVTrelationStandaloneSetup",
            "org.eclipse.qvtd.xtext.qvtcore.QVTcoreStandaloneSetup",
            "org.eclipse.qvtd.xtext.qvtimperative.QVTimperativeStandaloneSetup",
            "org.eclipse.qvtd.pivot.qvtschedule.QVTschedulePivotStandaloneSetup"
        )) {
            Class.forName(className)
                .getMethod("doSetup")
                .invoke(null);
        }
    }

    private List<String> mergeTraceOutput(
        LifecycleStore store,
        Resource traceResource
    ) {
        List<String> traceRefs = new ArrayList<>();
        if (traceResource == null) {
            return traceRefs;
        }

        EObject workspace = store.workspace();
        @SuppressWarnings("unchecked")
        org.eclipse.emf.common.util.EList<EObject> traces =
            (org.eclipse.emf.common.util.EList<EObject>) workspace.eGet(
                workspace.eClass().getEStructuralFeature("traces")
            );
        traces.clear();

        EPackage pkg =
            LifecycleEcoreMetamodel.packageModel();
        for (EObject trace : traceResource.getContents()) {
            String kind = string(trace, "kind");
            String source = string(trace, "sourceRef");
            String target = string(trace, "targetRef");
            String status = string(trace, "status");
            EObject materialized =
                pkg.getEFactoryInstance().create(
                    LifecycleEcoreMetamodel.classFor(
                        pkg,
                        "LifecycleTrace"
                    )
                );
            set(materialized, "id",
                "TRACE-" + kind + "-" + source + "-" + target);
            set(materialized, "kind", kind);
            set(materialized, "sourceRef", source);
            set(materialized, "targetRef", target);
            set(materialized, "status",
                status == null ? "active" : status);
            traces.add(materialized);
            traceRefs.add(
                source + " -> " + target + " [" + kind + "]"
            );
        }
        return traceRefs;
    }

    private static String string(
        EObject object,
        String featureName
    ) {
        Object value =
            object.eGet(
                object.eClass().getEStructuralFeature(featureName)
            );
        return value == null ? null : String.valueOf(value);
    }

    private static void set(
        EObject object,
        String featureName,
        Object value
    ) {
        if (value == null) {
            return;
        }
        object.eSet(
            object.eClass().getEStructuralFeature(featureName),
            value
        );
    }
}
