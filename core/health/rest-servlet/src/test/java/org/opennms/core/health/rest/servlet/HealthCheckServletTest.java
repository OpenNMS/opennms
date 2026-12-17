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
package org.opennms.core.health.rest.servlet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.core.health.api.Context;
import org.opennms.core.health.api.Health;
import org.opennms.core.health.api.HealthCheck;
import org.opennms.core.health.api.HealthCheckService;
import org.opennms.core.health.api.Response;
import org.opennms.core.health.api.Status;

import io.vavr.control.Either;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class HealthCheckServletTest {

    private HealthCheckService healthCheckService;
    private HttpServletRequest request;
    private HttpServletResponse response;
    private StringWriter body;

    @Before
    public void setUp() throws Exception {
        healthCheckService = mock(HealthCheckService.class);
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));
    }

    private void healthIs(final Response checkResponse) {
        final HealthCheck check = mock(HealthCheck.class);
        when(check.getDescription()).thenReturn("Some check");
        when(healthCheckService.performAsyncHealthCheck(any(), isNull(), any()))
                .thenReturn(Either.right(CompletableFuture.completedFuture(new Health().withResponse(check, checkResponse))));
    }

    private void get(final String pathInfo) throws Exception {
        when(request.getPathInfo()).thenReturn(pathInfo);
        new HealthCheckServlet(healthCheckService).doGet(request, response);
    }

    @Test
    public void healthyHealthIsJson() throws Exception {
        healthIs(new Response(Status.Success, "all good"));
        get(null);

        verify(response).setStatus(200);
        verify(response).setHeader("Health", HealthCheckServlet.SUCCESS_MESSAGE);
        verify(response).setContentType("application/json");
        final JSONObject json = new JSONObject(body.toString());
        assertTrue(json.getBoolean("healthy"));
        assertTrue(json.isNull("errorMessage"));
        assertEquals("Success", json.getJSONArray("responses").getJSONObject(0).getString("status"));
        assertEquals("Some check", json.getJSONArray("responses").getJSONObject(0).getString("description"));
        assertEquals("all good", json.getJSONArray("responses").getJSONObject(0).getString("message"));
    }

    @Test
    public void unhealthyHealthIsStill200() throws Exception {
        healthIs(new Response(Status.Failure, "broken"));
        get("/");

        verify(response).setStatus(200);
        verify(response).setHeader("Health", HealthCheckServlet.ERROR_MESSAGE);
        assertFalse(new JSONObject(body.toString()).getBoolean("healthy"));
    }

    @Test
    public void healthCheckErrorIsReported() throws Exception {
        when(healthCheckService.performAsyncHealthCheck(any(), isNull(), any())).thenReturn(Either.left("no checks"));
        get(null);

        final JSONObject json = new JSONObject(body.toString());
        assertFalse(json.getBoolean("healthy"));
        assertEquals("no checks", json.getString("errorMessage"));
        assertEquals(0, json.getJSONArray("responses").length());
    }

    @Test
    public void probeHealthy() throws Exception {
        healthIs(Response.SUCCESS);
        get("/probe");

        verify(response).setStatus(200);
        verify(response).setContentType("text/plain");
        assertEquals(HealthCheckServlet.SUCCESS_MESSAGE, body.toString());
    }

    @Test
    public void probeUnhealthy() throws Exception {
        healthIs(new Response(Status.Failure, "broken"));
        get("/probe");

        verify(response).setStatus(599);
        verify(response).setHeader("Health", HealthCheckServlet.ERROR_MESSAGE);
        assertEquals(HealthCheckServlet.ERROR_MESSAGE, body.toString());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void parametersArePassedOn() throws Exception {
        healthIs(Response.SUCCESS);
        when(request.getParameter("t")).thenReturn("1234");
        when(request.getParameter("maxAgeMs")).thenReturn("5678");
        when(request.getParameterValues("tag")).thenReturn(new String[] {"local", "other"});
        get("/probe");

        final ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        final ArgumentCaptor<List<String>> tags = ArgumentCaptor.forClass(List.class);
        verify(healthCheckService).performAsyncHealthCheck(context.capture(), isNull(), tags.capture());
        assertEquals(1234, context.getValue().getTimeout());
        assertEquals(5678, context.getValue().getMaxAge().toMillis());
        assertEquals(List.of("local", "other"), tags.getValue());
    }

    @Test
    public void defaultsWithoutParameters() throws Exception {
        healthIs(Response.SUCCESS);
        when(request.getParameter("t")).thenReturn("not a number");
        get("/probe");

        final ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        verify(healthCheckService).performAsyncHealthCheck(context.capture(), isNull(), eq(null));
        assertEquals(5000, context.getValue().getTimeout());
        assertEquals(90000, context.getValue().getMaxAge().toMillis());
    }

    @Test
    public void unknownPathIs404() throws Exception {
        get("/nope");
        verify(response).sendError(404);
    }
}
