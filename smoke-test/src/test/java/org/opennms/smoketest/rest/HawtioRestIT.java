package org.opennms.smoketest.rest;

import io.restassured.RestAssured;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.opennms.smoketest.stacks.OpenNMSStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.preemptive;
import static org.hamcrest.Matchers.containsString;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_PASSWORD;
import static org.opennms.smoketest.selenium.AbstractOpenNMSSeleniumHelper.BASIC_AUTH_USERNAME;

public class HawtioRestIT {

    private static final Logger LOG = LoggerFactory.getLogger(HawtioRestIT.class);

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
    public void testHawtio() {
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
}
