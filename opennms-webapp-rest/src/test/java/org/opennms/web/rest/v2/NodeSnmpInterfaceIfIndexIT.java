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
package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;
import org.opennms.web.rest.support.AbstractSnmpIfIndexTestCase;

/** The ifIndex values that v2 accepts for an SNMP interface. */
public class NodeSnmpInterfaceIfIndexIT extends AbstractSnmpIfIndexTestCase {

    public NodeSnmpInterfaceIfIndexIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    private static final String CHANGED = "Cannot change ifIndex.";

    @Test
    public void testPutRefusesAnIfIndex() throws Exception {
        for (final String name : List.of("if-index", "if_index", "ifIndex")) {
            for (final int ifIndex : List.of(-6, 33)) {
                assertPutRefused(snmpInterfaces() + "/2", name + "=" + ifIndex, CHANGED);
                assertPutRefused(ipInterface(), name + "=" + ifIndex, CHANGED);
            }
        }
        assertPutRefused(ipInterface(), "snmp-interface.if-index=33", CHANGED);
    }

    // A property path goes from these to the SNMP interfaces of their node.
    @Test
    public void testPutOnANodeOrAServiceRefusesAnIfIndex() throws Exception {
        for (final int ifIndex : List.of(-5, 33)) {
            for (final String name : List.of("snmp-interfaces[0].if-index", "ip-interfaces[1].if-index", "primary-interface.snmp-interface.if-index")) {
                assertPutRefused(node(), name + "=" + ifIndex, CHANGED);
            }
            assertPutRefused(service(), "ip-interface.if-index=" + ifIndex, CHANGED);
            assertPutRefused(service(), "ip-interface.snmp-interface.if-index=" + ifIndex, CHANGED);
        }
    }

    @Test
    public void testBulkPutRefusesAnIfIndex() throws Exception {
        assertPutRefused(node() + "/ipinterfaces", "if-index=33", CHANGED);
        assertPutRefused(ipInterface() + "/services", "ip-interface.if-index=33", CHANGED);
        assertPutRefused("/nodes", "primary-interface.snmp-interface.if-index=33", CHANGED);
        assertPutRefused("/ifservices", "ip-interface.if-index=33", CHANGED);
    }

    @Test
    public void testPutStillChangesOtherProperties() throws Exception {
        sendPut(ipInterface(), "is-managed=U", 204);
        assertEquals("U", queryForString("SELECT ismanaged FROM ipinterface WHERE nodeid = ? AND ipaddr = '192.168.1.2'"));
        sendPut(node(), "sys-contact=changed", 204);
        assertEquals("changed", queryForString("SELECT nodesyscontact FROM node WHERE nodeid = ?"));
    }
}
