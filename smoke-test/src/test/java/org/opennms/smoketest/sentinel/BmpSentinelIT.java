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
package org.opennms.smoketest.sentinel;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.preemptive;
import static java.util.concurrent.TimeUnit.MINUTES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_PASSWORD;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_USERNAME;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.opennms.smoketest.junit.SentinelTests;
import org.opennms.smoketest.stacks.NetworkProtocol;
import org.opennms.smoketest.stacks.OpenNMSStack;
import org.opennms.smoketest.stacks.StackModel;
import org.opennms.smoketest.telemetry.Payload;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/**
 * Replays a BMP session to a Minion while the adapters run on a Sentinel, and reads what the Sentinel
 * stored through the REST API of the core.
 */
@Category(SentinelTests.class)
public class BmpSentinelIT {

    @ClassRule
    public static final OpenNMSStack stack = OpenNMSStack.withModel(StackModel.newBuilder()
            .withMinion()
            .withSentinel()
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

    private static JsonPath bmp(final String path) {
        return given().accept(ContentType.JSON).get("/api/v2/bmp/" + path).then().statusCode(200).extract().jsonPath();
    }

    @Test
    public void verifyBmpOnSentinel() throws Exception {
        final InetSocketAddress listener = stack.minion().getNetworkProtocolAddress(NetworkProtocol.BMP);

        try (Socket session = new Socket(listener.getAddress(), listener.getPort())) {
            final OutputStream out = session.getOutputStream();
            out.write(Payload.resource("/payloads/telemetry/bmp-frr-session.raw").load());
            out.flush();

            await().atMost(5, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routers").getList("name"), hasItem("r1"));
            assertThat(bmp("routers").getBoolean("[0].connected"), is(true));
            assertThat(bmp("routers").getString("[0].location"), is(stack.minion().getLocation()));

            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("peers").getList("type"), hasItem("loc-rib"));
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes?prefix=198.18.8.1").getList("prefix"), hasItem("198.18.8.0/24"));
            await().atMost(1, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routes?prefix=2001:db8:3::1").getList("prefix"), hasItem("2001:db8:3::/48"));
        }

        // The end of the session ends what was known through it
        await().atMost(2, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("routers").getBoolean("[0].connected"), is(false));
        assertThat(bmp("routes?prefix=198.18.8.1").getList("prefix").size(), is(0));

        // A session with EVPN routes: the address families that are not prefixes are stored on Sentinel as well
        try (Socket session = new Socket(listener.getAddress(), listener.getPort())) {
            final OutputStream out = session.getOutputStream();
            out.write(Payload.resource("/payloads/telemetry/bmp-frr-evpn-session.raw").load());
            out.flush();

            await().atMost(3, MINUTES).pollInterval(5, SECONDS).until(() -> bmp("families/evpn").getList("data.typeName"), hasItem("inclusive-multicast"));
        }
    }
}
