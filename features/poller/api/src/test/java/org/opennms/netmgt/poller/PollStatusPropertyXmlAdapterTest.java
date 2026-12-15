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
package org.opennms.netmgt.poller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.xml.bind.JAXBContext;

import org.eclipse.persistence.jaxb.JAXBContextFactory;
import org.junit.Test;

/**
 * A remote poll is returned to the Core as XML. NaN and infinity cannot be marshalled as a number,
 * so properties with such values must not prevent the status and the reason from getting through.
 */
public class PollStatusPropertyXmlAdapterTest {

    private final PollStatusPropertyXmlAdapter adapter = new PollStatusPropertyXmlAdapter();

    @Test
    public void finiteValuesAreMarshalled() throws Exception {
        final Map<String, Number> map = new LinkedHashMap<>();
        map.put(PollStatus.PROPERTY_RESPONSE_TIME, 12.5);
        map.put("login", 1.4);

        final PollStatusProperties props = adapter.marshal(map);

        assertEquals(2, props.getProperties().size());
        assertEquals(map, adapter.unmarshal(props));
    }

    @Test
    public void nonFiniteValuesGiveEmptyProperties() throws Exception {
        for (final Double value : new Double[] { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            final Map<String, Number> map = new LinkedHashMap<>();
            map.put("login", 1.4);
            map.put("home", value);

            assertTrue("Expected no properties for " + value, adapter.marshal(map).getProperties().isEmpty());
        }
    }

    @Test
    public void pollStatusWithNaNPropertyIsMarshalledAndUnmarshalled() throws Exception {
        // A page sequence where the first page succeeds and the second one fails
        final PollStatus status = PollStatus.unavailable("HTTP response value: 404. Expecting: 200-399./Ports: 443");
        status.setProperty(PollStatus.PROPERTY_RESPONSE_TIME, Double.NaN);
        status.setProperty("login", 1.4);
        status.setProperty("home", Double.NaN);

        final JAXBContext context = JAXBContextFactory.createContext(new Class[] { PollStatus.class }, null);
        final StringWriter xml = new StringWriter();
        context.createMarshaller().marshal(status, xml);

        assertFalse("Did not expect any property in " + xml, xml.toString().contains("<property"));

        final PollStatus unmarshalled = (PollStatus) context.createUnmarshaller().unmarshal(new StringReader(xml.toString()));

        assertEquals(status.getStatusCode(), unmarshalled.getStatusCode());
        assertEquals(status.getStatusName(), unmarshalled.getStatusName());
        assertEquals(status.getReason(), unmarshalled.getReason());
        assertTrue("Expected no properties, got " + unmarshalled.getProperties(), unmarshalled.getProperties().isEmpty());
    }
}
