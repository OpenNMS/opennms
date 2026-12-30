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
package org.opennms.netmgt.dao.support;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;

import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.ResourceStorageDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsResource;
import org.opennms.netmgt.model.OnmsSnmpInterface;
import org.opennms.netmgt.model.ResourcePath;

public class InterfaceSnmpResourceTypeLinkTest {

    private static final int NODE_ID = 42;

    @Test
    public void linksAnInterfaceWithoutAnIpAddressToItsVuePage() {
        assertEquals("ui/index.html#/node/42/snmpinterface/11", linkFor(snmpInterface(11)));
    }

    @Test
    public void linksIfIndexZero() {
        assertEquals("ui/index.html#/node/42/snmpinterface/0", linkFor(snmpInterface(0)));
    }

    @Test
    public void hasNoLinkWithoutAUsableIfIndex() {
        assertNull(linkFor(snmpInterface(-1)));
        assertNull(linkFor(snmpInterface(null)));
    }

    @Test
    public void linksAnInterfaceWithAnIpAddressToTheIpInterfacePage() {
        final OnmsSnmpInterface snmpInterface = snmpInterface(11);
        final OnmsIpInterface ipInterface = new OnmsIpInterface();
        ipInterface.setId(7);
        ipInterface.setIpAddress(InetAddressUtils.addr("192.0.2.1"));
        snmpInterface.setIpInterfaces(Collections.singleton(ipInterface));

        assertEquals("ui/index.html#/interface/7", linkFor(snmpInterface));
    }

    private static OnmsSnmpInterface snmpInterface(final Integer ifIndex) {
        final OnmsSnmpInterface snmpInterface = new OnmsSnmpInterface();
        snmpInterface.setIfIndex(ifIndex);
        snmpInterface.setIfName("eth0");
        return snmpInterface;
    }

    private static String linkFor(final OnmsSnmpInterface snmpInterface) {
        final OnmsNode node = new OnmsNode();
        node.setId(NODE_ID);
        node.setSnmpInterfaces(Collections.singleton(snmpInterface));

        final ResourceStorageDao storage = mock(ResourceStorageDao.class);
        when(storage.exists(any(ResourcePath.class), anyInt())).thenReturn(true);

        final OnmsResource parent = new OnmsResource(String.valueOf(NODE_ID), "node", new NodeResourceType(null, null),
                Collections.emptySet(), ResourcePath.get("snmp", String.valueOf(NODE_ID)));
        parent.setEntity(node);

        return new InterfaceSnmpResourceType(storage).getChildByName(parent, "eth0").getLink();
    }
}
