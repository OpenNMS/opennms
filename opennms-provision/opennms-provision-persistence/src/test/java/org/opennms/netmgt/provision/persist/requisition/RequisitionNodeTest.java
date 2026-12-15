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
package org.opennms.netmgt.provision.persist.requisition;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import javax.xml.bind.ValidationException;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.xml.JaxbUtils;

public class RequisitionNodeTest {

    private RequisitionNode node;

    @Before
    public void setUp() {
        MockLogAppender.setupLogging();

        node = new RequisitionNode();
        node.setNodeLabel("nodeLabel");
        node.setForeignId("foreignId");
    }

    @Test
    public void testRequisitionNodeValid() throws ValidationException {
        node.validate();
    }

    @Test(expected = ValidationException.class)
    public void testRequisitionNodeLabelValidation() throws ValidationException {
        node.setNodeLabel(null);
        node.validate();
    }

    @Test(expected = ValidationException.class)
    public void testRequisitionNodeForeignIdValidation() throws ValidationException {
        node.setForeignId(null);
        node.validate();
    }

    @Test(expected = ValidationException.class)
    public void testRequisitionNodeForeignIdCharacterValidation() throws ValidationException {
        node.setForeignId("node:2");
        node.validate();
    }

    @Test
    public void testRequisitionNodeValidatesInterfaces() throws ValidationException {
        RequisitionInterface ifaceMock = Mockito.mock(RequisitionInterface.class);

        node.getInterfaces().add(ifaceMock);

        node.validate();
        Mockito.verify(ifaceMock).validate(node);
    }

    @Test
    public void testRequisitionNodeValidatesCategories() throws ValidationException {
        RequisitionCategory categoryMock = Mockito.mock(RequisitionCategory.class);

        node.getCategories().add(categoryMock);

        node.validate();
        Mockito.verify(categoryMock).validate();
    }

    @Test
    public void testRequisitionNodeValidatesAssets() throws ValidationException {
        RequisitionAsset assetMock = Mockito.mock(RequisitionAsset.class);

        node.getAssets().add(assetMock);

        node.validate();
        Mockito.verify(assetMock).validate();
    }

    @Test
    public void testRequisitionNodeWithMultipleUnmarshalledPrimaryInterfaces() {
        final Requisition requisition = JaxbUtils.unmarshal(Requisition.class,
                "<model-import xmlns=\"http://xmlns.opennms.org/xsd/config/model-import\" foreign-source=\"it-pro-merge\">"
                + "<node node-label=\"frapevm045\" foreign-id=\"frapevm045\" location=\"Default\">"
                + "<interface ip-addr=\"172.21.65.45\" snmp-primary=\"P\"/>"
                + "<interface ip-addr=\"172.21.66.45\" snmp-primary=\"P\"/>"
                + "<category name=\"it\"/>"
                + "<asset name=\"cpu\" value=\"Common KVM processor\"/>"
                + "<meta-data context=\"node\" key=\"stack\" value=\"it\"/>"
                + "</node>"
                + "</model-import>");
        try {
            requisition.validate();
            fail("validation should fail for a node with two primary interfaces");
        } catch (ValidationException e) {
            assertEquals("Node foreign ID (frapevm045) contains multiple primary interfaces. Maximum one is allowed.", e.getMessage());
        }
    }

    @Test
    public void testValidPrimaryInterfaceFollowedByPrimaryInterfaceWithInvalidIpAddress() throws ValidationException {
        final Requisition requisition = requisitionWithPrimaryInterfaces("172.21.65.45", "not-an-ip");
        requisition.validate();
        assertOnlyInterface(requisition, "172.21.65.45");
    }

    @Test
    public void testPrimaryInterfaceWithInvalidIpAddressFollowedByValidPrimaryInterface() throws ValidationException {
        final Requisition requisition = requisitionWithPrimaryInterfaces("not-an-ip", "172.21.65.45");
        requisition.validate();
        assertOnlyInterface(requisition, "172.21.65.45");
    }

    private static Requisition requisitionWithPrimaryInterfaces(final String firstIpAddr, final String secondIpAddr) {
        return JaxbUtils.unmarshal(Requisition.class,
                "<model-import xmlns=\"http://xmlns.opennms.org/xsd/config/model-import\" foreign-source=\"fs\">"
                + "<node node-label=\"node1\" foreign-id=\"node1\">"
                + "<interface ip-addr=\"" + firstIpAddr + "\" snmp-primary=\"P\"/>"
                + "<interface ip-addr=\"" + secondIpAddr + "\" snmp-primary=\"P\"/>"
                + "</node>"
                + "</model-import>");
    }

    private static void assertOnlyInterface(final Requisition requisition, final String ipAddr) {
        final RequisitionNode node = requisition.getNode("node1");
        assertEquals(1, node.getInterfaces().size());
        assertEquals(ipAddr, node.getInterfaces().get(0).getIpAddr().getHostAddress());
    }
}
