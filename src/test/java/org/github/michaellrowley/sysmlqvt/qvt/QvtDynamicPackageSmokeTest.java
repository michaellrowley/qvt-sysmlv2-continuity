package org.github.michaellrowley.sysmlqvt.qvt;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EFactoryImpl;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.m2m.qvt.oml.BasicModelExtent;
import org.eclipse.m2m.qvt.oml.ExecutionContextImpl;
import org.eclipse.m2m.qvt.oml.ExecutionDiagnostic;
import org.eclipse.m2m.qvt.oml.ModelExtent;
import org.eclipse.m2m.qvt.oml.TransformationExecutor;
import org.junit.jupiter.api.Test;
import org.eclipse.emf.ecore.EObject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QvtDynamicPackageSmokeTest {
    private static final String NS = "urn:qvt:test";

    @Test
    void eclipseQvtExecutesDynamicEPackage() {
        EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
        pkg.setName("test");
        pkg.setNsPrefix("test");
        pkg.setNsURI(NS);
        pkg.setEFactoryInstance(new EFactoryImpl() {});
        EClass node = EcoreFactory.eINSTANCE.createEClass();
        node.setName("TestNode");
        EAttribute value = EcoreFactory.eINSTANCE.createEAttribute();
        value.setName("value");
        value.setEType(EcorePackage.eINSTANCE.getEString());
        value.setChangeable(true);
        node.getEStructuralFeatures().add(value);
        pkg.getEClassifiers().add(node);
        EPackage.Registry.INSTANCE.put(NS, pkg);

        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getPackageRegistry().put(NS, pkg);
        EObject object = pkg.getEFactoryInstance().create(node);
        assertNotNull(object);
        object.eSet(node.getEStructuralFeature("value"), "before");

        TransformationExecutor executor = new TransformationExecutor(
            URI.createFileURI(
                Path.of("qvt/QvtSmoke.qvto")
                    .toAbsolutePath().toString()
            ),
            EPackage.Registry.INSTANCE
        );
        Diagnostic load = executor.loadTransformation();
        assertTrue(load.getSeverity() < Diagnostic.ERROR, load.toString());

        ExecutionContextImpl context = new ExecutionContextImpl();
        ExecutionDiagnostic execution = executor.execute(
            context,
            new ModelExtent[]{
                new BasicModelExtent(
                    new ArrayList<EObject>(List.of(object))
                )
            }
        );
        assertEquals(Diagnostic.OK, execution.getSeverity(), execution.toString());
        assertEquals("qvt-ok",
            object.eGet(node.getEStructuralFeature("value")));
        executor.cleanup();
    }
}
