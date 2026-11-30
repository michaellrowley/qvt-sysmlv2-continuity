package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

    public Result executeAll(
        LifecycleStore store
    ) {
        List<String> traceRefs = new ArrayList<>();
        for (String fileName : List.of(
            "StakeholderNeeds.qvtr",
            "ConopsValidation.qvtr",
            "SystemArchitecture.qvtr",
            "Requirements.qvtr",
            "DetailedDesign.qvtr",
            "SoftwareImplementation.qvtr",
            "VerificationRelease.qvtr"
        )) {
            Result result =
                execute(store, resolveTransformation(fileName));
            if (!result.successful()) {
                return result;
            }
            traceRefs.addAll(result.traceRefs());
        }
        return new Result(
            true,
            "",
            List.copyOf(traceRefs)
        );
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
                    ResourceSet.class
                ).invoke(
                    null,
                    projectManager,
                    store.resourceSet()
                );

            Object environmentFactory =
                qvti.getClass()
                    .getMethod("getEnvironmentFactory")
                    .invoke(qvti);
            registerLifecycleMetamodel(environmentFactory);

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
            if (imperativeTransformation == null) {
                return new Result(
                    false,
                    "QVT-R compilation returned no imperative transformation",
                    List.of()
                );
            }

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
                    Resource.class
                )
                .invoke(
                    lifecycleInstance,
                    store.sourceResource()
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

            if (!Boolean.TRUE.equals(success)) {
                return new Result(
                    false,
                    "QVT-R trace execution failed",
                    List.of()
                );
            }
            return new Result(
                true,
                "",
                List.of()
            );
        } catch (ReflectiveOperationException |
                 RuntimeException exception) {
            Throwable cause =
                exception instanceof java.lang.reflect.InvocationTargetException
                    ? exception.getCause()
                    : exception;
            String detail =
                cause == null
                    ? exception.getClass().getSimpleName()
                    : cause.getClass().getSimpleName() +
                        ": " +
                        (cause.getMessage() == null
                            ? "no diagnostic"
                            : cause.getMessage());
            if (cause != null
                && cause.getStackTrace().length > 0) {
                detail += " at " +
                    cause.getStackTrace()[0];
                for (int index = 1;
                     index < Math.min(
                         5,
                         cause.getStackTrace().length
                     );
                     index++) {
                    detail += "\n  " +
                        cause.getStackTrace()[index];
                }
            }
            return new Result(
                false,
                "QVT-R execution unavailable: " +
                    detail,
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
        rs.getResourceFactoryRegistry()
            .getExtensionToFactoryMap()
            .put("ecore", new XMIResourceFactoryImpl());
        rs.getResourceFactoryRegistry()
            .getExtensionToFactoryMap()
            .put("genmodel", new XMIResourceFactoryImpl());

        mapImportResource(
            rs,
            "platform:/resource/qvt/Lifecycle.ecore",
            "qvt/Lifecycle.ecore"
        );
        registerGenModel(
            rs,
            pkg,
            "Lifecycle",
            "platform:/resource/qvt/Lifecycle.genmodel"
        );
        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.qvtd.runtime/model/QVTtrace.ecore",
            "/model/QVTtrace.ecore"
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
        mapPlatformResource(
            rs,
            "platform:/resource/org.eclipse.ocl.pivot/model/oclstdlib.genmodel",
            "/model/oclstdlib.genmodel"
        );
    }

    private void registerGenModel(
        ResourceSet rs,
        EPackage pkg,
        String modelName,
        String genModelUri
    ) throws Exception {
        Class<?> factoryClass =
            Class.forName(
                "org.eclipse.emf.codegen.ecore.genmodel.GenModelFactory"
            );
        Object factory =
            factoryClass
                .getField("eINSTANCE")
                .get(null);
        Object genModel =
            factoryClass
                .getMethod("createGenModel")
                .invoke(factory);
        genModel.getClass()
            .getMethod("setModelName", String.class)
            .invoke(genModel, modelName);
        genModel.getClass()
            .getMethod("setModelDirectory", String.class)
            .invoke(genModel, "/");
        genModel.getClass()
            .getMethod("initialize", java.util.Collection.class)
            .invoke(
                genModel,
                java.util.Collections.singleton(pkg)
            );
        Resource resource =
            rs.createResource(
                URI.createURI(genModelUri)
            );
        resource.getContents().add((EObject) genModel);
    }

    private void mapImportResource(
        ResourceSet rs,
        String platformUri,
        String localPath
    ) throws IOException {
        Path local =
            Path.of(localPath);
        URI fileUri;
        if (Files.isRegularFile(local)) {
            fileUri =
                URI.createFileURI(
                    local.toAbsolutePath().toString()
                );
        } else {
            try (InputStream input =
                     LifecycleQvtrEngine.class
                         .getResourceAsStream(
                             "/" + localPath
                         )) {
                if (input == null) {
                    throw new IOException(
                        "Missing QVT-R metamodel " + localPath
                    );
                }
                Path directory =
                    Files.createTempDirectory(
                        "lifecycle-qvtr-import-"
                    );
                Path file =
                    directory.resolve(
                        Path.of(localPath).getFileName()
                    );
                Files.copy(
                    input,
                    file,
                    StandardCopyOption.REPLACE_EXISTING
                );
                fileUri =
                    URI.createFileURI(
                        file.toAbsolutePath().toString()
                    );
            }
        }
        rs.getURIConverter()
            .getURIMap()
            .put(
                URI.createURI(platformUri),
                fileUri
            );
        rs.getResource(fileUri, true);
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
                throw new IOException(
                    "Missing required platform resource " +
                        classpathResource
                );
            }
            Path directory =
                Files.createTempDirectory(
                    "lifecycle-qvtr-resource-"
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
            URI fileUri =
                URI.createFileURI(
                    file.toAbsolutePath().toString()
                );
            rs.getURIConverter()
                .getURIMap()
                .put(
                    URI.createURI(platformUri),
                    fileUri
                );
            rs.getResource(fileUri, true);
        }
    }

    private static Path resolveTransformation(
        String fileName
    ) {
        Path local =
            Path.of("qvt/relations").resolve(fileName);
        if (Files.isRegularFile(local)) {
            return local.toAbsolutePath();
        }
        try (InputStream input =
                 LifecycleQvtrEngine.class
                     .getResourceAsStream(
                         "/qvt/relations/" + fileName
                     )) {
            if (input == null) {
                throw new IllegalArgumentException(
                    "QVT-R relation file not found: " + fileName
                );
            }
            Path directory =
                Files.createTempDirectory(
                    "lifecycle-qvtr-"
                );
            Path output =
                directory.resolve(fileName);
            Files.copy(
                input,
                output,
                StandardCopyOption.REPLACE_EXISTING
            );
            return output;
        } catch (IOException exception) {
            throw new IllegalArgumentException(
                "Unable to load QVT-R relation file: " +
                    fileName,
                exception
            );
        }
    }
}
