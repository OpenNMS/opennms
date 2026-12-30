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
package org.opennms.web.rest.v1;

import static org.opennms.core.utils.InetAddressUtils.str;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletException;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response.Status;
import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlAttribute;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlRootElement;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.codehaus.jackson.annotate.JsonProperty;
import org.codehaus.jackson.map.annotate.JsonRootName;
import org.opennms.core.config.api.JaxbListWrapper;
import org.opennms.core.utils.InetAddressComparator;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.web.api.InterfaceAddresses;
import org.opennms.web.category.AvailabilityIpInterface;
import org.opennms.web.category.AvailabilityMonitoredService;
import org.opennms.web.category.AvailabilityNode;
import org.opennms.web.category.Category;
import org.opennms.web.category.CategoryList;
import org.opennms.web.category.CategoryModel;
import org.opennms.web.category.NodeList;
import org.opennms.web.rest.v1.model.AvailabilityDataResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Basic Web Service using REST for Availability/RTC information.
 *
 * @author <a href="mailto:ranger@opennms.org">Benjamin Reed</a>
 * @since 15.0.2
 */
@Component("availabilityRestService")
@Path("availability")
@Tag(name = "Availability", description = """
        Availability figures come from the RTC (real-time console) rolling window rather than from a fresh
        query, and are recomputed on the RTC's own schedule. All percentages are 0 to 100.

        The category groupings and their thresholds come from `categories.xml`. `last-updated` on a category
        is serialised as epoch milliseconds, not as the date-time string the derived schema shows.

        Categories are addressed by name in the path. Names commonly contain spaces, so they have to be
        percent-encoded (`Web%20Servers`); the handler URL-decodes the path segment before looking the
        category up.""")
@Transactional
@Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON, MediaType.APPLICATION_ATOM_XML})
public class AvailabilityRestService extends OnmsRestService {
    private static final Logger LOG = LoggerFactory.getLogger(AvailabilityRestService.class);

    private static CategoryList m_categoryList;
    static {
        try {
            assertCategoryListExists();
        } catch (final ServletException e) {
            LOG.warn("Failed to create category list.", e);
        }
    }

    @Autowired
    private NodeDao m_nodeDao;

    private static void assertCategoryListExists() throws ServletException {
        if (m_categoryList == null) {
            m_categoryList = new CategoryList();
        }
    }

    @GET
    @Operation(
            summary = "Get availability for every category group",
            description = """
        Return every category group from `categories.xml` with the categories it contains and their current
        availability figures. The `nodes` array on a category lists every node id in that category.

        `last-updated` on each category is epoch milliseconds.""",
            operationId = "getAvailabilityForAllCategories"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Category groups with their categories.",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON,
                                    schema = @Schema(implementation = AvailabilityDataResponse.class),
                                    examples = @ExampleObject(value = """
                    {
                      "section": [
                        {
                          "name": "Categories",
                          "categories": {
                            "totalCount": 8,
                            "count": 8,
                            "offset": 0,
                            "category": [
                              {
                                "name": "Web Servers",
                                "comment": "This category includes all managed interfaces which are running an HTTP (Web) server on port 80 or other common ports.",
                                "service-percentage": 100.0,
                                "service-down-count": 0,
                                "outage-class": "Normal",
                                "availability-class": "Warning",
                                "outage-text": "0 of 254",
                                "availability-text": "99.927%",
                                "nodes": [
                                  1,
                                  2,
                                  3
                                ],
                                "last-updated": 1787727304745,
                                "normal-threshold": 99.99,
                                "warning-threshold": 97.0,
                                "availability": 99.92666456601779
                              }
                            ]
                          }
                        }
                      ]
                    }""")),
                            @Content(mediaType = MediaType.APPLICATION_XML,
                                    schema = @Schema(implementation = AvailabilityDataResponse.class))
                    }),
            @ApiResponse(responseCode = "500", description = "The category data could not be read.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Failed to get availability data: <cause>")))
    })
    public AvailabilityData getNodeAvailability() {
        try {
            return new AvailabilityData(m_categoryList.getCategoryData());
        } catch (final IOException e) {
            LOG.warn("Failed to get availability data: {}", e.getMessage(), e);
            throw getException(Status.INTERNAL_SERVER_ERROR, "Failed to get availability data: {}", e.getMessage());
        }
    }

    @GET
    @Path("/categories/{category}")
    @Operation(
            summary = "Get availability for one category",
            description = """
        Return the current availability figures for a single category from `categories.xml`, including the
        list of node ids it covers. `outage-class` and `availability-class` are the RTC's own severity
        labels, derived from the category's `normal-threshold` and `warning-threshold`. `last-updated` is
        epoch milliseconds.""",
            operationId = "getAvailabilityCategory"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "The category and its availability figures.",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON,
                                    schema = @Schema(implementation = Category.class),
                                    examples = @ExampleObject(value = """
                    {
                      "name": "Web Servers",
                      "comment": "This category includes all managed interfaces which are running an HTTP (Web) server on port 80 or other common ports.",
                      "service-percentage": 100.0,
                      "service-down-count": 0,
                      "outage-class": "Normal",
                      "availability-class": "Warning",
                      "outage-text": "0 of 254",
                      "availability-text": "99.927%",
                      "nodes": [
                        1,
                        2,
                        3
                      ],
                      "last-updated": 1787727424662,
                      "normal-threshold": 99.99,
                      "warning-threshold": 97.0,
                      "availability": 99.92666456601779
                    }""")),
                            @Content(mediaType = MediaType.APPLICATION_XML,
                                    schema = @Schema(implementation = Category.class))
                    }),
            @ApiResponse(responseCode = "404", description = "No category with that name is defined.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Category Web Serverz was not found."))),
            @ApiResponse(responseCode = "500", description = "The category data could not be read.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Failed to get availability data for category Web Servers : <cause>")))
    })
    public Category getCategory(
            @Parameter(description = "Category name from categories.xml, percent-encoded. Case sensitive.",
                    required = true, example = "Web Servers")
            @PathParam("category") final String categoryName) {
        try {
            final String category = URLDecoder.decode(categoryName, StandardCharsets.UTF_8.name());
            final Category cat = CategoryModel.getInstance().getCategory(category);
            if (cat == null) {
                throw getException(Status.NOT_FOUND, "Category {} was not found.", categoryName);
            }
            return cat;
        } catch (final IOException e) {
            LOG.warn("Failed to get availability data for category {}: {}", categoryName, e.getMessage(), e);
            throw getException(Status.INTERNAL_SERVER_ERROR, "Failed to get availability data for category {} : {}", categoryName, e.getMessage());
        }
    }

    @GET
    @Path("/categories/{category}/nodes")
    @Operation(
            summary = "List the nodes in a category with their availability",
            description = """
        Return one entry per node in the category, each with the node's availability and service counts.
        The `ipinterfaces` array is empty on this operation.""",
            operationId = "getAvailabilityCategoryNodes"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Nodes in the category.",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON,
                                    schema = @Schema(implementation = NodeList.class),
                                    examples = @ExampleObject(value = """
                    {
                      "totalCount": 254,
                      "count": 254,
                      "offset": 0,
                      "node": [
                        {
                          "id": 1,
                          "availability": 99.92797222222222,
                          "service-count": 1,
                          "service-down-count": 0,
                          "ipinterfaces": []
                        }
                      ]
                    }""")),
                            @Content(mediaType = MediaType.APPLICATION_XML,
                                    schema = @Schema(implementation = NodeList.class))
                    }),
            @ApiResponse(responseCode = "404", description = "No category with that name is defined.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Category Web Serverz was not found."))),
            @ApiResponse(responseCode = "500", description = "The category data could not be read.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Failed to get availability data for category Web Servers : <cause>")))
    })
    public NodeList getCategoryNodes(
            @Parameter(description = "Category name from categories.xml, percent-encoded. Case sensitive.",
                    required = true, example = "Web Servers")
            @PathParam("category") final String categoryName) {
        try {
            final String category = URLDecoder.decode(categoryName, StandardCharsets.UTF_8.name());
            final Category cat = CategoryModel.getInstance().getCategory(category);
            if (cat == null) {
                throw getException(Status.NOT_FOUND, "Category {} was not found.", categoryName);
            }
            return cat.getNodes();
        } catch (final IOException e) {
            LOG.warn("Failed to get availability data for category {}: {}", categoryName, e.getMessage(), e);
            throw getException(Status.INTERNAL_SERVER_ERROR, "Failed to get availability data for category {} : {}", categoryName, e.getMessage());
        }
    }

    @GET
    @Path("/categories/{category}/nodes/{nodeId}")
    @Operation(
            summary = "Get availability for one node within a category",
            description = """
        Return the node's availability broken down by IP interface and monitored service. The category has
        to contain the node; membership is checked before the node is loaded.

        The result is the same payload as `GET /availability/nodes/{nodeId}`: the category only acts as a
        membership check and does not restrict which of the node's services are reported. The thresholds are the
        category's; the figures are not restricted to its services.

        `normal-threshold` and `warning-threshold` come from the path's category in `categories.xml`. When it
        does not define them they are null in JSON and omitted in XML. `managed-service-count`, the number of
        services with status `A` on managed interfaces, covers every interface of the node. Each interface carries
        its `is-managed` code and each service its `status` code, as on `GET /availability/nodes/{nodeId}`.

        A node id that is not in the category, or that does not exist, is reported as 500 rather than 404.""",
            operationId = "getAvailabilityCategoryNode"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "The node with its interfaces and services.",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON,
                                    schema = @Schema(implementation = AvailabilityNode.class),
                                    examples = @ExampleObject(value = """
                    {
                      "id": 1,
                      "availability": 99.92797222222222,
                      "service-count": 1,
                      "service-down-count": 0,
                      "managed-service-count": 1,
                      "normal-threshold": 99.99,
                      "warning-threshold": 97.0,
                      "ipinterfaceCount": 1,
                      "ipinterfaces": [
                        {
                          "id": 1,
                          "address": "127.0.0.4",
                          "is-managed": "M",
                          "availability": 99.92797222222222,
                          "services": [
                            {
                              "up": true,
                              "id": 1022,
                              "name": "HTTP-8080",
                              "status": "A",
                              "availability": 99.92797222222222
                            }
                          ]
                        }
                      ]
                    }""")),
                            @Content(mediaType = MediaType.APPLICATION_XML,
                                    schema = @Schema(implementation = AvailabilityNode.class))
                    }),
            @ApiResponse(responseCode = "500", description = "The category is not defined, the node is not in it or does not exist, or the "
                    + "category data could not be read. The handler catches every failure, including the internal "
                    + "unknown-category 404, and rewraps it as 500, so this operation never answers 404.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Failed to get availability data for category Web Servers : HTTP 404 Not Found")))
    })
    public AvailabilityNode getCategoryNode(
            @Parameter(description = "Category name from categories.xml, percent-encoded. Case sensitive.",
                    required = true, example = "Web Servers")
            @PathParam("category") final String categoryName,
            @Parameter(description = "Database id of the node.", required = true, example = "1")
            @PathParam("nodeId") final Long nodeId) {
        try {
            final String category = URLDecoder.decode(categoryName, StandardCharsets.UTF_8.name());
            final Category cat = CategoryModel.getInstance().getCategory(category);
            if (cat == null) {
                throw getException(Status.NOT_FOUND, "Category {} was not found.", categoryName);
            }
            final AvailabilityNode node = cat.getNode(nodeId);
            if (node == null) {
                throw getException(Status.NOT_FOUND, "Node {} was not found for category {}.", Long.toString(nodeId), categoryName);
            }
            return getAvailabilityNode(new NodeAvailabilityQuery(node.getId().intValue(), null, null, 0, 0, false, category, null));
        } catch (final Exception e) {
            LOG.warn("Failed to get availability data for category {}: {}", categoryName, e.getMessage(), e);
            throw getException(Status.INTERNAL_SERVER_ERROR, "Failed to get availability data for category {} : {}", categoryName, e.getMessage());
        }
    }

    @GET
    @Path("/nodes/{nodeId}")
    @Operation(
            summary = "Get availability for one node",
            description = """
        Return the node's availability broken down by IP interface and monitored service. `up` on a service
        reflects the current service status, not the availability figure next to it.

        Interfaces are ordered by address (IPv4 before IPv6). `limit` and `offset` page through them, and only
        the page's interfaces and services have their availability computed -- each figure is a query of its
        own, so a node with many interfaces is far cheaper a page at a time. `ipinterfaceCount` is the node's
        total, for a paginator; the node's own figures and service counts always cover every interface,
        and so does `managed-service-count`, the number of services with status `A` on managed interfaces
        (the services the figures count), whatever the paging.
        `normal-threshold` and `warning-threshold` come from `categories.xml` (Overall Service Availability).
        When it does not define them they are null in JSON and omitted in XML. Each service carries its
        `status` code. Each interface carries its `is-managed` code, from `ipinterface.ismanaged` (`M` managed,
        `U` unmanaged, `F` forced unmanaged, `N` not monitored, `D` deleted); only a managed interface has an
        availability figure, so for another one this code says why it has none.
        `withServices=true` leaves out interfaces with no monitored services before counting and paging,
        for a caller that shows only monitored interfaces and would otherwise get short or empty pages.

        With neither `start` nor `end`, the figures are the rolling last-24-hours values, unchanged. Supplying
        either one computes the figures over that window instead; the missing bound defaults to now, or to 24
        hours before `end`. A node or interface with no managed services reports 100, and an unmanaged service
        reports -1.

        `ipAddress` limits the interfaces to the node's interface with that address, for a caller showing one
        interface. It is applied after `withServices` and before counting and paging, so `ipinterfaceCount` is
        then 1, or 0 when `withServices` leaves the interface out. The node's own `availability`,
        `service-count` and `managed-service-count` still cover every interface. An address the node does not
        have is a 404.

        An unknown node id is reported as 500, not 404.""",
            operationId = "getAvailabilityNode"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "The node with its interfaces and services.",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON,
                                    schema = @Schema(implementation = AvailabilityNode.class),
                                    examples = @ExampleObject(value = """
                    {
                      "id": 1,
                      "availability": 99.92797222222222,
                      "service-count": 1,
                      "service-down-count": 0,
                      "managed-service-count": 1,
                      "normal-threshold": 99.99,
                      "warning-threshold": 97.0,
                      "ipinterfaceCount": 1,
                      "ipinterfaces": [
                        {
                          "id": 1,
                          "address": "127.0.0.4",
                          "is-managed": "M",
                          "availability": 99.92797222222222,
                          "services": [
                            {
                              "up": true,
                              "id": 1022,
                              "name": "HTTP-8080",
                              "status": "A",
                              "availability": 99.92797222222222
                            }
                          ]
                        }
                      ]
                    }""")),
                            @Content(mediaType = MediaType.APPLICATION_XML,
                                    schema = @Schema(implementation = AvailabilityNode.class))
                    }),
            @ApiResponse(responseCode = "400", description = "The requested window is empty or inverted, `limit` or `offset` is negative, or `ipAddress` is not a literal IP address with, for IPv6, an optional numeric scope id.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "start (1787727543996) must be strictly before end (1787641143996)."))),
            @ApiResponse(responseCode = "404", description = "`ipAddress` was given and the node has no interface with that address.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Node 1 has no interface 198.51.100.99."))),
            @ApiResponse(responseCode = "500", description = "The node does not exist, or its availability data could not be read.",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN,
                            schema = @Schema(type = "string"),
                            examples = @ExampleObject(value = "Failed to get availability data for node 999999 : Cannot invoke \"org.opennms.netmgt.model.OnmsNode.getIpInterfaces()\" because \"dbNode\" is null")))
    })
    public AvailabilityNode getNode(
            @Parameter(description = "Database id of the node.", required = true, example = "1")
            @PathParam("nodeId") final Integer nodeId,
            @Parameter(description = "Window start, epoch milliseconds. When neither `start` nor `end` "
                    + "is given the figures cover the last 24 hours, exactly as before.",
                    example = "1787641143996")
            @QueryParam("start") final Long start,
            @Parameter(description = "Window end, epoch milliseconds. Defaults to now when only "
                    + "`start` is given.", example = "1787727543996")
            @QueryParam("end") final Long end,
            @Parameter(description = "Most interfaces to return; 0 or absent for all of them.", example = "10")
            @QueryParam("limit") final Integer limit,
            @Parameter(description = "Interfaces to skip, in address order.", example = "0")
            @QueryParam("offset") final Integer offset,
            @Parameter(description = "Only interfaces with at least one monitored service, both in the page "
                    + "and in `ipinterfaceCount`.", example = "true")
            @QueryParam("withServices") final Boolean withServices,
            @Parameter(description = "Only the node's interface with this address. An IPv6 scope id must be the "
                    + "numeric interface index, such as `%5`, not a name such as `%eth0`; its `%` is sent as `%25`.",
                    example = "192.168.1.1")
            @QueryParam("ipAddress") final String ipAddress) {

        // Resolved and validated before the try: the catch-all below rewraps every exception,
        // including a WebApplicationException, as a 500.
        final Date[] window = resolveWindow(start, end);
        if ((limit != null && limit < 0) || (offset != null && offset < 0)) {
            throw getException(Status.BAD_REQUEST, "limit and offset must not be negative.");
        }
        final int pageOffset = offset == null ? 0 : offset;
        final int pageLimit = limit == null ? 0 : limit;
        final InetAddress interfaceAddress = resolveInterfaceAddress(nodeId, ipAddress);

        try {
            final AvailabilityNode avail = (window == null)
                    ? getAvailabilityNode(new NodeAvailabilityQuery(nodeId, null, null, pageOffset, pageLimit,
                            Boolean.TRUE.equals(withServices), CategoryModel.OVERALL_AVAILABILITY_CATEGORY, interfaceAddress))
                    : getAvailabilityNode(new NodeAvailabilityQuery(nodeId, window[0], window[1], pageOffset, pageLimit,
                            Boolean.TRUE.equals(withServices), CategoryModel.OVERALL_AVAILABILITY_CATEGORY, interfaceAddress));
            if (avail == null) {
                throw getException(Status.NOT_FOUND, "Node {} was not found.", Integer.toString(nodeId));
            }
            return avail;
        } catch (final Exception e) {
            LOG.warn("Failed to get availability data for node {}: {}", nodeId, e.getMessage(), e);
            throw getException(Status.INTERNAL_SERVER_ERROR, "Failed to get availability data for node {} : {}", nodeId.toString(), e.getMessage());
        }
    }

    /**
     * What {@link #getAvailabilityNode(NodeAvailabilityQuery)} reports on.
     *
     * @param nodeId database id of the node
     * @param start window start, or null to use the rolling last-24-hours figures
     * @param end window end, ignored when start is null
     * @param offset interfaces to skip, in address order
     * @param limit most interfaces to include, or 0 for all of them
     * @param withServices count and page only the interfaces with at least one monitored service
     * @param thresholdCategory category whose normal and warning thresholds are reported on the node
     * @param ipAddress only the node's interface with exactly this address and IPv6 scope, or null for
     *     every interface
     */
    record NodeAvailabilityQuery(int nodeId, Date start, Date end, int offset, int limit, boolean withServices,
            String thresholdCategory, InetAddress ipAddress) {
    }

    AvailabilityNode getAvailabilityNode(final NodeAvailabilityQuery query) throws Exception {
        final int id = query.nodeId();
        final Date start = query.start();
        final Date end = query.end();
        final int offset = query.offset();
        final int limit = query.limit();
        final boolean withServices = query.withServices();
        final String thresholdCategory = query.thresholdCategory();
        final InetAddress ipAddress = query.ipAddress();

        final OnmsNode dbNode = m_nodeDao.get(id);
        initialize(dbNode);

        if (dbNode == null) {
            throw getException(Status.NOT_FOUND, "Node {} was not found.", Integer.toString(id));
        }

        // Branch per call rather than resolving a default window up front: with no window the code
        // path stays exactly what it was, including which instant CategoryModel takes as "now".
        final double nodeAvail = (start == null)
                ? CategoryModel.getNodeAvailability(id)
                : CategoryModel.getNodeAvailability(id, start, end);

        final AvailabilityNode node = new AvailabilityNode(dbNode, nodeAvail);
        final CategoryModel model = CategoryModel.getInstance();
        node.setThresholds(model.getCategoryNormalThreshold(thresholdCategory),
                model.getCategoryWarningThreshold(thresholdCategory));

        // In address order, so a page is stable from one request to the next. Only the page's
        // interfaces are evaluated below: every figure is a query of its own.
        final List<OnmsIpInterface> interfaces = new ArrayList<>(dbNode.getIpInterfaces());
        if (withServices) {
            interfaces.removeIf(iface -> iface.getMonitoredServices().isEmpty());
        }
        if (ipAddress != null) {
            // The interface the 404 check accepted, so an unscoped IPv6 address keeps the one it resolved to.
            final OnmsIpInterface match = InterfaceAddresses.findInterface(dbNode, ipAddress);
            interfaces.removeIf(iface -> iface != match);
        }
        interfaces.sort(Comparator.comparing(OnmsIpInterface::getIpAddress, new InetAddressComparator()));
        node.setIpInterfaceCount((long) interfaces.size());
        final int from = Math.min(offset, interfaces.size());
        // Not from + limit, which overflows for a large limit: compare against what is left instead.
        final int to = (limit > 0 && limit < interfaces.size() - from) ? from + limit : interfaces.size();

        for (final OnmsIpInterface iface : interfaces.subList(from, to)) {
            final String addr = str(iface.getIpAddress());
            final double ifaceAvail = (start == null)
                    ? CategoryModel.getInterfaceAvailability(id, addr)
                    : CategoryModel.getInterfaceAvailability(id, addr, start, end);
            final AvailabilityIpInterface ai = new AvailabilityIpInterface(iface, ifaceAvail);
            for (final OnmsMonitoredService svc : iface.getMonitoredServices()) {
                final double serviceAvail = (start == null)
                        ? CategoryModel.getServiceAvailability(id, addr, svc.getServiceId())
                        : CategoryModel.getServiceAvailability(id, addr, svc.getServiceId(), start, end);
                final AvailabilityMonitoredService ams = new AvailabilityMonitoredService(svc, serviceAvail, !svc.isDown());
                ai.addService(ams);
            }
            node.addIpInterface(ai);
        }
        return node;
    }

    /**
     * Parse the optional ipAddress parameter and check the node has that interface. Thrown by the caller
     * before its try block, for the same reason as {@link #resolveWindow}. A node that does not exist is
     * left to the existing path, which reports it as a 500.
     *
     * @return null when no address was supplied
     * @throws javax.ws.rs.WebApplicationException 400 when the address is not a literal, 404 when the
     *     node exists but has no interface with that address
     */
    private InetAddress resolveInterfaceAddress(final Integer nodeId, final String ipAddress) {
        if (ipAddress == null) {
            return null;
        }
        final InetAddress address;
        try {
            address = InterfaceAddresses.parseLiteral(ipAddress);
        } catch (final IllegalArgumentException e) {
            throw getException(Status.BAD_REQUEST, e.getMessage());
        }
        final OnmsNode node = nodeId == null ? null : m_nodeDao.get(nodeId);
        if (node != null && InterfaceAddresses.findInterface(node, address) == null) {
            final String ambiguity = InterfaceAddresses.ambiguity(node, address, ipAddress, Integer.toString(nodeId));
            if (ambiguity != null) {
                throw getException(Status.NOT_FOUND, ambiguity);
            }
            throw getException(Status.NOT_FOUND, "Node {} has no interface {}.", Integer.toString(nodeId), ipAddress);
        }
        return address;
    }

    /**
     * Resolve the optional window parameters.
     *
     * @return null when neither bound was supplied, meaning "use the legacy last-24-hours path"
     * @throws javax.ws.rs.WebApplicationException 400 when the window is empty or inverted. This is
     *     thrown by the caller before its try block, because that block rewraps every exception as a
     *     500. An empty window would otherwise reach getPercentAvailabilityInWindow, which divides by
     *     the window length.
     */
    private static Date[] resolveWindow(final Long start, final Long end) {
        if (start == null && end == null) {
            return null;
        }
        final long endMs = (end != null) ? end : System.currentTimeMillis();
        final long startMs = (start != null) ? start : endMs - 86_400_000L;

        if (startMs >= endMs) {
            throw getException(Status.BAD_REQUEST, "start ({}) must be strictly before end ({}).",
                    Long.toString(startMs), Long.toString(endMs));
        }
        return new Date[] { new Date(startMs), new Date(endMs) };
    }

    private void initialize(final OnmsNode dbNode) {
        m_nodeDao.initialize(dbNode);
        m_nodeDao.initialize(dbNode.getIpInterfaces());
        for (final OnmsIpInterface iface : dbNode.getIpInterfaces()) {
            m_nodeDao.initialize(iface.getMonitoredServices());
        }
    }

    @XmlRootElement(name="availability")
    @XmlAccessorType(XmlAccessType.NONE)
    private static final class AvailabilityData {

        @XmlElement(name="section")
        private final List<CategoryRestInfo> m_categoryList = new ArrayList<>();

        @SuppressWarnings("unused")
        protected AvailabilityData() {}
        public AvailabilityData(final Map<String,List<Category>> categoryData) {
            for (final Map.Entry<String,List<Category>> entry : categoryData.entrySet()) {
                m_categoryList.add(new CategoryRestInfo(entry.getKey(), entry.getValue()));
            }
        }
    }

    @XmlRootElement(name="section")
    @XmlAccessorType(XmlAccessType.NONE)
    private static final class CategoryRestInfo {
        @XmlAttribute(name="name")
        private final String m_categoryName;

        @XmlElement(name="categories")
        private final CategoryRestList m_categories;

        @SuppressWarnings("unused")
        public CategoryRestInfo() {
            m_categoryName = null;
            m_categories = new CategoryRestList();
        }

        public CategoryRestInfo(final String categoryName, final List<Category> categories) {
            m_categoryName = categoryName;
            m_categories = new CategoryRestList(categories);
        }
    }

    @XmlRootElement(name="categories")
    @JsonRootName("categories")
    private static final class CategoryRestList extends JaxbListWrapper<Category> {
        private static final long serialVersionUID = 1L;

        public CategoryRestList() { super(); }
        public CategoryRestList(final Collection<? extends Category> categories) {
            super(categories);
        }

        @XmlElement(name="category")
        @JsonProperty("category")
        public List<Category> getObjects() {
            return super.getObjects();
        }
    }

    /**
     * Used for testing only.
     * @param dao
     */
    void setNodeDao(final NodeDao dao) {
        m_nodeDao = dao;
    }

}
