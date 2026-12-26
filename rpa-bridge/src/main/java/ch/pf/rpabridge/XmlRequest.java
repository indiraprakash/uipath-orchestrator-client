package ch.pf.rpabridge;

import ch.pf.messaging.InvalidMessageException;
import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

/**
 * Assumed format until the sender confirms it: a flat XML document with a unique, stable {@code requestId}.
 * All child elements are passed to the robot as specific content.
 */
record XmlRequest(String requestId, Map<String, Object> content) {

    static XmlRequest parse(String xml) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // blocks XXE
            var root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
            var content = new LinkedHashMap<String, Object>();
            for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element) {
                    content.put(element.getTagName(), element.getTextContent().strip());
                }
            }
            var id = (String) content.get("requestId");
            if (id == null || id.isBlank() || id.length() > 128) {
                throw new InvalidMessageException("requestId is missing or longer than 128 characters");
            }
            return new XmlRequest(id, content);
        } catch (InvalidMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidMessageException("Not a readable XML request");
        }
    }
}
