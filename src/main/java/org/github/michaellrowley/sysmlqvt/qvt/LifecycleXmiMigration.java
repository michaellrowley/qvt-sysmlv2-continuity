package org.github.michaellrowley.sysmlqvt.qvt;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class LifecycleXmiMigration {
    private static final String XSI_NAMESPACE =
        "http://www.w3.org/2001/XMLSchema-instance";
    private static final Pattern TRANSITION_RULE =
        Pattern.compile("^(.+?)\\s*->\\s*(.+?)\\s+when\\s+(.+)$");
    private static final Map<String, String> LEGACY_OPERATION_REFERENCES =
        Map.ofEntries(
            Map.entry("parentId", "parentRef"),
            Map.entry("concernId", "concernRef"),
            Map.entry("conopsId", "conopsRef"),
            Map.entry("stakeholderNeedIds", "stakeholderNeedRefs"),
            Map.entry("domainId", "domainRef"),
            Map.entry("subsystemId", "subsystemRef"),
            Map.entry("requirementId", "requirementRef"),
            Map.entry("behaviorId", "behaviorRef"),
            Map.entry("cppImplementationId", "cppImplementationRef"),
            Map.entry("buildTargetId", "buildTargetRef"),
            Map.entry("testSuiteId", "testSuiteRef"),
            Map.entry("testCaseId", "testCaseRef"),
            Map.entry("verificationPlanId", "verificationPlanRef"),
            Map.entry("verificationEvidenceId", "verificationEvidenceRef"),
            Map.entry("validationScenarioId", "validationScenarioRef"),
            Map.entry("allocationId", "allocationRef"),
            Map.entry("deploymentId", "deploymentRef"),
            Map.entry("baselineId", "baselineRef"),
            Map.entry("releaseId", "releaseRef"),
            Map.entry("changeRequestId", "changeRequestRef")
        );

    private LifecycleXmiMigration() {
    }

    static byte[] migrate(byte[] xmi) {
        Document document = parse(xmi);
        Element root = document.getDocumentElement();
        migrateLegacyEntrypoints(root);
        Map<String, String> entityUris = entityUris(root);
        Map<String, String> stateMachineUris =
            stateMachineUris(root, entityUris);

        for (Element element : elements(root)) {
            if (isStateMachine(element)) {
                migrateStateMachine(element, root, document);
            }
        }

        for (Element element : elements(root)) {
            String name = localName(element);
            if ("entities".equals(name) && element.hasAttribute("parentId")) {
                element.setAttribute(
                    "parentRef",
                    entityUri(element.getAttribute("parentId"), entityUris)
                );
                element.removeAttribute("parentId");
            } else if ("operations".equals(name)) {
                migrateLegacyOperationReferences(
                    element,
                    entityUris,
                    document
                );
            }

            convertReferenceAttributes(element, entityUris);
            convertReferenceChildren(element, entityUris, document);

            if ("cppArtifacts".equals(name)) {
                migrateCppArtifact(element, stateMachineUris);
            }
        }

        return serialize(document);
    }

    private static void migrateLegacyEntrypoints(Element root) {
        List<Element> entities = children(root, "entities");

        Map<String, Element> machinesByEntrypoint = new LinkedHashMap<>();
        for (Element entity : entities) {
            if (!isStateMachine(entity)) {
                continue;
            }
            String oldEntrypoint = featureValue(entity, "entrypointRef");
            Element entrypoint = referencedEntity(
                oldEntrypoint,
                entities,
                root
            );
            if (entrypoint != null
                && "ENTRYPOINT".equals(entrypoint.getAttribute("kind"))) {
                String entrypointId = entrypoint.getAttribute("id").trim();
                String behavior = featureValue(entrypoint, "behaviorRef");
                if (!behavior.isEmpty()
                    && featureValue(entity, "behaviorRef").isEmpty()) {
                    entity.setAttribute("behaviorRef", behavior);
                }
                if (!entrypointId.isEmpty()) {
                    Element previous = machinesByEntrypoint.putIfAbsent(
                        entrypointId,
                        entity
                    );
                    if (previous != null) {
                        throw new IllegalStateException(
                            "Multiple state machines use legacy entrypoint "
                                + entrypointId
                        );
                    }
                }
            }
            removeFeature(entity, "entrypointRef");
        }

        for (Element entity : entities) {
            if ("ENTRYPOINT".equals(entity.getAttribute("kind"))) {
                continue;
            }
            String oldEntrypoint = featureValue(entity, "entrypointRef");
            Element entrypoint = referencedEntity(
                oldEntrypoint,
                entities,
                root
            );
            if (entrypoint != null) {
                Element machine = machinesByEntrypoint.get(
                    entrypoint.getAttribute("id").trim()
                );
                String kind = entity.getAttribute("kind");
                if (machine != null
                    && ("TEST_CASE".equals(kind)
                        || "TEST_SUITE".equals(kind))) {
                    entity.setAttribute(
                        "cppImplementationRef",
                        machine.getAttribute("id")
                    );
                }
            }
            removeFeature(entity, "entrypointRef");
        }

        List<Element> operations = children(root, "operations");
        for (Element operation : operations) {
            if ("ENTRYPOINT".equals(operation.getAttribute("kind"))) {
                root.removeChild(operation);
                continue;
            }
            String oldEntrypoint = featureValue(operation, "entrypointRef");
            if (oldEntrypoint.isEmpty()) {
                oldEntrypoint = operation.getAttribute("entrypointId").trim();
            }
            Element entrypoint = referencedEntity(
                oldEntrypoint,
                entities,
                root
            );
            if (entrypoint != null) {
                Element machine = machinesByEntrypoint.get(
                    entrypoint.getAttribute("id").trim()
                );
                if (machine != null) {
                    operation.setAttribute(
                        "cppImplementationRef",
                        machine.getAttribute("id")
                    );
                }
            }
            removeFeature(operation, "entrypointRef");
            operation.removeAttribute("entrypointId");
            removeFeature(operation, "signature");
            operation.removeAttribute("functionName");
            operation.removeAttribute("outputType");
        }

        for (Element entity : entities) {
            removeFeature(entity, "signature");
            entity.removeAttribute("functionName");
            entity.removeAttribute("outputType");
            if ("ENTRYPOINT".equals(entity.getAttribute("kind"))) {
                entity.setAttribute("status", "deleted");
            }
        }
        for (Element artifact : children(root, "cppArtifacts")) {
            removeFeature(artifact, "entrypointRef");
            artifact.removeAttribute("functionName");
            artifact.removeAttribute("outputType");
        }
    }

    private static String featureValue(Element owner, String feature) {
        String attribute = owner.getAttribute(feature).trim();
        if (!attribute.isEmpty()) {
            return attribute;
        }
        List<Element> values = children(owner, feature);
        if (values.isEmpty()) {
            return "";
        }
        String href = values.get(0).getAttribute("href").trim();
        return href.isEmpty() ? values.get(0).getTextContent().trim() : href;
    }

    private static void removeFeature(Element owner, String feature) {
        owner.removeAttribute(feature);
        for (Element child : children(owner, feature)) {
            owner.removeChild(child);
        }
    }

    private static Element referencedEntity(
        String reference,
        List<Element> entities,
        Element root
    ) {
        String value = reference == null ? "" : reference.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        for (Element entity : entities) {
            if (value.equals(entity.getAttribute("id").trim())
                || value.equals(xmiPath(entity, root))) {
                return entity;
            }
        }
        return null;
    }

    private static void migrateLegacyOperationReferences(
        Element operation,
        Map<String, String> entityUris,
        Document document
    ) {
        for (Map.Entry<String, String> entry
            : LEGACY_OPERATION_REFERENCES.entrySet()) {
            String legacyFeature = entry.getKey();
            String referenceFeature = entry.getValue();
            if (operation.hasAttribute(legacyFeature)) {
                String value = operation.getAttribute(legacyFeature).trim();
                operation.removeAttribute(legacyFeature);
                if (!value.isEmpty()) {
                    if (referenceFeature.endsWith("Refs")) {
                        appendReferences(
                            operation,
                            referenceFeature,
                            value,
                            entityUris,
                            document
                        );
                    } else {
                        operation.setAttribute(
                            referenceFeature,
                            entityUri(value, entityUris)
                        );
                    }
                }
            }

            for (Element legacyChild : children(operation, legacyFeature)) {
                String value = legacyChild.getAttribute("href").trim();
                if (value.isEmpty()) {
                    value = legacyChild.getTextContent().trim();
                }
                operation.removeChild(legacyChild);
                if (!value.isEmpty()) {
                    if (referenceFeature.endsWith("Refs")) {
                        appendReferences(
                            operation,
                            referenceFeature,
                            value,
                            entityUris,
                            document
                        );
                    } else {
                        operation.setAttribute(
                            referenceFeature,
                            entityUri(value, entityUris)
                        );
                    }
                }
            }
        }
    }

    private static void appendReferences(
        Element owner,
        String featureName,
        String values,
        Map<String, String> entityUris,
        Document document
    ) {
        for (String value : values.split("[,\\s]+")) {
            if (value.isBlank()) {
                continue;
            }
            Element reference = document.createElement(featureName);
            reference.setAttribute(
                "href",
                xmiHref(entityUri(value, entityUris))
            );
            owner.appendChild(reference);
        }
    }

    private static Document parse(byte[] xmi) {
        try {
            DocumentBuilderFactory factory =
                DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature(
                "http://apache.org/xml/features/disallow-doctype-decl",
                true
            );
            factory.setFeature(
                "http://xml.org/sax/features/external-general-entities",
                false
            );
            factory.setFeature(
                "http://xml.org/sax/features/external-parameter-entities",
                false
            );
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(
                new ByteArrayInputStream(xmi)
            );
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new IllegalStateException(
                "Unable to parse lifecycle XMI for reference migration",
                e
            );
        }
    }

    private static byte[] serialize(Document document) {
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(
                XMLConstants.ACCESS_EXTERNAL_DTD,
                ""
            );
            factory.setAttribute(
                XMLConstants.ACCESS_EXTERNAL_STYLESHEET,
                ""
            );
            var transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(
                OutputKeys.OMIT_XML_DECLARATION,
                "no"
            );
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            transformer.transform(
                new DOMSource(document),
                new StreamResult(output)
            );
            return output.toByteArray();
        } catch (TransformerException | IllegalArgumentException e) {
            throw new IllegalStateException(
                "Unable to serialize migrated lifecycle XMI",
                e
            );
        }
    }

    private static Map<String, String> entityUris(Element root) {
        Map<String, Element> currentEntities = new LinkedHashMap<>();
        for (Element entity : children(root, "entities")) {
            String id = entity.getAttribute("id").trim();
            if (id.isEmpty() || !isCurrent(entity.getAttribute("status"))) {
                continue;
            }
            Element previous = currentEntities.putIfAbsent(id, entity);
            if (previous != null) {
                throw new IllegalStateException(
                    "Multiple current lifecycle elements share id " + id
                );
            }
        }

        Map<String, String> uris = new LinkedHashMap<>();
        for (Map.Entry<String, Element> entry : currentEntities.entrySet()) {
            uris.put(entry.getKey(), xmiPath(entry.getValue(), root));
        }
        return uris;
    }

    private static Map<String, String> stateMachineUris(
        Element root,
        Map<String, String> entityUris
    ) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Element entity : children(root, "entities")) {
            if (isStateMachine(entity)) {
                String id = entity.getAttribute("id").trim();
                if (!id.isEmpty() && entityUris.containsKey(id)) {
                    result.put(id, entityUris.get(id));
                }
            }
        }
        return result;
    }

    private static void migrateStateMachine(
        Element machine,
        Element root,
        Document document
    ) {
        if (!machine.hasAttribute("entrypointState")
            && machine.hasAttribute("initialState")) {
            machine.setAttribute(
                "entrypointState",
                machine.getAttribute("initialState")
            );
            machine.removeAttribute("initialState");
        }
        List<Element> legacyInputs = children(machine, "inputParameters");
        List<Element> legacyOutputs = children(machine, "outputStates");
        List<Element> legacyRules = children(machine, "transitionRules");
        List<TransitionRule> parsedRules = legacyRules.stream()
            .map(rule -> parseTransitionRule(rule.getTextContent()))
            .toList();

        LinkedHashSet<String> stateNames = new LinkedHashSet<>();
        for (Element state : children(machine, "states")) {
            addName(stateNames, state.getAttribute("name"));
        }
        for (Element output : legacyOutputs) {
            addName(stateNames, output.getTextContent());
        }
        addName(stateNames, machine.getAttribute("entrypointState"));
        addName(stateNames, machine.getAttribute("fallbackState"));
        for (Element transition : children(machine, "transitions")) {
            addName(stateNames, transition.getAttribute("sourceState"));
            addName(stateNames, transition.getAttribute("targetState"));
        }
        for (TransitionRule rule : parsedRules) {
            addName(stateNames, rule.source());
            addName(stateNames, rule.target());
        }

        Map<String, Element> statesByName = new LinkedHashMap<>();
        for (Element state : children(machine, "states")) {
            String name = state.getAttribute("name").trim();
            if (name.isEmpty()) {
                continue;
            }
            Element previous = statesByName.putIfAbsent(name, state);
            if (previous != null) {
                throw new IllegalStateException(
                    "State machine contains duplicate state name " + name
                );
            }
        }
        for (String name : stateNames) {
            if (statesByName.containsKey(name)) {
                continue;
            }
            Element state = document.createElement("states");
            state.setAttribute("name", name);
            insertBeforeTransitions(machine, state);
            statesByName.put(name, state);
        }

        if (children(machine, "inputs").isEmpty()) {
            for (Element legacyInput : legacyInputs) {
                String declaration = legacyInput.getTextContent().trim();
                int separator = declaration.indexOf(':');
                if (separator <= 0 || separator == declaration.length() - 1) {
                    throw new IllegalStateException(
                        "Invalid legacy state-machine input " + declaration
                    );
                }
                Element input = document.createElement("inputs");
                input.setAttribute(
                    "name",
                    declaration.substring(0, separator).trim()
                );
                input.setAttribute(
                    "type",
                    declaration.substring(separator + 1).trim()
                );
                insertBeforeStates(machine, input);
            }
        }

        List<Element> transitions = children(machine, "transitions");
        if (transitions.isEmpty()) {
            for (TransitionRule rule : parsedRules) {
                Element transition = document.createElement("transitions");
                transition.setAttribute(
                    "sourceState",
                    stateUri(rule.source(), statesByName, root)
                );
                transition.setAttribute(
                    "targetState",
                    stateUri(rule.target(), statesByName, root)
                );
                transition.setAttribute("guard", rule.guard());
                machine.appendChild(transition);
            }
            transitions = children(machine, "transitions");
        }
        for (Element transition : transitions) {
            convertStateReference(
                transition,
                "sourceState",
                statesByName,
                root
            );
            convertStateReference(
                transition,
                "targetState",
                statesByName,
                root
            );
        }
        convertStateReference(machine, "entrypointState", statesByName, root);
        convertStateReference(machine, "fallbackState", statesByName, root);

        for (Element oldFeature : concat(legacyInputs, legacyOutputs, legacyRules)) {
            machine.removeChild(oldFeature);
        }
    }

    private static void migrateCppArtifact(
        Element artifact,
        Map<String, String> stateMachineUris
    ) {
        String machine = artifact.getAttribute("stateMachine").trim();
        if (machine.isEmpty()) {
            String id = artifact.getAttribute("id").trim();
            machine = stateMachineUris.get(id);
            if (machine != null) {
                artifact.setAttribute("stateMachine", machine);
            }
        } else {
            artifact.setAttribute(
                "stateMachine",
                entityUri(machine, stateMachineUris)
            );
        }

        for (String legacyAttribute : List.of(
            "entrypointRef",
            "functionName",
            "outputType",
            "initialState",
            "inputParameters",
            "outputStates",
            "transitionRules"
        )) {
            artifact.removeAttribute(legacyAttribute);
        }
        for (Element child : concat(
            children(artifact, "inputParameters"),
            children(artifact, "outputStates"),
            children(artifact, "transitionRules")
        )) {
            artifact.removeChild(child);
        }
    }

    private static void convertReferenceAttributes(
        Element element,
        Map<String, String> entityUris
    ) {
        List<String> attributes = new ArrayList<>();
        for (int index = 0; index < element.getAttributes().getLength(); index++) {
            Node attribute = element.getAttributes().item(index);
            String name = localName(attribute);
            if (isReferenceFeature(name)) {
                attributes.add(name);
            }
        }
        for (String name : attributes) {
            String value = element.getAttribute(name).trim();
            if (value.isEmpty()) {
                continue;
            }
            if (name.endsWith("Refs") || "concernRef".equals(name)) {
                String converted = Arrays.stream(value.split("\\s+"))
                    .map(reference -> entityUri(reference, entityUris))
                    .reduce((left, right) -> left + " " + right)
                    .orElse("");
                element.setAttribute(name, converted);
            } else {
                element.setAttribute(name, entityUri(value, entityUris));
            }
        }
    }

    private static void convertReferenceChildren(
        Element parent,
        Map<String, String> entityUris,
        Document document
    ) {
        List<Element> children = childElements(parent);
        for (Element child : children) {
            if (!isReferenceFeature(localName(child))) {
                continue;
            }
            String value = child.getAttribute("href").trim();
            if (value.isEmpty()) {
                value = child.getTextContent().trim();
            }
            if (value.isEmpty()) {
                parent.removeChild(child);
                continue;
            }
            List<String> references = Arrays.asList(value.split("\\s+"));
            child.setTextContent("");
            child.setAttribute(
                "href",
                xmiHref(entityUri(references.get(0), entityUris))
            );
            for (int index = 1; index < references.size(); index++) {
                Element additional = (Element) child.cloneNode(false);
                additional.setAttribute(
                    "href",
                    xmiHref(entityUri(references.get(index), entityUris))
                );
                parent.appendChild(additional);
            }
        }
    }

    private static void convertStateReference(
        Element owner,
        String feature,
        Map<String, Element> statesByName,
        Element root
    ) {
        if (!owner.hasAttribute(feature)) {
            return;
        }
        String value = owner.getAttribute(feature).trim();
        if (value.isEmpty() || isUriReference(value)) {
            return;
        }
        Element state = statesByName.get(value);
        if (state == null) {
            throw new IllegalStateException(
                "Legacy state reference points to unknown state " + value
            );
        }
        owner.setAttribute(feature, xmiPath(state, root));
    }

    private static String stateUri(
        String name,
        Map<String, Element> statesByName,
        Element root
    ) {
        Element state = statesByName.get(name);
        if (state == null) {
            throw new IllegalStateException(
                "Legacy transition points to unknown state " + name
            );
        }
        return xmiPath(state, root);
    }

    private static TransitionRule parseTransitionRule(String value) {
        Matcher matcher = TRANSITION_RULE.matcher(value.trim());
        if (!matcher.matches()) {
            throw new IllegalStateException(
                "Invalid legacy state-machine transition " + value
            );
        }
        return new TransitionRule(
            matcher.group(1).trim(),
            matcher.group(2).trim(),
            matcher.group(3).trim()
        );
    }

    private static void addName(Set<String> names, String value) {
        String name = value == null ? "" : value.trim();
        if (!name.isEmpty() && !isUriReference(name)) {
            names.add(name);
        }
    }

    private static void insertBeforeStates(Element machine, Element input) {
        Element firstState = firstChild(machine, "states");
        if (firstState == null) {
            machine.appendChild(input);
        } else {
            machine.insertBefore(input, firstState);
        }
    }

    private static void insertBeforeTransitions(
        Element machine,
        Element state
    ) {
        Element firstTransition = firstChild(machine, "transitions");
        if (firstTransition == null) {
            machine.appendChild(state);
        } else {
            machine.insertBefore(state, firstTransition);
        }
    }

    private static boolean isCurrent(String status) {
        return !"deleted".equalsIgnoreCase(status)
            && !"superseded".equalsIgnoreCase(status);
    }

    private static String entityUri(
        String reference,
        Map<String, String> entityUris
    ) {
        String value = reference.trim();
        String uri = entityUris.get(value);
        if (uri != null) {
            return uri;
        }
        if (isUriReference(value)) {
            return value;
        }
        throw new IllegalStateException(
            "Legacy lifecycle reference points to unknown or inactive id "
                + value
        );
    }

    private static boolean isUriReference(String value) {
        return value.startsWith("/")
            || value.startsWith("#")
            || value.contains("://");
    }

    private static String xmiHref(String uri) {
        return uri.startsWith("/") ? "#" + uri : uri;
    }

    private static boolean isReferenceFeature(String name) {
        return name.endsWith("Ref") || name.endsWith("Refs");
    }

    private static boolean isStateMachine(Element element) {
        return "StateMachine".equals(typeName(element));
    }

    private static String typeName(Element element) {
        String type = element.getAttributeNS(XSI_NAMESPACE, "type");
        if (type.isEmpty()) {
            return localName(element);
        }
        int separator = Math.max(
            type.lastIndexOf(':'),
            Math.max(type.lastIndexOf('/'), type.lastIndexOf('#'))
        );
        return type.substring(separator + 1);
    }

    private static String xmiPath(Element element, Element root) {
        List<String> segments = new ArrayList<>();
        Node current = element;
        while (current != root) {
            Node parent = current.getParentNode();
            if (!(parent instanceof Element parentElement)) {
                throw new IllegalStateException(
                    "Lifecycle element is not contained in its workspace"
                );
            }
            String name = localName(current);
            List<Element> siblings = children(parentElement, name);
            int index = siblings.indexOf(current);
            if (index < 0) {
                throw new IllegalStateException(
                    "Unable to locate lifecycle element in its containment"
                );
            }
            segments.add(
                "@" + name + (siblings.size() > 1 ? "." + index : "")
            );
            current = parent;
        }
        Collections.reverse(segments);
        return "//" + String.join("/", segments);
    }

    private static List<Element> elements(Element root) {
        List<Element> result = new ArrayList<>();
        result.add(root);
        for (Element child : childElements(root)) {
            result.addAll(elements(child));
        }
        return result;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Element child : childElements(parent)) {
            if (name.equals(localName(child))) {
                result.add(child);
            }
        }
        return result;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> result = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element element) {
                result.add(element);
            }
        }
        return result;
    }

    private static Element firstChild(Element parent, String name) {
        for (Element child : childElements(parent)) {
            if (name.equals(localName(child))) {
                return child;
            }
        }
        return null;
    }

    @SafeVarargs
    private static List<Element> concat(List<Element>... lists) {
        List<Element> result = new ArrayList<>();
        for (List<Element> list : lists) {
            result.addAll(list);
        }
        return result;
    }

    private static String localName(Node node) {
        String name = node.getLocalName();
        return name == null ? node.getNodeName() : name;
    }

    private record TransitionRule(
        String source,
        String target,
        String guard
    ) {
    }
}
