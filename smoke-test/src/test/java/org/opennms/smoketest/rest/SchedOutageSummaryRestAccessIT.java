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
package org.opennms.smoketest.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.restassured.http.ContentType;

/**
 * Sends scheduled-outage reads as a ROLE_USER account through the live webapp, so the
 * <code>/rest/sched-outages</code> rules in <code>applicationContext-spring-security.xml</code>
 * are checked by Spring Security itself and not only by matching their patterns.
 * <p>
 * The applies-to summary holds no package names, so ROLE_USER can read it (NMS-20579).
 * The applies-to endpoints list package names and stay ROLE_REST/ROLE_ADMIN only (NMS-20268).
 */
public class SchedOutageSummaryRestAccessIT extends AbstractRestIT {

    private static final String USER = "nms20579-user";
    private static final String PASSWORD = "nms20579-password";
    private static final String OUTAGE = "nms20579";
    private static final String OUTAGE_XML = "<?xml version=\"1.0\"?><outage name=\"" + OUTAGE + "\" type=\"specific\">"
            + "<time begins=\"01-Jan-2000 00:00:00\" ends=\"02-Jan-2000 00:00:00\"/>"
            + "<node id=\"1\"/>"
            + "</outage>";

    public SchedOutageSummaryRestAccessIT() {
        super(Version.V1, "sched-outages");
    }

    @Before
    public void createOutageAndUser() {
        given().contentType(ContentType.XML).body(OUTAGE_XML).post()
                .then().log().status()
                .assertThat().statusCode(anyOf(is(201), is(204)));
        addUser(USER, PASSWORD, "ROLE_USER");
    }

    @After
    public void cleanUp() {
        applyDefaultCredentials();
        given().delete("/" + OUTAGE)
                .then().log().status()
                .assertThat().statusCode(anyOf(is(200), is(204), is(404)));
        removeUser(USER);
    }

    @Test
    public void userCanReadTheSummary() {
        useCredentials(USER, PASSWORD);
        for (final String path : new String[] {
                "/applies-to/summary",
                "/applies-to/summary/",
                "/applies-to/summary.json",
                "/applies-to/summary.xml",
                "/" + OUTAGE + "/applies-to/summary",
                "/" + OUTAGE + "/applies-to/summary/",
                "/" + OUTAGE + "/applies-to/summary.json",
                "/" + OUTAGE + "/applies-to/summary.xml" }) {
            given().accept(acceptFor(path)).get(path)
                    .then().log().status()
                    .assertThat().statusCode(200);
        }
    }

    @Test
    public void userCannotReadPackageNames() {
        useCredentials(USER, PASSWORD);
        for (final String path : new String[] {
                "/applies-to",
                "/applies-to/",
                "/applies-to.json",
                "/applies-to.xml",
                "/" + OUTAGE + "/applies-to",
                "/" + OUTAGE + "/applies-to/",
                "/" + OUTAGE + "/applies-to.json",
                "/" + OUTAGE + "/applies-to.xml" }) {
            given().accept(acceptFor(path)).get(path)
                    .then().log().status()
                    .assertThat().statusCode(403);
        }
    }

    private static ContentType acceptFor(final String path) {
        return path.endsWith(".xml") ? ContentType.XML : ContentType.JSON;
    }
}
