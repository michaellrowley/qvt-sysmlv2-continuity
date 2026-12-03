package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EFactoryImpl;

public final class LifecycleEcoreMetamodel {
    public static final String NS_URI = "urn:qvt:lifecycle";

    private LifecycleEcoreMetamodel() {
    }

    public static EPackage packageModel() {
        EPackage existing =
            EPackage.Registry.INSTANCE.getEPackage(NS_URI);
        if (existing != null) {
            return existing;
        }

        try {
            org.eclipse.emf.ecore.resource.ResourceSet rs =
                new org.eclipse.emf.ecore.resource.impl.ResourceSetImpl();
            rs.getResourceFactoryRegistry()
                .getExtensionToFactoryMap()
                .put("ecore", new org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl());
            rs.getResourceFactoryRegistry()
                .getExtensionToFactoryMap()
                .put("xmi", new org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl());

            java.nio.file.Path local =
                java.nio.file.Path.of("qvt/Lifecycle.ecore");
            URI uri;
            if (java.nio.file.Files.isRegularFile(local)) {
                uri = URI.createFileURI(
                    local.toAbsolutePath().toString()
                );
            } else {
                java.io.InputStream input =
                    LifecycleEcoreMetamodel.class
                        .getResourceAsStream(
                            "/qvt/Lifecycle.ecore"
                        );
                if (input == null) {
                    throw new java.io.IOException(
                        "Lifecycle.ecore resource not found"
                    );
                }
                java.nio.file.Path directory =
                    java.nio.file.Files.createTempDirectory(
                        "lifecycle.ecore-"
                    );
                java.nio.file.Path copy =
                    directory.resolve("Lifecycle.ecore");
                java.nio.file.Files.copy(
                    input,
                    copy,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                );
                uri = URI.createFileURI(copy.toString());
            }

            org.eclipse.emf.ecore.resource.Resource resource =
                rs.getResource(uri, true);
            if (!resource.getContents().isEmpty()
                && resource.getContents().get(0) instanceof EPackage pkg) {
                EPackage.Registry.INSTANCE.put(NS_URI, pkg);
                EPackage.Registry.INSTANCE.put("lifecycle", pkg);
                return pkg;
            }
        } catch (RuntimeException | java.io.IOException exception) {
            // Fall through to the in-process dynamic metamodel.
        }

        EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
        pkg.setName("Lifecycle");
        pkg.setNsPrefix("lifecycle");
        pkg.setNsURI(NS_URI);
        pkg.setEFactoryInstance(new EFactoryImpl() {
        });

        EClass workspace = clazz(pkg, "LifecycleWorkspace");
        EClass entity = clazz(pkg, "LifecycleEntity");
        EClass trace = clazz(pkg, "LifecycleTrace");
        EClass operation = clazz(pkg, "LifecycleOperation");
        EClass result = clazz(pkg, "LifecycleResult");
        EClass cppArtifact = clazz(pkg, "CppArtifact");
        EClass requirement = clazz(pkg, "Requirement");
        EClass stateMachine = clazz(pkg, "StateMachine");
        EClass stateMachineInput = clazz(pkg, "StateMachineInput");
        EClass stateMachineState = clazz(pkg, "StateMachineState");
        EClass stateMachineTransition =
            clazz(pkg, "StateMachineTransition");

        requirement.getESuperTypes().add(entity);
        stateMachine.getESuperTypes().add(entity);

        string(entity, "id");
        string(entity, "kind");
        string(entity, "activityId");
        string(entity, "parentId");
        string(entity, "name");
        string(entity, "status");
        integer(entity, "revision");
        string(entity, "createdAt");
        string(entity, "updatedAt");
        string(entity, "concernRef");
        string(entity, "conopsRef");
        stringList(entity, "stakeholderNeedRefs");
        string(entity, "domainRef");
        stringList(entity, "subsystemRefs");
        string(entity, "requirementRef");
        string(entity, "behaviorRef");
        string(entity, "entrypointRef");
        string(entity, "cppImplementationRef");
        string(entity, "buildTargetRef");
        string(entity, "testSuiteRef");
        string(entity, "testCaseRef");
        string(entity, "verificationPlanRef");
        string(entity, "verificationEvidenceRef");
        string(entity, "validationScenarioRef");
        string(entity, "allocationRef");
        string(entity, "deploymentRef");
        string(entity, "baselineRef");
        string(entity, "releaseRef");
        string(entity, "changeRequestRef");
        string(entity, "statement");
        string(entity, "constraintExpression");
        string(entity, "constraintVariables");
        string(entity, "signature");
        string(entity, "language");
        string(entity, "functionName");
        string(entity, "outputType");
        string(entity, "initialState");
        string(entity, "fallbackState");
        stringList(entity, "inputParameters");
        stringList(entity, "outputStates");
        stringList(entity, "transitionRules");
        string(entity, "expected");
        string(entity, "result");

        string(trace, "id");
        string(trace, "kind");
        string(trace, "sourceRef");
        string(trace, "targetRef");
        string(trace, "status");

        string(operation, "operator");
        string(operation, "kind");
        string(operation, "id");
        string(operation, "parentId");
        string(operation, "name");
        string(operation, "concernRef");
        string(operation, "conopsRef");
        stringList(operation, "stakeholderNeedRefs");
        string(operation, "domainRef");
        string(operation, "subsystemRef");
        string(operation, "requirementRef");
        string(operation, "behaviorRef");
        string(operation, "entrypointRef");
        string(operation, "cppImplementationRef");
        string(operation, "buildTargetRef");
        string(operation, "testSuiteRef");
        string(operation, "testCaseRef");
        string(operation, "verificationPlanRef");
        string(operation, "verificationEvidenceRef");
        string(operation, "validationScenarioRef");
        string(operation, "allocationRef");
        string(operation, "deploymentRef");
        string(operation, "baselineRef");
        string(operation, "releaseRef");
        string(operation, "changeRequestRef");
        string(operation, "statement");
        string(operation, "constraintExpression");
        string(operation, "constraintVariables");
        string(operation, "signature");
        string(operation, "language");
        string(operation, "functionName");
        string(operation, "outputType");
        string(operation, "initialState");
        string(operation, "fallbackState");
        stringList(operation, "inputParameters");
        stringList(operation, "outputStates");
        stringList(operation, "transitionRules");
        string(operation, "expected");
        string(operation, "result");
        integer(operation, "line");
        reference(operation, "entity", entity, true, 1);

        bool(result, "success");
        string(result, "diagnostic");
        stringList(result, "resultEntityRefs");
        stringList(result, "outputPaths");

        string(cppArtifact, "id");
        string(cppArtifact, "entrypointRef");
        string(cppArtifact, "language");
        string(cppArtifact, "functionName");
        string(cppArtifact, "outputType");
        string(cppArtifact, "initialState");
        reference(cppArtifact, "stateMachine", stateMachine, false, 1);
        string(cppArtifact, "fallbackState");
        stringList(cppArtifact, "inputParameters");
        stringList(cppArtifact, "outputStates");
        stringList(cppArtifact, "transitionRules");

        reference(stateMachine, "inputs", stateMachineInput, true);
        reference(stateMachine, "states", stateMachineState, true);
        reference(stateMachine, "transitions", stateMachineTransition, true);

        string(stateMachineInput, "name");
        string(stateMachineInput, "type");
        string(stateMachineState, "name");
        string(stateMachineTransition, "sourceState");
        string(stateMachineTransition, "targetState");
        string(stateMachineTransition, "guard");

        reference(workspace, "entities", entity, true);
        reference(workspace, "traces", trace, true);
        reference(workspace, "operations", operation, true);
        reference(workspace, "cppArtifacts", cppArtifact, true);
        reference(workspace, "result", result, true, 1);

        EPackage.Registry.INSTANCE.put(NS_URI, pkg);
        EPackage.Registry.INSTANCE.put("lifecycle", pkg);
        return pkg;
    }

    public static EClass classFor(EPackage pkg, String name) {
        for (var classifier : pkg.getEClassifiers()) {
            if (classifier instanceof EClass clazz
                && name.equals(clazz.getName())) {
                return clazz;
            }
        }
        return null;
    }

    private static EClass clazz(EPackage pkg, String name) {
        EClass clazz = EcoreFactory.eINSTANCE.createEClass();
        clazz.setName(name);
        pkg.getEClassifiers().add(clazz);
        return clazz;
    }

    private static EReference reference(
        EClass owner,
        String name,
        EClass type,
        boolean containment
    ) {
        EReference reference =
            EcoreFactory.eINSTANCE.createEReference();
        reference.setName(name);
        reference.setEType(type);
        reference.setContainment(containment);
        reference.setChangeable(true);
        reference.setUpperBound(-1);
        owner.getEStructuralFeatures().add(reference);
        return reference;
    }

    private static EReference reference(
        EClass owner,
        String name,
        EClass type,
        boolean containment,
        int upperBound
    ) {
        EReference reference =
            EcoreFactory.eINSTANCE.createEReference();
        reference.setName(name);
        reference.setEType(type);
        reference.setContainment(containment);
        reference.setChangeable(true);
        reference.setUpperBound(upperBound);
        owner.getEStructuralFeatures().add(reference);
        return reference;
    }

    private static EAttribute string(EClass owner, String name) {
        EAttribute attribute =
            EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEString());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute integer(EClass owner, String name) {
        EAttribute attribute =
            EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEInt());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute bool(EClass owner, String name) {
        EAttribute attribute =
            EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEBoolean());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute stringList(EClass owner, String name) {
        EAttribute attribute =
            EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEString());
        attribute.setUpperBound(-1);
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }
}
