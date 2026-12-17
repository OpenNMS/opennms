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
import static org.junit.Assert.assertTrue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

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
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * Deep links into the Vue Resource Graphs page (NMS-20694): the graphs view opened from the
 * resource ids in its URL, built the way Java callers build it, or from a node; and the picker
 * opened at a node. The node has no collected data, so the graphs view always ends at one of its
 * messages: "nothing could be loaded", naming the requested ids, or "no graphs apply".
 */
public class ResourceGraphsDeepLinkIT extends OpenNMSSeleniumIT {
    private static final String LABEL = "Test_Resource_Graphs";
    private static final String CRITERIA = "test:graphs1";
    private static int nodeId;

    // Every test only reads the node, so it is made once for the class.
    @BeforeClass
    public static void createNode() throws Exception {
        final RestClient restClient = stack.opennms().getRestClient();

        // A delete is asynchronous (202), so an earlier run's node may still exist.
        waitUntilNodeIsGone(CRITERIA);

        final OnmsNode node = new OnmsNode();
        node.setLabel(LABEL);
        node.setType(OnmsNode.NodeType.ACTIVE);
        node.setForeignSource("test");
        node.setForeignId("graphs1");
        try (Response response = restClient.addNode(node)) {
            assertEquals(201, response.getStatus());
        }
        final OnmsNode created = restClient.getNode(CRITERIA);
        nodeId = created.getId();

        final OnmsIpInterface ipInterface = new OnmsIpInterface();
        ipInterface.setNode(created);
        ipInterface.setIpAddress(InetAddressUtils.getInetAddress("10.10.10.11"));
        ipInterface.setIpHostName("10.10.10.11");
        ipInterface.setIsManaged("M");
        try (Response response = restClient.addInterface(CRITERIA, ipInterface)) {
            assertEquals(201, response.getStatus());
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

    private void openUi(final String path) {
        getDriver().get(getBaseUrlInternal() + "opennms/ui/index.html#" + path);
    }

    private WebElement waitForDataTest(final String dataTest) {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("[data-test='" + dataTest + "']")));
    }

    /**
     * A query value as Java callers encode it. URLEncoder writes a space as `+` and a literal `+` as
     * `%2B`, which is how Vue Router reads them.
     */
    private static String encode(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Test
    public void deepLinkOpensGraphsViewNotPicker() {
        final String responseTime = "node[" + nodeId + "].responseTime[10.10.10.11]";
        final String storage = "node[" + nodeId + "].hrStorageIndex[C: Label]";

        openUi("/resource-graphs/graphs?resourceId=" + encode(responseTime) + "&resourceId=" + encode(storage));

        final String message = waitForDataTest("graphs-empty").getText();
        assertTrue(message, message.contains(responseTime));
        assertTrue(message, message.contains(storage));
        final String url = getDriver().getCurrentUrl();
        assertTrue(url, url.contains("#/resource-graphs/graphs?"));
    }

    @Test
    public void nodeGraphsLinkLoadsTheNode() {
        openUi("/resource-graphs/graphs?node=" + encode(CRITERIA));

        // The node loaded (a failure would say "Could not load the resources of node …"), but it has no graphs.
        final WebElement empty = waitForDataTest("graphs-empty");
        assertTrue(empty.getText(), empty.getText().contains("This node has no resources to graph."));
        final String pickerLink = empty.findElement(By.cssSelector("[data-test='graphs-picker-link']")).getAttribute("href");
        assertTrue(pickerLink, pickerLink.contains("#/resource-graphs?node=test:graphs1"));
    }

    @Test
    public void nodeQueryOpensPickerAtNode() {
        openUi("/resource-graphs?node=" + encode(CRITERIA));

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.cssSelector("[data-test='node-resource-heading']"), LABEL));
        waitForDataTest("node-no-resources");
    }

    @Test
    public void unknownNodeShowsMessage() {
        openUi("/resource-graphs?node=test:nope");

        final String message = waitForDataTest("node-not-found").getText();
        assertTrue(message, message.contains("test:nope"));
    }
}
