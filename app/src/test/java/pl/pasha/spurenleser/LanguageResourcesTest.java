package pl.pasha.spurenleser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class LanguageResourcesTest {
    @Test public void everyUiStringHasRussianAndUkrainianTranslations() throws Exception {
        Set<String> english = resourceNames("values");
        assertTrue(english.contains("language"));
        assertEquals(english, resourceNames("values-ru"));
        assertEquals(english, resourceNames("values-uk"));
    }

    private Set<String> resourceNames(String directory) throws Exception {
        NodeList strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(Path.of("src/main/res", directory, "strings.xml").toFile()).getElementsByTagName("string");
        Set<String> names = new HashSet<>();
        for (int index = 0; index < strings.getLength(); index++) {
            Element string = (Element) strings.item(index);
            assertTrue("Duplicate string: " + string.getAttribute("name"), names.add(string.getAttribute("name")));
            assertFalse("Missing translation: " + string.getAttribute("name"), string.getTextContent().replace("\"", "").isBlank());
        }
        return names;
    }
}
