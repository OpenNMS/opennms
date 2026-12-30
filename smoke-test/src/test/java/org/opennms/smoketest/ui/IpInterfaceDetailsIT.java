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

import static org.awaitility.Awaitility.await;
import static org.junit.Assert.assertEquals;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.ws.rs.core.Response;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.smoketest.OpenNMSSeleniumIT;
import org.opennms.smoketest.utils.RestClient;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * The Vue IP Interface page (NMS-20695): reached from Node Details, by the interface's own id,
 * directly, and through the legacy interface.jsp URL (NMS-20696); its panels; its messages; and its
 * Delete, as far as the confirmation. Also the page of a scoped IPv6 address, whose '%' the URL path
 * carries as '%25' (NMS-20733).
 */
public class IpInterfaceDetailsIT extends OpenNMSSeleniumIT {
    private static final String LABEL = "Test_Ip_Interface";
    private static final String CRITERIA = "test:ipintf1";
    private static final String IP = "10.10.20.11";
    private static final String OTHER_IP = "10.10.20.12";
    // One link-local address on two links: only the scope tells them apart. Stored in full form.
    private static final String SCOPED_IP = "fe80:0000:0000:0000:0000:0000:0000:0001%6";
    private static final String OTHER_SCOPED_IP = "fe80:0000:0000:0000:0000:0000:0000:0001%5";
    private static int nodeId;
    private static int ipInterfaceId;

    // Every test only reads the node, so it is made once for the class: more than one interface, so
    // the Delete dialog does not also warn that the node goes with it.
    @BeforeClass
    public static void createNode() throws Exception {
        final RestClient restClient = stack.opennms().getRestClient();

        // A delete is asynchronous (202), so an earlier run's node may still exist.
        waitUntilNodeIsGone(CRITERIA);

        final OnmsNode node = new OnmsNode();
        node.setLabel(LABEL);
        node.setType(OnmsNode.NodeType.ACTIVE);
        node.setForeignSource("test");
        node.setForeignId("ipintf1");
        try (Response response = restClient.addNode(node)) {
            assertEquals(201, response.getStatus());
        }
        final OnmsNode created = restClient.getNode(CRITERIA);
        nodeId = created.getId();

        for (final String address : new String[] { IP, OTHER_IP, SCOPED_IP, OTHER_SCOPED_IP }) {
            final OnmsIpInterface ipInterface = new OnmsIpInterface();
            ipInterface.setNode(created);
            ipInterface.setIpAddress(InetAddressUtils.getInetAddress(address));
            ipInterface.setIpHostName(address);
            ipInterface.setIsManaged("M");
            try (Response response = restClient.addInterface(CRITERIA, ipInterface)) {
                assertEquals(201, response.getStatus());
            }
        }
        ipInterfaceId = restClient.getInterface(CRITERIA, IP).getId();
    }

    @AfterClass
    public static void deleteNode() {
        try (Response response = stack.opennms().getRestClient().deleteNode(CRITERIA)) {
            assertEquals(202, response.getStatus());
        }
        // Leave nothing behind for the next test class.
        waitUntilNodeIsGone(CRITERIA);
    }

    /** The delete answers 202 and runs later, so poll (up to 30 s) until the node answers 404. */
    private static void waitUntilNodeIsGone(final String nodeCriteria) {
        final RestClient restClient = stack.opennms().getRestClient();
        await().atMost(30, TimeUnit.SECONDS)
                .pollInterval(500, TimeUnit.MILLISECONDS)
                .until(() -> {
                    try (Response response = restClient.getResponseForNode(nodeCriteria)) {
                        return response.getStatus() == 404;
                    }
                });
    }

    private void waitForInterfacePage(final String address) {
        wait.until(ExpectedConditions.urlMatches(".*#/node/" + nodeId + "/interface/" + Pattern.quote(IpInterfacePage.encode(address)) + "$"));
        wait.until(ExpectedConditions.textToBe(By.cssSelector(".onms-ip-interface-details [data-test=page-title]"), "Interface: " + address));
    }

    private void waitForDataTest(final String dataTest) {
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("[data-test='" + dataTest + "']")));
    }

    @Test
    public void nodeDetailsLinksToTheInterfacePage() {
        new NodeDetailsPage(this).open(CRITERIA).clickIpInterface(IP);

        waitForInterfacePage(IP);
        new IpInterfacePage(this).waitUntilLoaded();
    }

    @Test
    public void interfacePageShowsItsPanels() {
        new IpInterfacePage(this).open(String.valueOf(nodeId), IP);

        waitForDataTest("ip-interface-status");
        waitForDataTest("node-availability");
        waitForDataTest("outages-table");
        waitForDataTest("events-table");
        waitForDataTest("ip-interface-links");
    }

    @Test
    public void foreignIdResolvesToTheCanonicalPage() {
        new IpInterfacePage(this).open(CRITERIA, IP);

        waitForInterfacePage(IP);
    }

    @Test
    public void interfaceByIdResolvesToTheCanonicalPage() {
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#/interface/" + ipInterfaceId);

        waitForInterfacePage(IP);
    }

    /**
     * The page asks the REST API for the interface with the scope in the path, as '%25'. Jetty must
     * accept it, and the server must answer with the interface of that scope, not of the other one.
     * The page shows its panels only after the server answers, and it moves to the address that the
     * server answers with. So the address is checked again after the panels show.
     */
    @Test
    public void scopedIpv6InterfacePageLoads() {
        new IpInterfacePage(this).open(String.valueOf(nodeId), SCOPED_IP);

        waitForDataTest("ip-interface-status");
        waitForInterfacePage(SCOPED_IP);
    }

    /** The v1 REST API finds the interface of the scope in the path, sent as '%25'. */
    @Test
    public void restV1FindsAScopedIpv6Interface() {
        // WebTarget.path() sends a '%' that is not followed by two hex digits as '%25'.
        final OnmsIpInterface ipInterface = stack.opennms().getRestClient().getInterface(CRITERIA, SCOPED_IP);

        assertEquals(SCOPED_IP, InetAddressUtils.str(ipInterface.getIpAddress()));
    }

    @Test
    public void legacyUrlRedirectsToThePage() {
        getDriver().get(getBaseUrlInternal() + "opennms/element/interface.jsp?node=" + nodeId + "&intf=" + IP);

        waitForInterfacePage(IP);
    }

    @Test
    public void legacyIdUrlRedirectsToThePage() {
        getDriver().get(getBaseUrlInternal() + "opennms/element/interface.jsp?ipinterfaceid=" + ipInterfaceId);

        waitForInterfacePage(IP);
    }

    /**
     * The legacy URL carries a scoped address in its query; the redirect puts it in the Vue page's
     * path, with the '%' as '%25'. The page must load that scope's interface, not the other one's.
     */
    @Test
    public void legacyUrlRedirectsAScopedIpv6AddressToItsPage() {
        getDriver().get(getBaseUrlInternal() + "opennms/element/interface.jsp?node=" + nodeId
                + "&intf=" + URLEncoder.encode(SCOPED_IP, StandardCharsets.UTF_8));

        waitForDataTest("ip-interface-status");
        waitForInterfacePage(SCOPED_IP);
    }

    @Test
    public void unknownInterfaceShowsItsMessage() {
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#/node/" + nodeId + "/interface/10.10.20.99");

        // The message box fades in, and Selenium reads no text while it does: wait for the text itself.
        wait.until(ExpectedConditions.textToBePresentInElementLocated(
                By.cssSelector("[data-test='ip-interface-lookup-message']"), "has no interface '10.10.20.99'"));
    }

    @Test
    public void adminCanAskToDeleteAnInterface() {
        new IpInterfacePage(this).open(String.valueOf(nodeId), IP).clickLink("Admin", "Delete");

        final By dialog = By.xpath("//div[contains(@class, 'p-dialog') and .//button[normalize-space(.)='Delete']]");
        // The dialog animates open as the message box does: wait for the text, not the element.
        wait.until(ExpectedConditions.textToBePresentInElementLocated(dialog,
                "Are you sure you want to delete interface " + IP + " from node " + LABEL + "?"));

        // Cancelled: the class's node keeps its interface.
        clickElement(By.xpath("//div[contains(@class, 'p-dialog')]//button[normalize-space(.)='Cancel']"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(dialog));
        waitForInterfacePage(IP);
    }
}
