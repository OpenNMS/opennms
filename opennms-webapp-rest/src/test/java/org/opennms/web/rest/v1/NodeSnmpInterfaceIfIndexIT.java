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
package org.opennms.web.rest.v1;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;
import org.opennms.web.rest.support.AbstractSnmpIfIndexTestCase;

/** The ifIndex values that v1 accepts for an SNMP interface. */
public class NodeSnmpInterfaceIfIndexIT extends AbstractSnmpIfIndexTestCase {

    public NodeSnmpInterfaceIfIndexIT() {
        super(CXF_REST_V1_CONTEXT_PATH);
    }

    @Test
    public void testPutRefusesANegativeIfIndex() throws Exception {
        assertPutRefused(snmpInterfaces() + "/2", "ifIndex=-5", NEGATIVE);
        assertPutRefused(ipInterface(), "ifIndex=-5", NEGATIVE);
        assertPutRefused(ipInterface(), "snmpInterface.ifIndex=-5", NEGATIVE);
    }

    // A property path goes from these to the SNMP interfaces of their node.
    @Test
    public void testPutOnANodeItsAssetsOrAServiceRefusesANegativeIfIndex() throws Exception {
        for (final String name : List.of("snmpInterfaces[0].ifIndex", "ipInterfaces[1].ifIndex", "primaryInterface.snmpInterface.ifIndex")) {
            assertPutRefused(node(), name + "=-5", NEGATIVE);
            assertPutRefused(node() + "/assetRecord", "node." + name + "=-5", NEGATIVE);
        }
        assertPutRefused(service(), "ipInterface.ifIndex=-5", NEGATIVE);
        assertPutRefused(service(), "ipInterface.snmpInterface.ifIndex=-5", NEGATIVE);
    }

    @Test
    public void testPutRefusesAnEmptyIfIndex() throws Exception {
        assertPutRefused(snmpInterfaces() + "/2", "ifIndex=", MISSING);
        assertPutRefused(ipInterface(), "ifIndex=", MISSING);
    }

    @Test
    public void testRefusedPutChangesNothing() throws Exception {
        assertPutRefused(snmpInterfaces() + "/2", "ifAlias=changed&ifIndex=-5", NEGATIVE);
        assertEquals("if2 ifAlias value", queryForString("SELECT snmpifalias FROM snmpinterface WHERE nodeid = ? AND snmpifindex = 2"));
    }

    @Test
    public void testPutAcceptsZeroAndGreater() throws Exception {
        sendPut(snmpInterfaces() + "/3", "ifIndex=33", 204);
        assertIfIndexes(1, 2, 4, 33);
        sendPut(ipInterface(), "ifIndex=0", 204);
        assertIfIndexes(0, 1, 4, 33);
    }
}
