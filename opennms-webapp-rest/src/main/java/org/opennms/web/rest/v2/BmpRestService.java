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

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpChurn;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpNlriState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouteState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * The routers monitored with BMP, their BGP peers and the routes in their RIBs, as kept by the
 * BMP persisting adapter.
 */
@Component
@Path("bmp")
@Tag(name = "BMP", description = "BGP Monitoring Protocol API")
@Produces(MediaType.APPLICATION_JSON)
public class BmpRestService {
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;

    // A page deep into millions of routes is read and thrown away row by row: narrow the filter instead
    private static final int MAX_OFFSET = 100_000;

    private static final int DEFAULT_CHURN_WINDOW_SECONDS = 3600;
    private static final int MAX_CHURN_WINDOW_SECONDS = 86_400;

    // The query parameters of the entries of a family that are not names of fields
    private static final List<String> FAMILY_PARAMETERS = Arrays.asList("peerId", "routerId", "nodeId", "rib", "nodeBy", "limit", "offset");

    private static final List<String> RIBS = Arrays.asList("adj-rib-in-pre-policy", "adj-rib-in-post-policy", "adj-rib-out-pre-policy", "adj-rib-out-post-policy", "loc-rib");

    // Optional: the store is part of the persistence of the BMP adapters
    @Autowired(required = false)
    private BmpRibQuery m_query;

    @GET
    @Path("summary")
    @Operation(summary = "Totals of the stored BMP data", operationId = "BmpSummaryGet", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The number of routes is the estimate of the database.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = BmpSummary.class)))
    public BmpSummary getSummary() {
        return this.query().getSummary();
    }

    @GET
    @Path("routers")
    @Operation(summary = "List the monitored routers", operationId = "BmpRoutersList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The routers, ordered by name.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpRouterState.class))))
    public List<BmpRouterState> getRouters(
            @Parameter(description = "Only the routers of this node.") @QueryParam("nodeId") final Integer nodeId,
            @QueryParam("limit") final Integer limit,
            @QueryParam("offset") final Integer offset) {
        return this.query().findRouters(nodeId, limit(limit), offset(offset));
    }

    @GET
    @Path("routers/{id}")
    @Operation(summary = "Get a monitored router", operationId = "BmpRouterGet", tags = {"BMP"})
    @ApiResponse(responseCode = "200", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = BmpRouterState.class)))
    @ApiResponse(responseCode = "404", description = "No such router.")
    public BmpRouterState getRouter(@PathParam("id") final long id) {
        return found(this.query().getRouter(id));
    }

    @GET
    @Path("peers")
    @Operation(summary = "List BGP peers of monitored routers", operationId = "BmpPeersList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The peers, ordered by router and address. The Loc-RIB of a router is a peer of type loc-rib without an address.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpPeerState.class))))
    public List<BmpPeerState> getPeers(
            @QueryParam("routerId") final Long routerId,
            @Parameter(description = "Only the peers of the routers of this node.") @QueryParam("nodeId") final Integer nodeId,
            @Parameter(description = "Only the peers in this AS.") @QueryParam("asn") final Long asn,
            @Parameter(description = "Only the peers that are up, or down.") @QueryParam("up") final Boolean up,
            @QueryParam("limit") final Integer limit,
            @QueryParam("offset") final Integer offset) {
        return this.query().findPeers(routerId, nodeId, asn, up, limit(limit), offset(offset));
    }

    @GET
    @Path("peers/{id}")
    @Operation(summary = "Get a BGP peer with the number of routes in each of its RIBs", operationId = "BmpPeerGet", tags = {"BMP"})
    @ApiResponse(responseCode = "200", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = BmpPeerState.class)))
    @ApiResponse(responseCode = "404", description = "No such peer.")
    public BmpPeerState getPeer(@PathParam("id") final long id) {
        return found(this.query().getPeer(id));
    }

    @GET
    @Path("routes")
    @Operation(summary = "Find routes in the monitored RIBs",
            description = "Without a prefix the routes matching the other filters are listed in the order of their prefixes.",
            operationId = "BmpRoutesList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The routes with their path attributes and RPKI origin validation state (valid, invalid or not-found).",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpRouteState.class))))
    @ApiResponse(responseCode = "400", description = "The prefix, match or rib is not valid.")
    public List<BmpRouteState> getRoutes(
            @Parameter(description = "An address or a prefix, IPv4 or IPv6.") @QueryParam("prefix") final String prefix,
            @Parameter(description = "How the prefix is compared: covering (the default: the routes that cover it, most specific first), exact or more-specific.",
                    schema = @Schema(allowableValues = {"covering", "exact", "more-specific"}))
            @QueryParam("match") final String match,
            @QueryParam("peerId") final Long peerId,
            @QueryParam("routerId") final Long routerId,
            @QueryParam("nodeId") final Integer nodeId,
            @Parameter(description = "Only routes of this RIB.",
                    schema = @Schema(allowableValues = {"adj-rib-in-pre-policy", "adj-rib-in-post-policy", "adj-rib-out-pre-policy", "adj-rib-out-post-policy", "loc-rib"}))
            @QueryParam("rib") final String rib,
            @Parameter(description = "Only routes originated by this AS.") @QueryParam("originAs") final Long originAs,
            @Parameter(description = "Only routes with this AS anywhere on their path.") @QueryParam("pathAs") final Long pathAs,
            @QueryParam("limit") final Integer limit,
            @QueryParam("offset") final Integer offset) {
        final BmpRibQuery.RouteFilter filter = filter(prefix, match, peerId, routerId, nodeId, rib, originAs, pathAs, limit, offset);
        try {
            return this.query().findRoutes(filter);
        } catch (final IllegalArgumentException e) {
            throw invalid(prefix);
        }
    }

    @GET
    @Path("families")
    @Operation(summary = "Count the entries of the address families that are not made of prefixes",
            description = "Such as evpn for EVPN routes, and ls-node, ls-link and ls-prefix for what BGP-LS reports of link-state databases.",
            operationId = "BmpFamiliesList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The number of entries by the name of their address family.")
    public Map<String, Long> getFamilies() {
        return this.query().countNlri();
    }

    @GET
    @Path("families/{family}")
    @Operation(summary = "Find the entries of an address family that is not made of prefixes",
            description = "Any query parameter other than those listed is the name of a field the entries must have with exactly that value, such as mac=00:1b:21:3c:4d:5e or vni=10100 for evpn, and igpRouterId=0000.0000.0001 for ls-node.",
            operationId = "BmpFamilyEntriesList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The entries, each with its fields in data and the path attributes it was announced with.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpNlriState.class))))
    @ApiResponse(responseCode = "400", description = "The rib is not valid.")
    public List<BmpNlriState> getFamilyEntries(
            @Parameter(description = "The name of the address family.", example = "evpn") @PathParam("family") final String family,
            @QueryParam("peerId") final Long peerId,
            @QueryParam("routerId") final Long routerId,
            @QueryParam("nodeId") final Integer nodeId,
            @Parameter(description = "Only entries of this RIB.",
                    schema = @Schema(allowableValues = {"adj-rib-in-pre-policy", "adj-rib-in-post-policy", "adj-rib-out-pre-policy", "adj-rib-out-post-policy", "loc-rib"}))
            @QueryParam("rib") final String rib,
            @Parameter(description = "Names of fields that may hold an address of the device an entry is about, separated by commas. The first one that is an address of an interface of a node, at the location of the router, gives the entry its entryNodeId and entryNodeLabel.",
                    example = "routerId,routerIdV6,igpRouterId")
            @QueryParam("nodeBy") final String nodeBy,
            @QueryParam("limit") final Integer limit,
            @QueryParam("offset") final Integer offset,
            @Context final UriInfo uriInfo) {
        final BmpRibQuery.NlriFilter filter = new BmpRibQuery.NlriFilter();
        filter.family = family;
        filter.peerId = peerId;
        filter.routerId = routerId;
        filter.nodeId = nodeId;
        if (rib != null) {
            final int index = RIBS.indexOf(rib.toLowerCase(Locale.ROOT));
            if (index < 0) {
                throw badRequest("Unknown rib: " + rib);
            }
            filter.rib = index;
        }
        if (nodeBy != null && !nodeBy.trim().isEmpty()) {
            filter.nodeAddressFields = Arrays.asList(nodeBy.trim().split("\\s*,\\s*"));
        }
        filter.limit = limit(limit);
        filter.offset = offset(offset);
        if (uriInfo != null) {
            uriInfo.getQueryParameters().forEach((name, values) -> {
                if (!FAMILY_PARAMETERS.contains(name) && !values.isEmpty() && !values.get(0).isEmpty()) {
                    filter.match.put(text(name), text(values.get(0)));
                }
            });
        }
        try {
            return this.query().findNlri(filter);
        } catch (final IllegalArgumentException e) {
            throw badRequest("The query is not valid: a field holds no value it can be compared with.");
        }
    }

    @GET
    @Path("routes/history")
    @Operation(summary = "The changes to routes, newest first",
            description = "Empty unless the BMP persisting adapter is set to keep the route history.",
            operationId = "BmpRouteHistoryList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "Announcements and withdrawals. 'updated' is the time of the change.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpRouteState.class))))
    @ApiResponse(responseCode = "400", description = "The prefix, match or rib is not valid.")
    public List<BmpRouteState> getRouteHistory(
            @QueryParam("prefix") final String prefix,
            @QueryParam("match") final String match,
            @QueryParam("peerId") final Long peerId,
            @QueryParam("routerId") final Long routerId,
            @QueryParam("nodeId") final Integer nodeId,
            @QueryParam("rib") final String rib,
            @QueryParam("originAs") final Long originAs,
            @QueryParam("pathAs") final Long pathAs,
            @Parameter(description = "Only changes at or after this time, epoch milliseconds.") @QueryParam("from") final Long from,
            @Parameter(description = "Only changes at or before this time, epoch milliseconds.") @QueryParam("to") final Long to,
            @QueryParam("limit") final Integer limit,
            @QueryParam("offset") final Integer offset) {
        final BmpRibQuery.RouteFilter filter = filter(prefix, match, peerId, routerId, nodeId, rib, originAs, pathAs, limit, offset);
        filter.from = time("from", from);
        filter.to = time("to", to);
        try {
            return this.query().findRouteHistory(filter);
        } catch (final IllegalArgumentException e) {
            throw invalid(prefix);
        }
    }

    @GET
    @Path("routes/churn")
    @Operation(summary = "What changed most often in the route history",
            description = "Empty unless the BMP persisting adapter is set to keep the route history.",
            operationId = "BmpRouteChurnList", tags = {"BMP"})
    @ApiResponse(responseCode = "200", description = "The prefixes, origin AS numbers or peers with the most route changes in the window, most first.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(implementation = BmpChurn.class))))
    @ApiResponse(responseCode = "400", description = "'by' is not valid.")
    public List<BmpChurn> getChurn(
            @Parameter(schema = @Schema(allowableValues = {"prefix", "origin-as", "peer"})) @QueryParam("by") final String by,
            @Parameter(description = "The length of the window that ends now, in seconds. An hour by default, a day at most.") @QueryParam("window") final Integer window,
            @QueryParam("limit") final Integer limit) {
        final BmpRibQuery.ChurnBy churnBy;
        switch (by == null ? "prefix" : by.toLowerCase(Locale.ROOT)) {
            case "prefix":
                churnBy = BmpRibQuery.ChurnBy.PREFIX;
                break;
            case "origin-as":
                churnBy = BmpRibQuery.ChurnBy.ORIGIN_AS;
                break;
            case "peer":
                churnBy = BmpRibQuery.ChurnBy.PEER;
                break;
            default:
                throw badRequest("Unknown value for 'by': " + by);
        }
        final int seconds = Math.max(1, Math.min(window == null ? DEFAULT_CHURN_WINDOW_SECONDS : window, MAX_CHURN_WINDOW_SECONDS));
        return this.query().findChurn(churnBy, System.currentTimeMillis() - seconds * 1000L, Math.min(limit(limit), 100));
    }

    private static BmpRibQuery.RouteFilter filter(final String prefix, final String match, final Long peerId, final Long routerId, final Integer nodeId,
                                                  final String rib, final Long originAs, final Long pathAs, final Integer limit, final Integer offset) {
        final BmpRibQuery.RouteFilter filter = new BmpRibQuery.RouteFilter();
        filter.prefix = prefix == null ? null : text(prefix);
        switch (match == null ? "covering" : match.toLowerCase(Locale.ROOT)) {
            case "covering":
                filter.match = BmpRibQuery.Match.COVERING;
                break;
            case "exact":
                filter.match = BmpRibQuery.Match.EXACT;
                break;
            case "more-specific":
                filter.match = BmpRibQuery.Match.MORE_SPECIFIC;
                break;
            default:
                throw badRequest("Unknown match: " + match);
        }
        if (rib != null) {
            final int index = RIBS.indexOf(rib.toLowerCase(Locale.ROOT));
            if (index < 0) {
                throw badRequest("Unknown rib: " + rib);
            }
            filter.rib = index;
        }
        filter.peerId = peerId;
        filter.routerId = routerId;
        filter.nodeId = nodeId;
        filter.originAs = originAs;
        filter.pathAs = pathAs;
        filter.limit = limit(limit);
        filter.offset = offset(offset);
        return filter;
    }

    private BmpRibQuery query() {
        if (this.m_query == null) {
            throw new WebApplicationException(Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .type(MediaType.TEXT_PLAIN).entity("The BMP store is not available.").build());
        }
        return this.m_query;
    }

    private static <T> T found(final T entity) {
        if (entity == null) {
            throw new WebApplicationException(Response.Status.NOT_FOUND);
        }
        return entity;
    }

    private static int limit(final Integer limit) {
        return limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static int offset(final Integer offset) {
        return offset == null ? 0 : Math.max(0, Math.min(offset, MAX_OFFSET));
    }

    private static WebApplicationException invalid(final String prefix) {
        return badRequest(prefix == null || prefix.trim().isEmpty() ? "The query is not valid." : "Not an address or prefix: " + prefix);
    }

    /** Text that the database can hold. */
    private static String text(final String value) {
        if (value.indexOf('\u0000') >= 0) {
            throw badRequest("The query is not valid.");
        }
        return value;
    }

    private static Long time(final String name, final Long millis) {
        // Up to the year 3000, which is as far as a time in milliseconds is plausibly meant
        if (millis != null && (millis < 0 || millis > 32_503_680_000_000L)) {
            throw badRequest("Not a time in milliseconds since the epoch: " + name + "=" + millis);
        }
        return millis;
    }

    private static WebApplicationException badRequest(final String message) {
        return new WebApplicationException(Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN).entity(message).build());
    }

    void setQuery(final BmpRibQuery query) {
        this.m_query = query;
    }
}
