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
package org.opennms.web.rest.support;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;

import javax.ws.rs.WebApplicationException;

import org.junit.Test;
import org.junit.function.ThrowingRunnable;

public class SnmpIfIndexTest {

    private static final String MISSING = "SNMP Interface's ifIndex cannot be null";
    private static final String NEGATIVE = "SNMP Interface's ifIndex must be 0 or greater: -5";

    @Test
    public void testIfIndex() {
        SnmpIfIndex.requireValid(0);
        SnmpIfIndex.requireValid(77);
        assertRefused(NEGATIVE, () -> SnmpIfIndex.requireValid(-5));
        assertRefused(MISSING, () -> SnmpIfIndex.requireValid((Integer) null));
    }

    @Test
    public void testNegativeParameter() {
        for (final String name : List.of("ifIndex", "IfIndex", "if-index", "if_index", "snmpInterface.ifIndex", "snmpInterfaces[0].ifIndex")) {
            assertRefused(NEGATIVE, () -> SnmpIfIndex.requireValid(params(name, "-5")));
        }
        assertRefused(NEGATIVE, () -> SnmpIfIndex.requireValid(params("ifIndex", " -5 ")));
        assertRefused(NEGATIVE, () -> SnmpIfIndex.requireValid(params("ifIndex", "-0x5")));
    }

    // Spring converts these to null.
    @Test
    public void testEmptyParameter() {
        assertRefused(MISSING, () -> SnmpIfIndex.requireValid(params("ifIndex", "")));
        assertRefused(MISSING, () -> SnmpIfIndex.requireValid(params("ifIndex", " ")));
        assertRefused(MISSING, () -> SnmpIfIndex.requireValid(params("ifIndex", null)));
    }

    @Test
    public void testOtherParameters() {
        SnmpIfIndex.requireValid(params("ifIndex", "0"));
        SnmpIfIndex.requireValid(params("ifIndex", "abc"));
        SnmpIfIndex.requireValid(params("ifSpeed", "-5"));
        SnmpIfIndex.requireValid(params("ifAlias", ""));
        SnmpIfIndex.requireValid(params("notIfIndex", "-5"));
    }

    @Test
    public void testUnchanged() {
        SnmpIfIndex.requireUnchanged(params("if-alias", "uplink"));
        for (final String name : List.of("ifIndex", "if-index", "if_index", "ip-interface.if-index")) {
            assertRefused("Cannot change ifIndex.", () -> SnmpIfIndex.requireUnchanged(params(name, "2")));
        }
    }

    private static void assertRefused(final String message, final ThrowingRunnable check) {
        final WebApplicationException e = assertThrows(WebApplicationException.class, check);
        assertEquals(400, e.getResponse().getStatus());
        assertEquals(message, e.getResponse().getEntity());
    }

    private static MultivaluedMapImpl params(final String name, final String value) {
        final MultivaluedMapImpl params = new MultivaluedMapImpl();
        params.putSingle(name, value);
        return params;
    }
}
