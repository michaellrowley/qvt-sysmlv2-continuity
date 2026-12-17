package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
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
        EClass request = clazz(pkg, "LifecycleRequest");
        EClass operation = clazz(pkg, "LifecycleOperation");
        EClass result = clazz(pkg, "LifecycleResult");
        EClass cppArtifact = clazz(pkg, "CppArtifact");
        EClass requirement = clazz(pkg, "Requirement");
        EClass stateMachine = clazz(pkg, "StateMachine");
        EClass stateMachineInput = clazz(pkg, "StateMachineInput");
        EClass stateMachineState = clazz(pkg, "StateMachineState");
        EClass stateMachineVariable = clazz(pkg, "StateMachineVariable");
        EClass stateMachineTransition =
            clazz(pkg, "StateMachineTransition");
        EClass stateMachineAssignment =
            clazz(pkg, "StateMachineAssignment");
        EEnum stateMachineValueType = enumeration(
            pkg,
            "StateMachineValueType",
            "Real",
            "Boolean"
        );

        requirement.getESuperTypes().add(entity);
        stateMachine.getESuperTypes().add(entity);
        operation.getESuperTypes().add(request);

        string(entity, "id");
        string(entity, "kind");
        string(entity, "activityId");
        reference(entity, "parentRef", entity, false, 1);
        string(entity, "name");
        string(entity, "status");
        integer(entity, "revision");
        string(entity, "createdAt");
        string(entity, "updatedAt");
        reference(entity, "concernRef", entity, false);
        reference(entity, "conopsRef", entity, false, 1);
        reference(entity, "sourcePortRef", entity, false, 1);
        reference(entity, "targetPortRef", entity, false, 1);
        reference(entity, "interfaceRef", entity, false, 1);
        reference(entity, "stakeholderNeedRefs", entity, false);
        reference(entity, "domainRef", entity, false, 1);
        reference(entity, "subsystemRefs", entity, false);
        reference(entity, "requirementRef", entity, false, 1);
        reference(entity, "requirementRefs", entity, false);
        reference(entity, "subjectRef", entity, false, 1);
        reference(entity, "baseTypeRef", entity, false, 1);
        reference(entity, "outputTypeRef", entity, false, 1);
        reference(entity, "behaviorRef", entity, false, 1);
        reference(entity, "cppImplementationRef", entity, false, 1);
        reference(entity, "buildTargetRef", entity, false, 1);
        reference(entity, "testSuiteRef", entity, false, 1);
        reference(entity, "testCaseRef", entity, false, 1);
        reference(entity, "verificationPlanRef", entity, false, 1);
        reference(entity, "verificationEvidenceRef", entity, false, 1);
        reference(entity, "validationScenarioRef", entity, false, 1);
        reference(entity, "allocationRef", entity, false, 1);
        reference(entity, "deploymentRef", entity, false, 1);
        reference(entity, "baselineRef", entity, false, 1);
        reference(entity, "releaseRef", entity, false, 1);
        reference(entity, "changeRequestRef", entity, false, 1);
        string(entity, "statement");
        string(entity, "constraintExpression");
        string(entity, "constraintVariables");
        string(entity, "language");
        string(entity, "baseType");
        string(entity, "expected");
        string(entity, "result");
        string(entity, "evidence");

        string(trace, "id");
        string(trace, "kind");
        reference(trace, "sourceRef", entity, false, 1);
        reference(trace, "targetRef", entity, false, 1);
        string(trace, "status");

        string(request, "operator");
        string(request, "kind");
        string(request, "id");
        reference(request, "parentRef", entity, false, 1);
        string(request, "name");
        reference(request, "concernRef", entity, false);
        bool(request, "clearConcerns");
        bool(request, "clearRequirements");
        reference(request, "conopsRef", entity, false, 1);
        reference(request, "sourcePortRef", entity, false, 1);
        reference(request, "targetPortRef", entity, false, 1);
        reference(request, "interfaceRef", entity, false, 1);
        reference(request, "stakeholderNeedRefs", entity, false);
        reference(request, "domainRef", entity, false, 1);
        reference(request, "subsystemRef", entity, false, 1);
        reference(request, "requirementRef", entity, false, 1);
        reference(request, "requirementRefs", entity, false);
        reference(request, "subjectRef", entity, false, 1);
        reference(request, "baseTypeRef", entity, false, 1);
        reference(request, "outputTypeRef", entity, false, 1);
        reference(request, "behaviorRef", entity, false, 1);
        reference(request, "cppImplementationRef", entity, false, 1);
        reference(request, "buildTargetRef", entity, false, 1);
        reference(request, "testSuiteRef", entity, false, 1);
        reference(request, "testCaseRef", entity, false, 1);
        reference(request, "verificationPlanRef", entity, false, 1);
        reference(request, "verificationEvidenceRef", entity, false, 1);
        reference(request, "validationScenarioRef", entity, false, 1);
        reference(request, "allocationRef", entity, false, 1);
        reference(request, "deploymentRef", entity, false, 1);
        reference(request, "baselineRef", entity, false, 1);
        reference(request, "releaseRef", entity, false, 1);
        reference(request, "changeRequestRef", entity, false, 1);
        string(request, "statement");
        string(request, "constraintExpression");
        string(request, "constraintVariables");
        string(request, "language");
        string(request, "baseType");
        string(request, "expected");
        string(request, "result");
        string(request, "evidence");
        integer(request, "line");
        reference(request, "entity", entity, true, 1);

        bool(result, "success");
        string(result, "diagnostic");
        reference(result, "resultEntityRefs", entity, false);
        stringList(result, "outputPaths");

        string(cppArtifact, "id");
        string(cppArtifact, "language");
        reference(cppArtifact, "stateMachine", stateMachine, false, 1);

        reference(stateMachine, "entrypointState", stateMachineState, false, 1);
        reference(stateMachine, "fallbackState", stateMachineState, false, 1);
        reference(stateMachine, "inputs", stateMachineInput, true);
        reference(stateMachine, "variables", stateMachineVariable, true);
        reference(stateMachine, "states", stateMachineState, true);
        reference(stateMachine, "transitions", stateMachineTransition, true);

        string(stateMachineInput, "name");
        string(stateMachineInput, "type");
        string(stateMachineState, "name");
        requiredString(stateMachineVariable, "name");
        enumerationAttribute(
            stateMachineVariable,
            "type",
            stateMachineValueType
        );
        requiredString(stateMachineVariable, "initialValue");
        reference(stateMachineTransition, "sourceState", stateMachineState, false, 1);
        reference(stateMachineTransition, "targetState", stateMachineState, false, 1);
        string(stateMachineTransition, "guard");
        reference(
            stateMachineTransition,
            "assignments",
            stateMachineAssignment,
            true
        );
        reference(
            stateMachineAssignment,
            "variableRef",
            stateMachineVariable,
            false,
            1
        );
        requiredString(stateMachineAssignment, "value");

        reference(workspace, "entities", entity, true);
        reference(workspace, "traces", trace, true);
        reference(workspace, "operations", request, true);
        reference(workspace, "cppArtifacts", cppArtifact, true);
        reference(workspace, "result", result, true, 1);

        EClass scenario = clazz(pkg, "ExecutableScenario");
        EClass step = clazz(pkg, "ScenarioStep");
        EClass input = clazz(pkg, "ScenarioInput");
        EClass assertion = clazz(pkg, "ScenarioAssertion");
        EClass endpoint = clazz(pkg, "RequestEndpoint");
        EClass domainConopsLink = clazz(pkg, "DomainConopsLink");
        string(scenario, "id");
        string(scenario, "name");
        string(scenario, "machineId");
        reference(scenario, "steps", step, true);
        string(step, "id");
        string(step, "fixture");
        reference(step, "inputs", input, true);
        reference(step, "assertions", assertion, true);
        string(input, "input");
        string(input, "value");
        string(assertion, "id");
        string(assertion, "check");
        string(assertion, "value");
        string(assertion, "requirementId");
        string(endpoint, "id");
        string(endpoint, "name");
        string(endpoint, "subsystemId");
        string(endpoint, "requestType");
        string(endpoint, "replyType");
        string(domainConopsLink, "domainId");
        string(domainConopsLink, "conopsId");
        reference(workspace, "scenarios", scenario, true);
        reference(workspace, "requestEndpoints", endpoint, true);
        reference(workspace, "domainConopsLinks", domainConopsLink, true);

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

    private static EEnum enumeration(
        EPackage pkg,
        String name,
        String... values
    ) {
        EEnum enumeration = EcoreFactory.eINSTANCE.createEEnum();
        enumeration.setName(name);
        for (int index = 0; index < values.length; index++) {
            var literal = EcoreFactory.eINSTANCE.createEEnumLiteral();
            literal.setName(values[index]);
            literal.setLiteral(values[index]);
            literal.setValue(index);
            enumeration.getELiterals().add(literal);
        }
        pkg.getEClassifiers().add(enumeration);
        return enumeration;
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

    private static EAttribute requiredString(EClass owner, String name) {
        EAttribute attribute = string(owner, name);
        attribute.setLowerBound(1);
        return attribute;
    }

    private static EAttribute enumerationAttribute(
        EClass owner,
        String name,
        EEnum type
    ) {
        EAttribute attribute =
            EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(type);
        attribute.setChangeable(true);
        attribute.setLowerBound(1);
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
