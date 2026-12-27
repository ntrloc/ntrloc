/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Re-downloads the element-list of every {@code <offlineLink>} in domain-graph-starter's pom.
 *
 * <p>The javadoc build links to these libraries' docs without network access, reading each one's package list from
 * {@code element-lists/<name>/element-list}. Run this after changing a linked library's version or adding a link, from
 * anywhere in the repository:
 *
 * <pre>java domain-graph-starter/src/javadoc/RefreshElementLists.java</pre>
 */
public class RefreshElementLists {

    private static final String POM = "pom.xml";
    private static final String ELEMENT_LIST = "element-list";
    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^}]+)}");
    private static final Pattern LINE = Pattern.compile("(module:)?[A-Za-z_][\\w.]*");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    public static void main(String[] args)
            throws IOException, InterruptedException, ParserConfigurationException, SAXException {
        Path module = moduleDir();
        Document pom = parse(module.resolve(POM));
        Map<String, String> props = new HashMap<>(properties(parse(module.resolveSibling(POM))));
        props.putAll(properties(pom));
        props.put("project.basedir", module.toString());

        NodeList links = pom.getElementsByTagName("offlineLink");
        if (links.getLength() == 0) {
            fail("No offlineLinks in " + module.resolve(POM));
        }
        for (int i = 0; i < links.getLength(); i++) {
            Element link = (Element) links.item(i);
            String url = resolve(text(link, "url"), props);
            Path location = Path.of(resolve(text(link, "location"), props));
            List<String> packages = packages(url);
            Files.createDirectories(location);
            Files.writeString(location.resolve(ELEMENT_LIST), String.join("\n", packages) + "\n");
            System.out.printf("%4d packages  %s  %s%n", packages.size(), location.getFileName(), url);
        }
    }

    /** domain-graph-starter's directory, found from the working directory or any directory above it. */
    private static Path moduleDir() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (dir.getFileName() != null && dir.getFileName().toString().equals("domain-graph-starter")
                    && Files.exists(dir.resolve(POM))) {
                return dir;
            }
            if (Files.exists(dir.resolve("domain-graph-starter").resolve(POM))) {
                return dir.resolve("domain-graph-starter");
            }
        }
        return fail("Run this from inside the ntrloc repository");
    }

    /**
     * The packages documented at url: from its own element-list, or for a module directory of modular docs
     * (".../module/"), that module's section of the parent directory's element-list.
     */
    private static List<String> packages(String url) throws IOException, InterruptedException {
        String base = url.endsWith("/") ? url : url + "/";
        Optional<String> listing = fetch(base + ELEMENT_LIST);
        String module = null;
        if (listing.isEmpty()) {
            String trimmed = base.substring(0, base.length() - 1);
            module = trimmed.substring(trimmed.lastIndexOf('/') + 1);
            listing = fetch(trimmed.substring(0, trimmed.lastIndexOf('/') + 1) + ELEMENT_LIST);
            if (listing.isEmpty()) {
                fail("No element-list at " + url + " or its parent");
            }
        }
        List<String> result = new ArrayList<>();
        String current = null;
        for (String line : listing.get().lines().map(String::strip).toList()) {
            if (line.startsWith("module:")) {
                current = line.substring("module:".length());
            } else if (!line.isEmpty() && (module == null || module.equals(current))) {
                result.add(line);
            }
        }
        if (result.isEmpty()) {
            fail("No packages found for " + url);
        }
        return result;
    }

    /** The element-list at url, or empty when there is none (javadoc.io answers a missing file with an HTML page). */
    private static Optional<String> fetch(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            fail("HTTP " + response.statusCode() + " from " + url);
        }
        List<String> lines = response.body().lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        boolean isList = !lines.isEmpty() && lines.stream().allMatch(l -> LINE.matcher(l).matches());
        return isList ? Optional.of(response.body()) : Optional.empty();
    }

    /** Parses a pom with DTDs and external entities refused. */
    private static Document parse(Path pom) throws ParserConfigurationException, SAXException, IOException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder().parse(pom.toFile());
    }

    /** The pom's own {@code <properties>}. */
    private static Map<String, String> properties(Document pom) {
        Map<String, String> result = new HashMap<>();
        Node root = pom.getDocumentElement();
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element section && section.getTagName().equals("properties")) {
                for (Node p = section.getFirstChild(); p != null; p = p.getNextSibling()) {
                    if (p instanceof Element property) {
                        result.put(property.getTagName(), property.getTextContent().strip());
                    }
                }
            }
        }
        return result;
    }

    private static String text(Element parent, String tag) {
        return parent.getElementsByTagName(tag).item(0).getTextContent().strip();
    }

    private static String resolve(String text, Map<String, String> props) {
        Matcher matcher = PROPERTY.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = props.get(matcher.group(1));
            if (value == null) {
                fail("Unknown property ${" + matcher.group(1) + "} in " + text);
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(result).toString();
    }

    private static <T> T fail(String message) {
        System.err.println(message);
        System.exit(1);
        return null;
    }
}
