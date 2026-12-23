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
package org.opennms.smoketest.utils;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import javax.ws.rs.ProcessingException;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.commons.io.IOUtils;
import org.opennms.smoketest.containers.OpenNMSContainer;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Rest Health client used to verify HealCheck implementations statuses
 */
public class RestHealthClient {

    private URL url;

    private Optional<String> alias;

    private Client client;

    private final static String PROBE = "/rest/health/probe";
    private final static String HEALTH = "/rest/health";
    private final static String SUCCESS_PROBE = "Everything is awesome";
    private final static String HEALTH_KEY = "Health";

    /**
     * HealthRestclient constructor
     * @param webUrl: implementation url required to create the http requests
     * @param alias: container alias
     */
    public RestHealthClient(final URL webUrl, final Optional<String> alias){
        this.alias = alias;
        this.url = webUrl;
        this.client = ClientBuilder.newBuilder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build();
    }

    private WebTarget getTargetFor(final String path){

        return alias.isPresent() ? client.target(url.toString()).path(alias.get()).path(path) : client.target(url.toString()).path(path);
    }

    public String getProbeHealthResponse(){
        final Response response;
        try {
            response = getTargetFor(PROBE).request(MediaType.TEXT_PLAIN).get();
        } catch (ProcessingException e) {
            if (e.getCause() instanceof SocketTimeoutException) {
                // Not a SocketException, so callers would stop polling; report it as an unhealthy response instead
                return "Health probe timed out: " + e.getCause();
            }
            throw e;
        }
        /*
        return response.getStatus() == 200 && response.getHeaders().containsKey(HEALTH_KEY + "foo") ?
                response.getHeaders().get(HEALTH_KEY +"foo").toString() : { throw new RuntimeException("Health key not found in: " + response.toString()); return ""; };
                */

        if (response.getStatus() == 200 && response.getHeaders().containsKey(HEALTH_KEY)) {
            return response.getHeaders().get(HEALTH_KEY).toString();
        }

        try {
            return "Response status != 200 or " + HEALTH_KEY + " header not found. Dumping response.\nStatus: " + response.getStatus() + "\nHeaders: " + response.getStringHeaders() + "\n" + IOUtils.toString((InputStream)response.getEntity());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public String getProbeSuccessMessage(){return SUCCESS_PROBE;}

    /**
     * Fetch the full per-check health detail (JSON) from {@code /rest/health}. Unlike
     * {@link #getProbeHealthResponse()}, which only returns the "Everything is awesome" /
     * "Oh no, something is wrong" summary, this names each registered health check together with
     * its status and message -- i.e. it tells you <em>which</em> check failed and <em>why</em>.
     * Best-effort: returns a diagnostic string instead of throwing, so it is safe to call from a
     * startup-failure path.
     */
    public String getHealthDetail() {
        try {
            final Response response = getTargetFor(HEALTH).request(MediaType.APPLICATION_JSON).get();
            final String summary = response.getHeaders().containsKey(HEALTH_KEY)
                    ? response.getHeaders().get(HEALTH_KEY).toString() : "(no " + HEALTH_KEY + " header)";
            final String body = response.readEntity(String.class);
            return "Status: " + response.getStatus() + "\n" + HEALTH_KEY + ": " + summary + "\n" + body;
        } catch (Exception e) {
            return "Failed to retrieve " + HEALTH + " detail: " + e;
        }
    }

    /**
     * Returns true if the health probe reports success.
     */
    public boolean isProbeSuccess() {
        return getProbeHealthResponse().contains(SUCCESS_PROBE);
    }

    /**
     * Returns the status of the first health check whose description contains the given text, for example "Success".
     * Returns an empty value if no health check matches. This call uses the credentials of the admin user.
     */
    public Optional<String> getStatus(final String description) throws IOException {
        final String credentials = OpenNMSContainer.ADMIN_USER + ":" + OpenNMSContainer.ADMIN_PASSWORD;
        final String json = getTargetFor(HEALTH).request(MediaType.APPLICATION_JSON)
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
                .get(String.class);
        for (final JsonNode response : OverlayUtils.jsonMapper.readTree(json).path("responses")) {
            if (response.path("description").asText().contains(description)) {
                return Optional.of(response.path("status").asText());
            }
        }
        return Optional.empty();
    }
}
