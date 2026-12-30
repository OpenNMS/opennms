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
package org.opennms.smoketest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import javax.ws.rs.core.Response;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.smoketest.OpenNMSSeleniumIT;
import org.opennms.smoketest.utils.RestClient;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * The Vue SNMP Interface page (NMS-20776): reached from Node Details' SNMP tab and directly; its
 * panels and messages; its link to the interface's IP address; and its Delete.
 */
public class SnmpInterfaceDetailsIT extends OpenNMSSeleniumIT {
    private static final String LABEL = "Test_Snmp_Interface";
    private static final String CRITERIA = "test:snmpintf1";
    private static final String IP = "10.10.21.11";
    // The first has the node's IP address; the second is only there to be deleted.
    private static final int IF_INDEX = 11;
    private static final int DELETED_IF_INDEX = 12;
    private static int nodeId;

    // Only the Delete test writes, and only to the interface no other test looks at, so the node is
    // made once for the class.
    @BeforeClass
    public static void createNode() throws Exception {
        final RestClient restClient = stack.opennms().getRestClient();

        // A delete is asynchronous (202), so an earlier run's node may still exist.
        waitUntilNodeIsGone(CRITERIA);

        final OnmsNode node = new OnmsNode();
        node.setLabel(LABEL);
        node.setType(OnmsNode.NodeType.ACTIVE);
        node.setForeignSource("test");
        node.setForeignId("snmpintf1");
        try (Response response = restClient.addNode(node)) {
            assertEquals(201, response.getStatus());
        }
        final OnmsNode created = restClient.getNode(CRITERIA);
        nodeId = created.getId();

        // A new SNMP interface takes the node's primary IP interface, so the order here puts the
        // address on ifIndex 11: 12 is added before there is one, 11 after.
        addSnmpInterface(DELETED_IF_INDEX, "en5");

        final OnmsIpInterface ipInterface = new OnmsIpInterface();
        ipInterface.setNode(created);
        ipInterface.setIpAddress(InetAddressUtils.getInetAddress(IP));
        ipInterface.setIpHostName(IP);
        ipInterface.setIsManaged("M");
        ipInterface.setIsSnmpPrimary(PrimaryType.PRIMARY);
        try (Response response = restClient.addInterface(CRITERIA, ipInterface)) {
            assertEquals(201, response.getStatus());
        }

        addSnmpInterface(IF_INDEX, "en4");

        // Fail here, not in a test, when the server links the address differently.
        final String fixture = "fixture: " + IP + " must be linked to ifIndex " + IF_INDEX;
        try (Response response = restClient.getResponseForInterfacesOfSnmpInterface(CRITERIA, IF_INDEX)) {
            assertEquals(fixture, 200, response.getStatus());
            assertTrue(fixture, response.readEntity(String.class).contains("\"" + IP + "\""));
        }
    }

    @AfterClass
    public static void deleteNode() {
        try (Response response = stack.opennms().getRestClient().deleteNode(CRITERIA)) {
            assertEquals(202, response.getStatus());
        }
        // Leave nothing behind for the next test class.
        waitUntilNodeIsGone(CRITERIA);
    }

    private static void addSnmpInterface(final int ifIndex, final String ifName) {
        final String xml = "<snmpInterface collectFlag=\"N\" ifIndex=\"" + ifIndex + "\" pollFlag=\"N\">"
                + "<ifAdminStatus>1</ifAdminStatus>"
                + "<ifDescr>" + ifName + "</ifDescr>"
                + "<ifName>" + ifName + "</ifName>"
                + "<ifOperStatus>1</ifOperStatus>"
                + "<ifSpeed>1000000000</ifSpeed>"
                + "<ifType>6</ifType>"
                + "</snmpInterface>";
        try (Response response = stack.opennms().getRestClient().addSnmpInterface(CRITERIA, xml)) {
            assertEquals(201, response.getStatus());
        }
    }

    private void waitForInterfacePage(final int ifIndex, final String ifName) {
        wait.until(ExpectedConditions.urlMatches(".*#/node/" + nodeId + "/snmpinterface/" + ifIndex + "$"));
        wait.until(ExpectedConditions.textToBe(By.cssSelector(".onms-snmp-interface-details [data-test=page-title]"), "SNMP Interface: " + ifName));
    }

    private void waitForDataTest(final String dataTest) {
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("[data-test='" + dataTest + "']")));
    }

    @Test
    public void nodeDetailsLinksToTheInterfacePage() {
        final NodeDetailsPage nodePage = new NodeDetailsPage(this).open(CRITERIA);
        nodePage.showSnmpInterfaces();
        nodePage.clickSnmpInterface(IF_INDEX);

        waitForInterfacePage(IF_INDEX, "en4");
        new SnmpInterfacePage(this).waitUntilLoaded();
    }

    @Test
    public void interfacePageShowsItsPanels() {
        new SnmpInterfacePage(this).open(String.valueOf(nodeId), IF_INDEX);

        waitForDataTest("snmp-interface-badges");
        waitForDataTest("snmp-interface-ip-addresses");
        waitForDataTest("events-table");
        waitForDataTest("snmp-interface-links");

        // The information panel is behind a toggle, which the app remembers while it stays loaded.
        final By toggle = By.cssSelector("[data-test='snmp-interface-info-toggle']");
        if (!"true".equals(waitForElement(toggle).getAttribute("aria-expanded"))) {
            clickElement(toggle);
        }
        waitForDataTest("snmp-interface-info-panel");
    }

    @Test
    public void foreignIdResolvesToTheCanonicalPage() {
        new SnmpInterfacePage(this).open(CRITERIA, IF_INDEX);

        waitForInterfacePage(IF_INDEX, "en4");
    }

    @Test
    public void ipAddressLinksToItsPage() {
        new SnmpInterfacePage(this).open(String.valueOf(nodeId), IF_INDEX);

        clickElement(By.xpath("//*[@data-test='snmp-interface-ip-addresses']//a[normalize-space(.)='" + IP + "']"));

        wait.until(ExpectedConditions.urlMatches(".*#/node/" + nodeId + "/interface/" + IpInterfacePage.encode(IP) + "$"));
        new IpInterfacePage(this).waitUntilLoaded();
    }

    @Test
    public void legacyUrlRedirectsToThePage() {
        getDriver().get(getBaseUrlInternal() + "opennms/element/snmpinterface.jsp?node=" + nodeId + "&ifindex=" + IF_INDEX);

        waitForInterfacePage(IF_INDEX, "en4");
    }

    @Test
    public void unknownIfIndexShowsItsMessage() {
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#/node/" + nodeId + "/snmpinterface/99");

        // The message box fades in, and Selenium reads no text while it does: wait for the text itself.
        wait.until(ExpectedConditions.textToBePresentInElementLocated(
                By.cssSelector("[data-test='snmp-interface-lookup-message']"), "has no SNMP interface with ifIndex 99"));
    }

    @Test
    public void adminCanDeleteAnInterface() {
        final RestClient restClient = stack.opennms().getRestClient();
        try (Response response = restClient.getResponseForSnmpInterface(CRITERIA, DELETED_IF_INDEX)) {
            assertEquals(200, response.getStatus());
        }

        new SnmpInterfacePage(this).open(String.valueOf(nodeId), DELETED_IF_INDEX).clickLink("Admin", "Delete");

        final By dialog = By.xpath("//div[contains(@class, 'p-dialog') and .//button[normalize-space(.)='Delete']]");
        // The dialog animates open as the message box does: wait for the text, not the element.
        wait.until(ExpectedConditions.textToBePresentInElementLocated(dialog,
                "Are you sure you want to delete SNMP interface en5 from node " + LABEL + "?"));
        clickElement(By.xpath("//div[contains(@class, 'p-dialog')]//button[normalize-space(.)='Delete']"));

        // The page leaves for Node Details once the server has deleted the interface.
        wait.until(ExpectedConditions.urlMatches(".*#/node/" + nodeId + "$"));
        new NodeDetailsPage(this).waitUntilLoaded();
        try (Response response = restClient.getResponseForSnmpInterface(CRITERIA, DELETED_IF_INDEX)) {
            assertEquals(404, response.getStatus());
        }
    }
}
