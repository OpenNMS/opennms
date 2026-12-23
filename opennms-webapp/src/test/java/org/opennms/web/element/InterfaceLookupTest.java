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
package org.opennms.web.element;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;

public class InterfaceLookupTest {
    private static final String HINT = "Choose one on the node's page.";
    private static final String ON_5 = "fe80:0000:0000:0000:0000:0000:0000:0001%5";
    private static final String ON_6 = "fe80:0000:0000:0000:0000:0000:0000:0001%6";

    private final NetworkElementFactoryInterface m_factory = mock(NetworkElementFactoryInterface.class);
    private final OnmsNode m_node = new OnmsNode();

    @Before
    public void setUp() {
        m_node.setId(7);
        for (final String address : new String[] { "10.0.0.1", ON_5, ON_6, "fe80::2%5" }) {
            new OnmsIpInterface(InetAddressUtils.addr(address), m_node);
        }
        when(m_factory.getNode("7")).thenReturn(m_node);
        when(m_factory.getNode("FS:1")).thenReturn(m_node);
        // what NodeDao.get(String) does with a value that is neither an id nor foreignSource:foreignId
        when(m_factory.getNode("abc")).thenThrow(new NumberFormatException());
        when(m_factory.getNode("FS:")).thenThrow(new ArrayIndexOutOfBoundsException());
    }

    private InterfaceLookup resolve(final String node, final String ipAddr) {
        return InterfaceLookup.resolve(m_factory, node, ipAddr, HINT);
    }

    private void assertFinds(final String storedAddress, final String node, final String ipAddr) {
        final InterfaceLookup lookup = resolve(node, ipAddr);
        assertNull(lookup.problem());
        assertSame(m_node, lookup.node());
        assertEquals(storedAddress, InetAddressUtils.str(lookup.ipInterface().getIpAddress()));
    }

    /** The node was found, so a page can still link to it. */
    private void assertNoInterface(final String problem, final String ipAddr) {
        final InterfaceLookup lookup = resolve("7", ipAddr);
        assertEquals(problem, lookup.problem());
        assertSame(m_node, lookup.node());
        assertNull(lookup.ipInterface());
    }

    private void assertNoNode(final String problem, final String node) {
        final InterfaceLookup lookup = resolve(node, "10.0.0.1");
        assertEquals(problem, lookup.problem());
        assertNull(lookup.node());
        assertNull(lookup.ipInterface());
    }

    @Test
    public void findsTheNodeByIdOrForeignSourceAndForeignId() {
        assertFinds("10.0.0.1", "7", "10.0.0.1");
        assertFinds("10.0.0.1", " 7 ", "10.0.0.1");
        assertFinds("10.0.0.1", "FS:1", "10.0.0.1");
    }

    @Test
    public void saysWhyThereIsNoNode() {
        assertNoNode("No node was given.", null);
        assertNoNode("No node was given.", " ");
        verify(m_factory, never()).getNode(anyString());
        assertNoNode("Node '99' not found.", "99");
        assertNoNode("Node 'abc' not found.", "abc");
        assertNoNode("Node 'FS:' not found.", "FS:");
    }

    @Test
    public void anIpv6ScopeCounts() {
        assertFinds(ON_5, "7", "fe80::1%5");
        assertFinds(ON_6, "7", "fe80::1%6");
        assertFinds(ON_6, "7", ON_6);
        assertNoInterface("Node 7 has no interface 'fe80::1%7'.", "fe80::1%7");
    }

    @Test
    public void anUnscopedIpv6AddressFindsTheOnlyInterfaceWithIt() {
        assertFinds("fe80:0000:0000:0000:0000:0000:0000:0002%5", "7", "fe80::2");
        assertNoInterface("fe80::1 matches 2 interfaces of node 7 (" + ON_5 + ", " + ON_6 + "). " + HINT, "fe80::1");
    }

    @Test
    public void saysWhyThereIsNoInterface() {
        assertNoInterface("Node 7 has no interface '10.0.0.2'.", "10.0.0.2");
        assertNoInterface("'10.0.0' is not a valid IP address.", "10.0.0");
        assertNoInterface("'localhost' is not a valid IP address.", "localhost");
        assertNoInterface("'' is not a valid IP address.", null);
    }
}
