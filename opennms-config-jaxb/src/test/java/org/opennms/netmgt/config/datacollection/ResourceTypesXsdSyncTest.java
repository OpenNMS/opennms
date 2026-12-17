/*
 * Licensed to The OpenNMS Group, Inc (TOG) under one or more
 * contributor license agreements.  See the LICENSE.md file
 * distributed with this work for additional information
 * regarding copyright ownership.
 *
 * TOG licenses this file to You under the GNU Affero General
 * Public License Version 3 (the "License") or (at your option)
 * any later version.  You may not use this file except in
 * compliance with the License.  You may obtain a copy of the
 * License at:
 *
 *      https://www.gnu.org/licenses/agpl-3.0.txt
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied.  See the License for the specific
 * language governing permissions and limitations under the
 * License.
 */
package org.opennms.netmgt.config.datacollection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * resource-types.xsd copies the resource type elements of datacollection-config.xsd, because the configuration
 * manager needs a schema with {@code resource-types} as its root. The copy is registered with its hash, so it can't
 * simply follow changes. This test notices when the two drift apart.
 *
 * <p>Compared per element: the attributes (name, type, use) and the child elements (name, min and max occurs).
 * Documentation, formatting, and whether a child is declared locally or by reference are ignored.</p>
 */
public class ResourceTypesXsdSyncTest {

    private static final String[] ELEMENTS = {"resource-types", "resourceType", "persistenceSelectorStrategy", "storageStrategy", "parameter"};

    @Test
    public void resourceTypeElementsMatchDataCollectionConfig() throws Exception {
        final Document resourceTypes = parse("/xsds/resource-types.xsd");
        final Document dataCollection = parse("/xsds/datacollection-config.xsd");
        for (final String element : ELEMENTS) {
            assertEquals(String.format("Element '%s' of resource-types.xsd differs from datacollection-config.xsd. resource-types.xsd "
                            + "is registered with its hash: add resource-types-1.1.xsd with the change and a changeset that registers it.", element),
                    describe(dataCollection, element), describe(resourceTypes, element));
        }
    }

    private static Document parse(final String resource) throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream in = ResourceTypesXsdSyncTest.class.getResourceAsStream(resource)) {
            assertNotNull(resource, in);
            return factory.newDocumentBuilder().parse(in);
        }
    }

    /**
     * @return the attributes and child elements of the top level element {@code name}, in a comparable form
     */
    private static String describe(final Document schema, final String name) {
        final Element element = topLevelElement(schema, name);
        final TreeSet<String> attributes = new TreeSet<>();
        final List<String> children = new ArrayList<>();
        for (final Element attribute : descendants(element, "attribute")) {
            attributes.add(String.format("%s:%s:%s", attribute.getAttribute("name"), attribute.getAttribute("type"),
                    attribute.hasAttribute("use") ? attribute.getAttribute("use") : "optional"));
        }
        for (final Element child : descendants(element, "element")) {
            final String childName = child.hasAttribute("ref") ? localPart(child.getAttribute("ref")) : child.getAttribute("name");
            children.add(String.format("%s[%s..%s]", childName, occurs(child, "minOccurs"), occurs(child, "maxOccurs")));
        }
        return name + " attributes=" + attributes + " children=" + children;
    }

    private static Element topLevelElement(final Document schema, final String name) {
        for (Node node = schema.getDocumentElement().getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element && "element".equals(node.getLocalName()) && name.equals(((Element) node).getAttribute("name"))) {
                return (Element) node;
            }
        }
        throw new AssertionError("No top level element " + name);
    }

    private static List<Element> descendants(final Element parent, final String localName) {
        final List<Element> result = new ArrayList<>();
        final NodeList nodes = parent.getElementsByTagNameNS(XMLConstants.W3C_XML_SCHEMA_NS_URI, localName);
        for (int i = 0; i < nodes.getLength(); i++) {
            result.add((Element) nodes.item(i));
        }
        return result;
    }

    private static String occurs(final Element element, final String attribute) {
        return element.hasAttribute(attribute) ? element.getAttribute(attribute) : "1";
    }

    private static String localPart(final String qname) {
        final int colon = qname.indexOf(':');
        return colon < 0 ? qname : qname.substring(colon + 1);
    }
}
