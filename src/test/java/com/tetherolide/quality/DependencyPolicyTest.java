package com.tetherolide.quality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Guards the dependency and build-toolchain policy declared in pom.xml. */
public class DependencyPolicyTest {

    private static final String[] PROHIBITED = {
        "spring", "hibernate", "guava", "netty", "reactor", "lombok",
        "electron", "qt", "swt"
    };

    private static Document pom;
    private static Map<String, String> properties;

    @BeforeAll
    public static void loadPom() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        DocumentBuilder builder = factory.newDocumentBuilder();
        pom = builder.parse(Paths.get("pom.xml").toFile());
        properties = new HashMap<String, String>();
        Element project = pom.getDocumentElement();
        Element propertiesElement = getDirectChild(project, "properties");
        Assertions.assertNotNull(propertiesElement, "pom.xml has no project-level <properties>");
        NodeList children = propertiesElement.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node node = children.item(index);
            if (node.getNodeType() == Node.ELEMENT_NODE) {
                Element element = (Element) node;
                properties.put(element.getTagName(), element.getTextContent().trim());
            }
        }
    }

    @Test
    public void compilesForJavaSeventeen() {
        Assertions.assertEquals("17", properties.get("maven.compiler.release"),
            "The shared source target must stay at Java 17");
    }

    @Test
    public void runtimeDependenciesAreExactlyPinned() {
        Assertions.assertEquals("21.0.13.1", properties.get("javafx.version"),
            "JavaFX must be pinned to an exact release");
        Assertions.assertEquals("2.5.252", properties.get("h2.version"),
            "H2 must be pinned to an exact release");
    }

    @Test
    public void noDependencyUsesASnapshotVersion() {
        ArrayList<String> offenders = new ArrayList<String>();
        NodeList dependencies = pom.getElementsByTagName("dependency");
        for (int index = 0; index < dependencies.getLength(); index++) {
            Element dependency = (Element) dependencies.item(index);
            Element version = getDirectChild(dependency, "version");
            if (version == null) {
                continue;
            }
            String resolved = resolve(version.getTextContent().trim());
            if (resolved.toUpperCase(Locale.ROOT).contains("SNAPSHOT")) {
                offenders.add(coordinate(dependency) + " -> " + resolved);
            }
        }
        Assertions.assertTrue(offenders.isEmpty(),
            "Snapshot dependency versions are not allowed:\n" + join(offenders));
    }

    @Test
    public void noProhibitedFrameworkIsDeclared() {
        ArrayList<String> offenders = new ArrayList<String>();
        NodeList dependencies = pom.getElementsByTagName("dependency");
        for (int index = 0; index < dependencies.getLength(); index++) {
            Element dependency = (Element) dependencies.item(index);
            String coordinate = coordinate(dependency).toLowerCase(Locale.ROOT);
            for (int token = 0; token < PROHIBITED.length; token++) {
                if (coordinate.contains(PROHIBITED[token])) {
                    offenders.add(coordinate + " matches prohibited '" + PROHIBITED[token] + "'");
                }
            }
        }
        Assertions.assertTrue(offenders.isEmpty(),
            "Prohibited frameworks are declared:\n" + join(offenders));
    }

    @Test
    public void dependabotReviewsMavenAndActions() throws IOException {
        Path dependabot = Paths.get(".github", "dependabot.yml");
        Assertions.assertTrue(Files.isRegularFile(dependabot),
            "README requires .github/dependabot.yml for weekly update review");
        String text = new String(Files.readAllBytes(dependabot), java.nio.charset.StandardCharsets.UTF_8);
        Assertions.assertTrue(text.contains("package-ecosystem: maven"),
            "dependabot.yml must review Maven updates");
        Assertions.assertTrue(text.contains("package-ecosystem: github-actions"),
            "dependabot.yml must review GitHub Actions updates");
    }

    private static Element getDirectChild(Element parent, String name) {
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node node = children.item(index);
            if (node.getNodeType() == Node.ELEMENT_NODE && name.equals(node.getNodeName())) {
                return (Element) node;
            }
        }
        return null;
    }

    private static String coordinate(Element dependency) {
        String groupId = text(dependency, "groupId");
        String artifactId = text(dependency, "artifactId");
        return groupId + ":" + artifactId;
    }

    private static String text(Element parent, String name) {
        Element child = getDirectChild(parent, name);
        if (child == null) {
            return "";
        }
        return child.getTextContent().trim();
    }

    private static String resolve(String value) {
        String result = value;
        int guard = 0;
        while (result.contains("${") && guard < 10) {
            int start = result.indexOf("${");
            int end = result.indexOf('}', start);
            if (end < 0) {
                break;
            }
            String name = result.substring(start + 2, end);
            String replacement = properties.get(name);
            if (replacement == null) {
                break;
            }
            result = result.substring(0, start) + replacement + result.substring(end + 1);
            guard++;
        }
        return result;
    }

    private static String join(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < values.size(); index++) {
            builder.append(values.get(index)).append('\n');
        }
        return builder.toString();
    }
}
