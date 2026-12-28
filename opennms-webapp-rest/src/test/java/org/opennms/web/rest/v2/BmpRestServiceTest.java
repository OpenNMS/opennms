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
package org.opennms.web.rest.v2;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;

import javax.ws.rs.WebApplicationException;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouteState;


public class BmpRestServiceTest {
    private BmpRibQuery query;
    private BmpRestService service;

    @Before
    public void setUp() {
        this.query = mock(BmpRibQuery.class);
        when(this.query.findRoutes(any())).thenReturn(Collections.emptyList());
        this.service = new BmpRestService();
        this.service.setQuery(this.query);
    }

    private BmpRibQuery.RouteFilter routeFilter() {
        final ArgumentCaptor<BmpRibQuery.RouteFilter> filter = ArgumentCaptor.forClass(BmpRibQuery.RouteFilter.class);
        verify(this.query).findRoutes(filter.capture());
        return filter.getValue();
    }

    @Test
    public void routeFilterDefaultsAndBounds() {
        this.service.getRoutes("10.1.2.3", null, null, null, null, null, null, null, 50_000, 5_000_000);

        final BmpRibQuery.RouteFilter filter = routeFilter();
        assertThat(filter.prefix, is("10.1.2.3"));
        assertThat(filter.match, is(BmpRibQuery.Match.COVERING));
        assertThat(filter.rib, is(nullValue()));
        assertThat(filter.limit, is(1000));
        assertThat(filter.offset, is(100_000));
    }

    @Test
    public void routeFilterParameters() {
        this.service.getRoutes("10.0.0.0/8", "More-Specific", 3L, 2L, 1, "loc-rib", 65001L, 65002L, null, null);

        final BmpRibQuery.RouteFilter filter = routeFilter();
        assertThat(filter.match, is(BmpRibQuery.Match.MORE_SPECIFIC));
        assertThat(filter.rib, is(4));
        assertThat(filter.peerId, is(3L));
        assertThat(filter.routerId, is(2L));
        assertThat(filter.nodeId, is(1));
        assertThat(filter.originAs, is(65001L));
        assertThat(filter.pathAs, is(65002L));
        assertThat(filter.limit, is(100));
    }

    @Test
    public void invalidParametersAreBadRequests() {
        when(this.query.findRoutes(any())).thenThrow(new IllegalArgumentException("invalid input syntax for type inet"));

        assertThat(status(() -> this.service.getRoutes("nonsense", null, null, null, null, null, null, null, null, null)), is(400));
        assertThat(status(() -> this.service.getRoutes(null, "nearby", null, null, null, null, null, null, null, null)), is(400));
        assertThat(status(() -> this.service.getRoutes(null, null, null, null, null, "rib-in", null, null, null, null)), is(400));
        assertThat(status(() -> this.service.getChurn("router", null, null)), is(400));
    }

    @Test
    public void otherQueryParametersOfAFamilyAreFields() {
        final javax.ws.rs.core.MultivaluedMap<String, String> parameters = new javax.ws.rs.core.MultivaluedHashMap<>();
        parameters.add("mac", "00:1b:21:3c:4d:5e");
        parameters.add("vni", "10100");
        parameters.add("limit", "5");
        parameters.add("peerId", "7");
        parameters.add("ip", "");
        final javax.ws.rs.core.UriInfo uriInfo = mock(javax.ws.rs.core.UriInfo.class);
        when(uriInfo.getQueryParameters()).thenReturn(parameters);

        parameters.add("nodeBy", "routerId, igpRouterId");
        this.service.getFamilyEntries("evpn", 7L, null, null, "loc-rib", "routerId, igpRouterId", 5, null, uriInfo);

        final ArgumentCaptor<BmpRibQuery.NlriFilter> captor = ArgumentCaptor.forClass(BmpRibQuery.NlriFilter.class);
        verify(this.query).findNlri(captor.capture());
        final BmpRibQuery.NlriFilter filter = captor.getValue();
        assertThat(filter.family, is("evpn"));
        assertThat(filter.peerId, is(7L));
        assertThat(filter.rib, is(4));
        assertThat(filter.limit, is(5));
        assertThat(filter.match.size(), is(2));
        assertThat(filter.match.get("mac"), is("00:1b:21:3c:4d:5e"));
        assertThat(filter.match.get("vni"), is("10100"));
        assertThat(filter.nodeAddressFields, is(java.util.Arrays.asList("routerId", "igpRouterId")));

        assertThat(status(() -> this.service.getFamilyEntries("evpn", null, null, null, "rib-in", null, null, null, null)), is(400));
    }

    @Test
    public void missingEntitiesAndStore() {
        assertThat(status(() -> this.service.getRouter(1)), is(404));
        assertThat(status(() -> this.service.getPeer(1)), is(404));

        this.service.setQuery(null);
        assertThat(status(() -> this.service.getSummary()), is(503));
    }

    @Test
    public void readModelsSerializeAsJson() throws Exception {
        final BmpRouteState route = new BmpRouteState();
        route.prefix = "10.1.0.0/16";
        route.originAs = 4200000001L;
        route.rpki = "valid";

        // The mapper the ReST services answer with
        final String json = new org.codehaus.jackson.map.ObjectMapper().writeValueAsString(route);
        assertThat(json, containsString("\"prefix\":\"10.1.0.0/16\""));
        assertThat(json, containsString("\"originAs\":4200000001"));
        assertThat(json, containsString("\"rpki\":\"valid\""));
    }

    private static int status(final Runnable call) {
        try {
            call.run();
        } catch (final WebApplicationException e) {
            return e.getResponse().getStatus();
        }
        fail("Expected a WebApplicationException");
        return 0;
    }
}
