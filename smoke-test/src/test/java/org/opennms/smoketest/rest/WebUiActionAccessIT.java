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
import static org.awaitility.Awaitility.await;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.model.OnmsAlarm;
import org.opennms.netmgt.xml.event.Event;
import org.opennms.netmgt.xml.event.Parm;

import io.restassured.filter.session.SessionFilter;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Access rules for the web UI actions that change data. These actions are form POSTs with a session and a CSRF token.
 */
public class WebUiActionAccessIT extends AbstractRestIT {

    private static final String PASSWORD = "nms20688-password";
    private static final String USER = "nms20688-user";
    private static final String READONLY_USER = "nms20688-user-readonly";
    private static final String READONLY_ADMIN = "nms20688-admin-readonly";

    private static final String ALARM_UEI = "uei.opennms.org/alarms/trigger";
    private static final String ALARM_SERVICE = "nms20688";

    private static final Pattern CSRF_TOKEN = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"");

    private static final String[] USER_ACTIONS = {
            "/alarm/acknowledge",
            "/alarm/acknowledgeByFilter",
            "/alarm/changeSeverity",
            "/alarm/ticket/create.htm",
            "/event/acknowledge",
            "/event/acknowledge.htm",
            "/event/acknowledgeByFilter",
            "/notification/acknowledge",
            "/asset/modifyAsset",
            "/element/ManageSnmpIntf",
            "/KSC/formProcReport.htm",
            "/KSC/formProcGraph.htm" };

    public WebUiActionAccessIT() {
        super(Version.V1, "alarms");
    }

    @Before
    public void createUsers() {
        addUser(USER, PASSWORD, "ROLE_USER");
        addUser(READONLY_USER, PASSWORD, "ROLE_USER", "ROLE_READONLY");
        addUser(READONLY_ADMIN, PASSWORD, "ROLE_ADMIN", "ROLE_READONLY");
    }

    @After
    public void deleteUsers() {
        removeUser(USER);
        removeUser(READONLY_USER);
        removeUser(READONLY_ADMIN);
    }

    @Test
    public void readOnlyUserCannotUseWebUiActions() {
        final int alarmId = createAlarm();
        final WebSession session = new WebSession(READONLY_USER, alarmId);

        for (final String path : USER_ACTIONS) {
            assertEquals(path, 403, session.post(path, "alarm", String.valueOf(alarmId), "actionCode", "ack").getStatusCode());
        }
        assertEquals(403, session.post("/element/rescan", "node", "1").getStatusCode());
        assertNull(findAlarm().orElseThrow().getAckUser());

        // A bad CSRF token also gives 403. A permitted POST with the same token shows that the token is correct.
        assertNotEquals(403, session.post("/notification/browse").getStatusCode());
    }

    @Test
    public void userCanUseWebUiActions() {
        final int alarmId = createAlarm();
        final WebSession session = new WebSession(USER, alarmId);

        // Without parameters the handlers change no data. Only the access rules can give 403.
        for (final String path : USER_ACTIONS) {
            assertNotEquals(path, 403, session.post(path).getStatusCode());
        }
    }

    @Test
    public void usersCanAckAlarmsInWebUi() {
        final int alarmId = createAlarm();

        for (final String user : new String[] { USER, READONLY_ADMIN }) {
            final WebSession session = new WebSession(user, alarmId);
            assertEquals(user, 302, session.post("/alarm/acknowledge", "alarm", String.valueOf(alarmId), "actionCode", "ack").getStatusCode());
            assertEquals(user, findAlarm().orElseThrow().getAckUser());
            assertEquals(user, 302, session.post("/alarm/acknowledge", "alarm", String.valueOf(alarmId), "actionCode", "unack").getStatusCode());
        }
    }

    @Test
    public void userCannotRescanNodes() {
        final int alarmId = createAlarm();
        final WebSession session = new WebSession(USER, alarmId);

        assertEquals(403, session.post("/element/rescan", "node", "1").getStatusCode());
    }

    /**
     * A web UI login: the session cookie and the CSRF token that a browser sends with a form.
     */
    private static final class WebSession {
        private final SessionFilter sessionFilter = new SessionFilter();
        private final String csrfToken;

        private WebSession(final String username, final int alarmId) {
            final Response login = given().basePath("/opennms").auth().none().filter(sessionFilter)
                    .redirects().follow(false)
                    .formParam("j_username", username)
                    .formParam("j_password", PASSWORD)
                    .formParam("_csrf", csrfToken(get("/login.jsp")))
                    .post("/j_spring_security_check");
            assertEquals(302, login.getStatusCode());
            assertTrue(login.getHeader("Location"), !login.getHeader("Location").contains("login_error"));

            // Spring Security gives the session a new token at login. The alarm detail page shows it to every user.
            csrfToken = csrfToken(get("/alarm/detail.htm?id=" + alarmId));
        }

        private Response get(final String path) {
            return given().basePath("/opennms").auth().none().filter(sessionFilter).get(path);
        }

        private Response post(final String path, final String... params) {
            final RequestSpecification request = given().basePath("/opennms").auth().none().filter(sessionFilter)
                    .redirects().follow(false)
                    .formParam("_csrf", csrfToken);
            for (int i = 0; i < params.length; i += 2) {
                request.formParam(params[i], params[i + 1]);
            }
            return request.post(path);
        }

        private static String csrfToken(final Response page) {
            assertEquals(200, page.getStatusCode());
            final Matcher matcher = CSRF_TOKEN.matcher(page.getBody().asString());
            assertTrue("No CSRF token in the page", matcher.find());
            return matcher.group(1);
        }
    }

    private int createAlarm() {
        final Event event = new Event();
        event.setUei(ALARM_UEI);
        event.setSeverity("7");
        event.setParmCollection(Collections.singletonList(new Parm("service", ALARM_SERVICE)));
        stack.opennms().getRestClient().sendEvent(event);

        return await().atMost(2, TimeUnit.MINUTES).pollInterval(2, TimeUnit.SECONDS)
                .until(this::findAlarm, Optional::isPresent)
                .get().getId();
    }

    private Optional<OnmsAlarm> findAlarm() {
        return stack.opennms().getRestClient().getAlarmsByEventUei(ALARM_UEI).getObjects().stream()
                .filter(alarm -> alarm.getReductionKey() != null && alarm.getReductionKey().contains(ALARM_SERVICE))
                .findFirst();
    }
}
