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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;

import org.json.JSONArray;
import org.json.JSONObject;
import org.opennms.core.health.api.Context;
import org.opennms.core.health.api.Health;
import org.opennms.core.health.api.HealthCheckService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.vavr.control.Either;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The health endpoints of Minion and Sentinel, mapped to {@code <context>/rest/health/*}:
 * <ul>
 *     <li>{@code GET .../rest/health}: the result of every health check, as JSON</li>
 *     <li>{@code GET .../rest/health/probe}: 200 if healthy, 599 otherwise, as plain text</li>
 * </ul>
 * Both take the query parameters {@code t} (timeout in ms, default 5000), {@code maxAgeMs}
 * (default 90000) and any number of {@code tag}. Responses match those of the core's JAX-RS
 * {@code org.opennms.core.health.rest.HealthCheckRestService}.
 */
public class HealthCheckServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(HealthCheckServlet.class);

    static final String SUCCESS_MESSAGE = "Everything is awesome";
    static final String ERROR_MESSAGE = "Oh no, something is wrong";
    static final int UNHEALTHY_STATUS = 599;

    private final transient HealthCheckService healthCheckService;

    public HealthCheckServlet(final HealthCheckService healthCheckService) {
        this.healthCheckService = Objects.requireNonNull(healthCheckService);
    }

    @Override
    protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
        final String pathInfo = request.getPathInfo();
        final int timeoutInMs = intParameter(request, "t", 5000);
        final int maxAgeMs = intParameter(request, "maxAgeMs", 90000);
        final String[] tagValues = request.getParameterValues("tag");
        final List<String> tags = tagValues == null ? null : Arrays.asList(tagValues);

        if (pathInfo == null || "/".equals(pathInfo)) {
            getHealth(timeoutInMs, maxAgeMs, tags, response);
        } else if ("/probe".equals(pathInfo) || "/probe/".equals(pathInfo)) {
            probeHealth(timeoutInMs, maxAgeMs, tags, response);
        } else {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
        }
    }

    private void probeHealth(final int timeoutInMs, final int maxAgeMs, final List<String> tags, final HttpServletResponse response) throws IOException {
        final boolean isSuccess = getHealthInternally(timeoutInMs, maxAgeMs, tags).fold(
                errorMessage -> false,
                Health::isSuccess
        );
        final String message = isSuccess ? SUCCESS_MESSAGE : ERROR_MESSAGE;
        response.setStatus(isSuccess ? HttpServletResponse.SC_OK : UNHEALTHY_STATUS);
        response.setHeader("Health", message);
        write(response, "text/plain", message);
    }

    private void getHealth(final int timeoutInMs, final int maxAgeMs, final List<String> tags, final HttpServletResponse response) throws IOException {
        final JSONObject jsonHealth = new JSONObject();
        final JSONArray jsonResponseArray = new JSONArray();
        final boolean isSuccess = getHealthInternally(timeoutInMs, maxAgeMs, tags).fold(
                errorMessage -> {
                    jsonHealth.put("healthy", false);
                    jsonHealth.put("errorMessage", errorMessage);
                    return false;
                },
                health -> {
                    jsonHealth.put("healthy", health.isSuccess());
                    jsonHealth.put("errorMessage", (String) null);
                    for (var pair : health.getResponses()) {
                        final JSONObject eachJsonResponse = new JSONObject();
                        eachJsonResponse.put("status", pair.getRight().getStatus().name());
                        eachJsonResponse.put("description", pair.getLeft().getDescription());
                        eachJsonResponse.put("message", pair.getRight().getMessage());
                        jsonResponseArray.put(eachJsonResponse);
                    }
                    return health.isSuccess();
                }
        );
        jsonHealth.put("responses", jsonResponseArray);
        LOG.debug("Rest response : {}", jsonHealth);
        // like the JAX-RS service: always 200, the verdict is in the body and the Health header
        response.setStatus(HttpServletResponse.SC_OK);
        response.setHeader("Health", isSuccess ? SUCCESS_MESSAGE : ERROR_MESSAGE);
        write(response, "application/json", jsonHealth.toString());
    }

    private Either<String, Health> getHealthInternally(final int timeoutInMs, final int maxAgeMs, final List<String> tags) {
        final Context context = new Context();
        context.setTimeout(timeoutInMs);
        context.setMaxAge(Duration.ofMillis(maxAgeMs));
        return healthCheckService.performAsyncHealthCheck(context, null, tags).map(f -> {
            try {
                return f.toCompletableFuture().get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            } catch (ExecutionException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static int intParameter(final HttpServletRequest request, final String name, final int defaultValue) {
        final String value = request.getParameter(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (final NumberFormatException e) {
            return defaultValue;
        }
    }

    private static void write(final HttpServletResponse response, final String contentType, final String body) throws IOException {
        response.setContentType(contentType);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
    }
}
