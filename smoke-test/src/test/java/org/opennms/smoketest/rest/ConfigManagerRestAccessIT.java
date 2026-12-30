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

import static io.restassured.RestAssured.given;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.restassured.http.ContentType;

/**
 * Verifies the Spring Security rules guarding <code>/rest/cm/**</code>
 * in <code>applicationContext-spring-security.xml</code> (NMS-20714).
 * <p>
 * A Config Manager write persists a configuration that the server reads back and can run, so every
 * write verb requires ROLE_ADMIN, the same as <code>/rest/config/**</code>. Without these rules a
 * ROLE_REST user reaches the general <code>/rest/**</code> write rule and can write any CM-backed
 * configuration.
 * <p>
 * The authorization filter runs before the resource handler, so a denied role gets 403 whether or
 * not the config exists, and an allowed role gets any status other than 403. The rules are
 * order-sensitive (first match wins) and no unit test loads that file, so this pins the behaviour
 * against the live webapp.
 */
public class ConfigManagerRestAccessIT extends AbstractRestIT {

    private static final String REST_USER = "nms20714-rest-only";
    private static final String REST_PASSWORD = "rest-only-password";
    private static final String UI_USER = "nms20714-user-only";
    private static final String UI_PASSWORD = "user-only-password";

    public ConfigManagerRestAccessIT() {
        super(Version.V1, "cm");
    }

    @Before
    public void createTestUsers() {
        addUser(REST_USER, REST_PASSWORD, "ROLE_REST");
        addUser(UI_USER, UI_PASSWORD, "ROLE_USER");
    }

    @After
    public void deleteTestUsers() {
        removeUser(REST_USER);
        removeUser(UI_USER);
    }

    @Test
    public void restUserCannotWriteConfigManager() {
        asRestUser();

        given().put("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(403);

        given().post("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(403);

        given().delete("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(403);
    }

    @Test
    public void uiUserCannotReadConfigManager() {
        // a Config Manager configuration can hold credentials, so a web-UI ROLE_USER cannot read it.
        useCredentials(UI_USER, UI_PASSWORD);
        given().get("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(403);

        // HEAD runs the GET without a body, so a ROLE_USER cannot probe it either.
        given().head("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(403);
    }

    @Test
    public void restUserCannotWriteProvisiond() {
        asRestUser();

        // provisiond is a CM configuration too, so ROLE_REST cannot write it.
        given().put("/provisiond/default")
                .then().log().status()
                .assertThat().statusCode(403);
    }

    @Test
    public void adminReachesConfigManager() {
        // default credentials are admin: authentication and authorization let the request through and
        // it reaches Config Manager, which rejects the invalid JSON with 400 and changes nothing.
        given().contentType(ContentType.JSON).body("{ not valid json")
                .put("/thresholding-config/default")
                .then().log().status()
                .assertThat().statusCode(400);
    }

    private void asRestUser() {
        useCredentials(REST_USER, REST_PASSWORD);
    }
}
