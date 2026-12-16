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
package org.opennms.web.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;

public class InterfaceAddressesTest {

    @Test
    public void testParsesIpv4() {
        assertEquals(InetAddressUtils.addr("192.168.1.1"), InterfaceAddresses.parseLiteral("192.168.1.1"));
    }

    @Test
    public void testCompressedIpv6WithScopeEqualsStoredForm() {
        assertEquals(InetAddressUtils.addr("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5"),
                InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd%5"));
    }

    // InetAddress.equals ignores an IPv6 scope id; the stored form, which the outage filter compares, keeps it.
    @Test
    public void testParseKeepsTheScopeId() {
        assertEquals("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5",
                InetAddressUtils.str(InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd%5")));
    }

    // A router can carry the same link-local address on several interfaces, told apart only by scope.
    @Test
    public void testSameAddressComparesTheIpv6ScopeId() {
        assertTrue(InterfaceAddresses.sameAddress(InetAddressUtils.addr("fe80::1%5"), InetAddressUtils.addr("fe80:0:0:0:0:0:0:1%5")));
        assertFalse(InterfaceAddresses.sameAddress(InetAddressUtils.addr("fe80::1%5"), InetAddressUtils.addr("fe80::1%6")));
        assertFalse(InterfaceAddresses.sameAddress(InetAddressUtils.addr("fe80::1%5"), InetAddressUtils.addr("fe80::1")));
        assertTrue(InterfaceAddresses.sameAddress(InetAddressUtils.addr("10.0.0.1"), InetAddressUtils.addr("10.0.0.1")));
        assertFalse(InterfaceAddresses.sameAddress(InetAddressUtils.addr("10.0.0.1"), InetAddressUtils.addr("10.0.0.2")));
    }

    @Test
    public void testTrimsWhitespace() {
        assertEquals(InetAddressUtils.addr("10.0.0.1"), InterfaceAddresses.parseLiteral(" 10.0.0.1 "));
    }

    @Test
    public void testRejectsHostNamesWithoutResolvingThem() {
        // A host name would be resolved through DNS by InetAddressUtils.addr; it must be refused instead.
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral("localhost"));
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral("not-an-ip"));
    }

    // A scope name (eth0) would be resolved against the OpenNMS server's own network interfaces, while
    // stored scope ids are the monitored device's numeric interface indexes. lo0 and lo exist on the
    // machines that run this (macOS, Linux), so they are names that would resolve, not merely fail.
    @Test
    public void testRejectsAScopeThatIsNotANumericIndex() {
        for (final String value : new String[] { "fe80::1%lo0", "fe80::1%lo", "fe80::1%eth0", "fe80::1%", "fe80::1%5x", "fe80::1%-5" }) {
            final IllegalArgumentException e = assertThrows(value, IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral(value));
            assertTrue(value + ": " + e.getMessage(), e.getMessage().contains("numeric interface index"));
        }
    }

    @Test
    public void testRejectsScopeOnIpv4AndBlank() {
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral("10.0.0.1%5"));
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral(""));
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral(null));
        assertThrows(IllegalArgumentException.class, () -> InterfaceAddresses.parseLiteral("999.1.1.1"));
    }

    // ---- An IPv6 address sent without a scope falls back to the node's only interface with that address ----

    private static final String STORED5 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5";
    private static final String STORED6 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6";

    private static OnmsNode node(final String... addresses) {
        final OnmsNode node = new OnmsNode();
        for (final String address : addresses) {
            new OnmsIpInterface(InetAddressUtils.addr(address), node);
        }
        return node;
    }

    private static String found(final OnmsNode node, final String request) {
        final OnmsIpInterface iface = InterfaceAddresses.findInterface(node, InterfaceAddresses.parseLiteral(request));
        return iface == null ? null : InetAddressUtils.str(iface.getIpAddress());
    }

    @Test
    public void testUnscopedMatchesTheOnlyScopedInterface() {
        assertEquals(STORED5, found(node(STORED5, "192.168.1.1"), "fe80::aaaa:bbbb:cccc:dddd"));
    }

    @Test
    public void testUnscopedMatchesNothingWhenTwoScopesShareTheAddress() {
        final OnmsNode node = node(STORED5, STORED6);
        assertNull(found(node, "fe80::aaaa:bbbb:cccc:dddd"));
        assertEquals(2, InterfaceAddresses.unscopedMatches(node, InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd")).size());
    }

    @Test
    public void testUnscopedPrefersAnInterfaceStoredWithoutAScope() {
        assertEquals("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd", found(node(STORED5, "fe80::aaaa:bbbb:cccc:dddd"), "fe80::aaaa:bbbb:cccc:dddd"));
    }

    // Only the unscoped direction falls back: a scope that matches nothing matches nothing.
    @Test
    public void testScopedDoesNotFallBack() {
        assertNull(found(node(STORED5), "fe80::aaaa:bbbb:cccc:dddd%6"));
        assertNull(found(node("fe80::aaaa:bbbb:cccc:dddd"), "fe80::aaaa:bbbb:cccc:dddd%5"));
        assertTrue(InterfaceAddresses.unscopedMatches(node(STORED5, STORED6), InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd%5")).isEmpty());
    }

    // Java reads scope 0 as no scope, and no interface has index 0: %0 falls back as an unscoped address does.
    @Test
    public void testScopeZeroCountsAsNoScope() {
        assertEquals(STORED5, found(node(STORED5), "fe80::aaaa:bbbb:cccc:dddd%0"));
        assertNull(found(node(STORED5, STORED6), "fe80::aaaa:bbbb:cccc:dddd%0"));
    }

    // OnmsNode.getIpInterfaceByIpAddress compares with InetAddress.equals, which ignores the scope, so it gives
    // the same interface for both scopes; the interface Metadata page used it and could show the other one's data.
    @Test
    public void testScopedFindsItsOwnInterfaceWhereTheNodeLookupDoesNot() {
        final OnmsNode node = node(STORED5, STORED6);
        assertEquals(STORED5, found(node, STORED5));
        assertEquals(STORED6, found(node, STORED6));
        assertTrue(node.getIpInterfaceByIpAddress(STORED5) == node.getIpInterfaceByIpAddress(STORED6));
    }

    @Test
    public void testAmbiguityMessageNamesTheScopes() {
        final OnmsNode node = node(STORED5, STORED6);
        final String message = InterfaceAddresses.ambiguousMessage("fe80::aaaa:bbbb:cccc:dddd", "5",
                InterfaceAddresses.unscopedMatches(node, InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd")));
        assertTrue(message, message.contains(STORED5));
        assertTrue(message, message.contains(STORED6));
        assertTrue(message, message.contains("%25"));
    }

    @Test
    public void testAmbiguityTakesTheCallersHint() {
        final OnmsNode node = node(STORED5, STORED6);
        final String message = InterfaceAddresses.ambiguity(node, InterfaceAddresses.parseLiteral("fe80::aaaa:bbbb:cccc:dddd"),
                "fe80::aaaa:bbbb:cccc:dddd", "5", "Open the interface from the node's page.");
        assertTrue(message, message.contains(STORED5));
        assertTrue(message, message.endsWith("). Open the interface from the node's page."));
        assertFalse(message, message.contains("%25"));
        assertNull(InterfaceAddresses.ambiguity(node, InterfaceAddresses.parseLiteral(STORED5), STORED5, "5", "unused"));
    }
}
