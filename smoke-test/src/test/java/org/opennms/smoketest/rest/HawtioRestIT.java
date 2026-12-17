/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2026 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2026 The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is a registered trademark of The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * OpenNMS(R) is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with OpenNMS(R).  If not, see:
 *      http://www.gnu.org/licenses/
 *
 * For more information contact:
 *     OpenNMS(R) Licensing <license@opennms.org>
 *     http://www.opennms.org/
 *     http://www.opennms.com/
 *******************************************************************************/

package org.opennms.smoketest.rest;

import io.restassured.RestAssured;
import io.restassured.response.Response;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.opennms.smoketest.stacks.OpenNMSStack;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.preemptive;
import static org.hamcrest.Matchers.containsString;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_PASSWORD;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_USERNAME;

public class HawtioRestIT {

    @ClassRule
    public static final OpenNMSStack stack = OpenNMSStack.MINIMAL;

    @Before
    public void setUp() {
        // Smoke tests share a JVM, and RestAssured keeps static state. Other REST tests leave
        // basePath set to /opennms, so reset first or /hawtio requests become /opennms/hawtio.
        RestAssured.reset();
        RestAssured.baseURI = stack.opennms().getBaseUrlExternal().toString();
        RestAssured.port = stack.opennms().getWebPort();
        RestAssured.authentication = preemptive().basic(BASIC_AUTH_USERNAME, BASIC_AUTH_PASSWORD);
    }

    @Test
    public void testJolokiaAcceptsAdminCredentials() {
        given().get("/hawtio/jolokia/version")
                .then().assertThat()
                .statusCode(200);
    }

    // Jolokia must stay closed without credentials. An open Jolokia gives anonymous JMX access.
    @Test
    public void testJolokiaRejectsAnonymousAccess() {
        given().auth().none()
                .get("/hawtio/jolokia/version")
                .then().assertThat()
                .statusCode(403);
    }

    // A proxy request with a bogus Authorization header must not get a usable session.
    // Hawtio redirects it to its own login instead.
    @Test
    public void testProxyRedirectsUnauthenticatedToLogin() {
        given().auth().none()
                .redirects().follow(false)
                .header("Authorization", "Basic eDp4")
                .get("/hawtio/proxy/http/localhost/8980/hawtio/hawtconfig.json")
                .then().assertThat()
                .statusCode(302)
                .header("Location", containsString("/hawtio/auth/login"));
    }

    // The proxy request must not hand back a usable session. The fixed server sends no session
    // cookie, so replaying whatever cookies it returned still gets 403 from Jolokia. Without the
    // fix the proxy returns a Jolokia-accepted session and this test fails.
    @Test
    public void testProxySessionCannotAccessJolokia() {
        final Response proxyResponse = given().auth().none()
                .redirects().follow(false)
                .header("Authorization", "Basic eDp4")
                .get("/hawtio/proxy/http/localhost/8980/hawtio/hawtconfig.json");

        given().auth().none()
                .cookies(proxyResponse.getCookies())
                .get("/hawtio/jolokia/version")
                .then().assertThat()
                .statusCode(403);
    }
}
