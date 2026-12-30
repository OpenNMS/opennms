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
package org.opennms.smoketest.flow;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.preemptive;
import static java.util.concurrent.TimeUnit.MINUTES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_PASSWORD;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_USERNAME;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.netmgt.provision.persist.requisition.Requisition;
import org.opennms.netmgt.provision.persist.requisition.RequisitionInterface;
import org.opennms.netmgt.provision.persist.requisition.RequisitionNode;
import org.opennms.smoketest.junit.MinionTests;
import org.opennms.smoketest.stacks.NetworkProtocol;
import org.opennms.smoketest.stacks.OpenNMSStack;
import org.opennms.smoketest.stacks.StackModel;
import org.opennms.smoketest.telemetry.Payload;
import org.opennms.smoketest.utils.DaoUtils;
import org.opennms.smoketest.utils.KarafShell;
import org.opennms.smoketest.utils.RestClient;

import com.google.common.collect.ImmutableList;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/**
 * Replays the BMP session of a router (FRR, with two peers and its Loc-RIB) to a Minion and
 * verifies what the core makes of it: the router, its peers and routes over ReST, and the events.
 * The session is held open while the results are checked, as its end removes the routes.
 */
@Category(MinionTests.class)
public class BmpIT {
    private static final String FOREIGN_SOURCE = "SmokeTests";
    private static final String FOREIGN_ID = "BmpRouter";

    @ClassRule
    public static final OpenNMSStack stack = OpenNMSStack.withModel(StackModel.newBuilder()
            .withMinion()
            .withTelemetryProcessing()
            .build());

    @Before
    public void setUp() {
        RestAssured.baseURI = stack.opennms().getBaseUrlExternal().toString();
        RestAssured.port = stack.opennms().getWebPort();
        RestAssured.basePath = "/opennms";
        RestAssured.authentication = preemptive().basic(BASIC_AUTH_USERNAME, BASIC_AUTH_PASSWORD);
    }

    @After
    public void tearDown() {
        RestAssured.reset();
    }

    /** The address a connection from the test arrives from, as the containers see it. */
    private String getLocalAddress() {
        return stack.minion()
                .getCurrentContainerInfo()
                .getNetworkSettings()
                .getNetworks()
                .entrySet()
                .stream()
                .findFirst()
                .get()
                .getValue()
                .getGateway();
    }

    private int createRouterNode() {
        final RestClient restClient = stack.opennms().getRestClient();

        final RequisitionInterface requisitionInterface = new RequisitionInterface();
        requisitionInterface.setIpAddr(getLocalAddress());
        requisitionInterface.setManaged(true);
        requisitionInterface.setSnmpPrimary(PrimaryType.PRIMARY);

        final RequisitionNode requisitionNode = new RequisitionNode();
        requisitionNode.setNodeLabel(FOREIGN_ID);
        requisitionNode.setForeignId(FOREIGN_ID);
        requisitionNode.setLocation(stack.minion().getLocation());
        requisitionNode.setInterfaces(ImmutableList.of(requisitionInterface));

        final Requisition requisition = new Requisition(FOREIGN_SOURCE);
        requisition.insertNode(requisitionNode);
        restClient.addOrReplaceRequisition(requisition);
        restClient.importRequisition(FOREIGN_SOURCE);

        final NodeDao nodeDao = stack.postgres().dao(org.opennms.netmgt.dao.hibernate.NodeDaoHibernate.class);
        final OnmsNode node = await().atMost(2, MINUTES).pollInterval(1, SECONDS)
                .until(DaoUtils.findMatchingCallable(nodeDao, new CriteriaBuilder(OnmsNode.class).eq("label", FOREIGN_ID).toCriteria()),
                        org.hamcrest.Matchers.notNullValue());

        // The adapters find the node of a router through this cache, which is otherwise refreshed on a schedule
        new KarafShell(stack.opennms().getSshAddress()).runCommand("opennms:sync-node-cache");

        return node.getId();
    }

    private static JsonPath bmp(final String path) {
        return given().accept(ContentType.JSON).get("/api/v2/bmp/" + path).then().statusCode(200).extract().jsonPath();
    }

    /** The resource of the peer the statistics report of the capture is about. */
    private static JsonPath peerResource(final int nodeId) {
        return given().accept(ContentType.JSON).get("/rest/resources/fornode/" + nodeId).then().statusCode(200).extract().jsonPath()
                .setRootPath("children.resource.find { it.id.endsWith('.bmp[172.31.250.12]') }");
    }

    private static int events(final String uei, final int nodeId) {
        final io.restassured.response.Response response = given().accept(ContentType.JSON)
                .queryParam("eventUei", uei)
                .queryParam("node.id", nodeId)
                .get("/rest/events");
        // No content when there is no such event
        return response.statusCode() == 200 ? response.jsonPath().getInt("totalCount") : 0;
    }

    @Test
    public void verifyBmpThroughMinion() throws Exception {
        final int nodeId = createRouterNode();
        final InetSocketAddress listener = stack.minion().getNetworkProtocolAddress(NetworkProtocol.BMP);

        try (Socket session = new Socket(listener.getAddress(), listener.getPort())) {
            final OutputStream out = session.getOutputStream();
            out.write(Payload.resource("/payloads/telemetry/bmp-frr-session.raw").load());
            out.flush();

            // The router, with the node it belongs to and the identifier its peers know it by
            await().atMost(3, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routers").getList("name"), hasItem("r1"));
            final JsonPath router = bmp("routers");
            assertThat(router.getBoolean("[0].connected"), is(true));
            assertThat(router.getString("[0].bgpId"), is("10.0.0.1"));
            assertThat(router.getString("[0].location"), is(stack.minion().getLocation()));
            // Absent until the node is found
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).ignoreExceptions().until(() -> bmp("routers").getInt("[0].nodeId"), is(nodeId));

            // Its peers: one over IPv4 with a four-octet AS, one over IPv6, and its own table
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("peers").getList("type"), hasItem("loc-rib"));
            final List<String> addresses = bmp("peers").getList("address");
            assertThat(addresses, hasItem("172.31.250.12"));
            assertThat(addresses, hasItem("fd00:250::12"));
            assertThat(bmp("peers").getList("asn", Long.class), hasItem(4200000002L));

            // Routes of both address families, found by an address they cover
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes?prefix=198.18.8.1").getList("prefix"), hasItem("198.18.8.0/24"));
            // The routes arrive message by message
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes?prefix=2001:db8:3::1").getList("prefix"), hasItem("2001:db8:3::/48"));
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes?prefix=198.18.0.0/16&match=more-specific&rib=loc-rib&limit=1000").getList("prefix").size(), greaterThan(30));
            assertThat(bmp("summary").getInt("routersConnected"), is(1));

            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> events("uei.opennms.org/bmp/peerUp", nodeId), greaterThan(0));

            // What follows the tables: the statistics of a peer, a route it withdraws and the end of its session
            out.write(Payload.resource("/payloads/telemetry/bmp-frr-session-changes.raw").load());
            out.flush();

            await().atMost(2, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes/history?prefix=198.18.8.0/24&match=exact").getList("withdrawn"), hasItem(true));
            assertThat(bmp("routes/churn?by=prefix&limit=100").getList("key"), hasItem("198.18.8.0/24"));

            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> events("uei.opennms.org/bmp/peerDown", nodeId), greaterThan(0));
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("peers?up=false").getList("address"), hasItem("172.31.250.12"));
            // The other sessions of the router are not touched
            assertThat(bmp("routers").getBoolean("[0].connected"), is(true));

            // The telemetry adapter keeps the statistics the peer reported as a resource of the node
            await().atMost(2, MINUTES).pollInterval(5, SECONDS).ignoreExceptions()
                    .until(() -> peerResource(nodeId).getMap("rrdGraphAttributes").keySet(), hasItems("adj_rib_in", "rejected"));
            assertThat(peerResource(nodeId).getString("stringPropertyAttributes.as"), is("4200000002"));
            assertThat(peerResource(nodeId).getString("stringPropertyAttributes.type"), is("GLOBAL_INSTANCE"));
        }

        // The end of the session ends what was known through it
        await().atMost(2, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routers").getBoolean("[0].connected"), is(false));
        assertThat(bmp("routes?prefix=198.18.8.1").getList("prefix").size(), is(0));
        assertThat(bmp("summary").getInt("peersUp"), is(0));
        await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> events("uei.opennms.org/bmp/routerDown", nodeId), greaterThan(0));

        // The history keeps what the routes were, and that they went with the session
        assertThat(bmp("routes/history?prefix=198.18.9.0/24&match=exact").getList("withdrawn"), hasItem(true));
    }
}
