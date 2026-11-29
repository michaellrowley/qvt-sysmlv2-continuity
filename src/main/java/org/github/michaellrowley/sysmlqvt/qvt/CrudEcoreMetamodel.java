package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EFactoryImpl;

public final class CrudEcoreMetamodel {
    public static final String CRUD_NS = "urn:qvt:crud";

    private CrudEcoreMetamodel() {
    }

    public static EPackage crudPackage() {
        EPackage existing = EPackage.Registry.INSTANCE.getEPackage(CRUD_NS);
        if (existing != null) {
            return existing;
        }

        EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
        pkg.setName("crud");
        pkg.setNsPrefix("crud");
        pkg.setNsURI(CRUD_NS);
        pkg.setEFactoryInstance(new EFactoryImpl() {});

        EClass entity = class_(pkg, "CrudEntity");
        string(entity, "id");
        string(entity, "kind");
        string(entity, "activityId");
        string(entity, "parentId");
        string(entity, "name");
        string(entity, "status");
        integer(entity, "revision");
        string(entity, "createdAt");
        string(entity, "updatedAt");
        string(entity, "ref");
        javaObject(entity, "properties");
        stringList(entity, "prerequisiteRefs");

        EClass trace = class_(pkg, "CrudTrace");
        string(trace, "id");
        string(trace, "kind");
        string(trace, "sourceRef");
        string(trace, "targetRef");
        string(trace, "status");

        EClass request = class_(pkg, "CrudRequest");
        string(request, "operator");
        string(request, "activityId");
        string(request, "kind");
        string(request, "id");
        string(request, "parentId");
        string(request, "name");
        bool(request, "includeDeleted");
        javaObject(request, "properties");
        stringList(request, "prerequisiteRefs");
        bool(request, "success");
        string(request, "diagnostic");
        string(request, "resultEntityId");
        integer(request, "resultRevision");
        string(request, "resultStatus");
        stringList(request, "resultEntityIds");
        stringList(request, "resultTraceRefs");

        EClass workspace = class_(pkg, "CrudWorkspace");
        EReference entities = reference(
            workspace,
            "entities",
            entity,
            true,
            true
        );
        entities.setUpperBound(-1);
        EReference traces = reference(
            workspace,
            "traces",
            trace,
            true,
            true
        );
        traces.setUpperBound(-1);
        EReference crudRequest = reference(
            workspace,
            "request",
            request,
            true,
            false
        );

        EPackage.Registry.INSTANCE.put(CRUD_NS, pkg);
        EPackage.Registry.INSTANCE.put("crud", pkg);
        EPackage.Registry.INSTANCE.put("CRUD", pkg);
        return pkg;
    }

    public static EClass classFor(EPackage pkg, String name) {
        for (EClass clazz : pkg.getEClassifiers().stream()
            .filter(EClass.class::isInstance)
            .map(EClass.class::cast)
            .toList()) {
            if (name.equals(clazz.getName())) {
                return clazz;
            }
        }
        return null;
    }

    private static EClass class_(EPackage pkg, String name) {
        EClass clazz = EcoreFactory.eINSTANCE.createEClass();
        clazz.setName(name);
        pkg.getEClassifiers().add(clazz);
        return clazz;
    }

    private static EReference reference(
        EClass owner,
        String name,
        EClass type,
        boolean containment,
        boolean many
    ) {
        EReference reference = EcoreFactory.eINSTANCE.createEReference();
        reference.setName(name);
        reference.setEType(type);
        reference.setContainment(containment);
        reference.setChangeable(true);
        reference.setLowerBound(0);
        reference.setUpperBound(many ? -1 : 1);
        owner.getEStructuralFeatures().add(reference);
        return reference;
    }

    private static EAttribute string(EClass owner, String name) {
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEString());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute integer(EClass owner, String name) {
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEInt());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute bool(EClass owner, String name) {
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEBoolean());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute stringList(EClass owner, String name) {
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEString());
        attribute.setUpperBound(-1);
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }

    private static EAttribute javaObject(EClass owner, String name) {
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(name);
        attribute.setEType(EcorePackage.eINSTANCE.getEJavaObject());
        attribute.setChangeable(true);
        owner.getEStructuralFeatures().add(attribute);
        return attribute;
    }
}
