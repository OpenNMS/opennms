<%--

    Licensed to The OpenNMS Group, Inc (TOG) under one or more
    contributor license agreements.  See the LICENSE.md file
    distributed with this work for additional information
    regarding copyright ownership.

    TOG licenses this file to You under the GNU Affero General
    Public License Version 3 (the "License") or (at your option)
    any later version.  You may not use this file except in
    compliance with the License.  You may obtain a copy of the
    License at:

         https://www.gnu.org/licenses/agpl-3.0.txt

    Unless required by applicable law or agreed to in writing,
    software distributed under the License is distributed on an
    "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
    either express or implied.  See the License for the specific
    language governing permissions and limitations under the
    License.

--%>
<%@page language="java"
        contentType="text/html"
        session="true"
        import="
            java.net.InetAddress,
            java.util.*,
            org.opennms.web.api.Authentication,
            org.opennms.web.api.InterfaceAddresses,
            org.opennms.web.element.*,
            org.opennms.netmgt.model.OnmsMetaData,
            org.opennms.core.utils.InetAddressUtils,
            org.opennms.core.utils.WebSecurityUtils,
            org.opennms.netmgt.model.OnmsIpInterface,
            org.opennms.netmgt.model.OnmsNode"
%>

<%@taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c" %>
<%@taglib uri="http://java.sun.com/jsp/jstl/functions" prefix="fn" %>

<%
    final String nodeParam = request.getParameter("node");
    final String ipAddr = request.getParameter("ipAddr");

    final String shownAddr = ipAddr == null ? "" : ipAddr;

    // The node by id or foreignSource:foreignId, as the other node pages take it. NodeDao.get(String) throws
    // on a value that is neither, which is a node that does not exist. (WebSecurityUtils.safeParseInt would
    // read "FS:1" as node 1 and show another node's interface.)
    OnmsNode node = null;
    if (nodeParam != null && !nodeParam.isBlank()) {
        try {
            node = NetworkElementFactory.getInstance(getServletContext()).getNode(nodeParam.trim());
        } catch (final NumberFormatException | IndexOutOfBoundsException e) {
            node = null;
        }
    }
    final String nodeId = node == null ? null : String.valueOf(node.getId());

    // The interface by its full address: an IPv6 scope counts (OnmsNode.getIpInterfaceByIpAddress ignores it,
    // so fe80::1%6 could show fe80::1%5's metadata). An unscoped IPv6 address falls back to the node's only
    // interface with it, as the REST API does.
    OnmsIpInterface entity = null;
    String problem = null;
    if (node == null) {
        problem = nodeParam == null || nodeParam.isBlank() ? "No node was given." : "Node '" + nodeParam + "' not found.";
    } else {
        InetAddress address = null;
        try {
            address = InterfaceAddresses.parseLiteral(ipAddr);
        } catch (final IllegalArgumentException e) {
            problem = "'" + shownAddr + "' is not a valid IP address.";
        }
        if (address != null) {
            entity = InterfaceAddresses.findInterface(node, address);
            if (entity == null) {
                final String ambiguity = InterfaceAddresses.ambiguity(node, address, ipAddr, nodeId,
                        "Open the interface from the node's page to choose one.");
                problem = ambiguity != null ? ambiguity : "Node " + nodeId + " has no interface '" + shownAddr + "'.";
            }
        }
    }
%>

<%@ page import="org.opennms.web.utils.Bootstrap" %>
<%@ page import="org.opennms.web.api.ElementConstants" %>
<% Bootstrap.with(pageContext)
          .headTitleText(shownAddr)
          .headTitle("Meta-Data")
          .breadcrumb("Search", "ui/index.html#/inventory-search")
          .breadcrumb("Node", nodeId == null ? ElementConstants.NODE_LIST_URI : ElementConstants.nodeDetailsUri(nodeId))
          .breadcrumbText("Interface", entity == null
                  ? (nodeId == null ? ElementConstants.NODE_LIST_URI : ElementConstants.nodeDetailsUri(nodeId))
                  : ElementConstants.ipInterfaceUri(nodeId, InetAddressUtils.str(entity.getIpAddress())))
          .breadcrumb("Meta-Data")
          .build(request);
%>
<jsp:directive.include file="/includes/bootstrap.jsp" />

<h4>Meta-Data for Interface: <strong><%= WebSecurityUtils.sanitizeString(shownAddr) %></strong></h4>

<div class="row">
    <div class="col-md-12">
        <% if (entity == null) { %>
        <strong><%= WebSecurityUtils.sanitizeString(problem) %></strong><br/><br/>
        <% } else {
            final Map<String, Map<String, String>> metaData = new TreeMap<>();
            
            for(final OnmsMetaData onmsNodeMetaData : entity.getMetaData()) {
                metaData.putIfAbsent(onmsNodeMetaData.getContext(), new TreeMap<String, String>());
                metaData.get(onmsNodeMetaData.getContext()).put(onmsNodeMetaData.getKey(), onmsNodeMetaData.getValue());
            }

            if (metaData.size()>0) {
        %>
        <div class="card-columns mb-3">
        <%
                for(final Map.Entry<String, Map<String, String>> entry1 : metaData.entrySet()) {
        %>
            <div class="card">
                <div class="card-header">
                    Context <strong><%= WebSecurityUtils.sanitizeString(entry1.getKey()) %></strong>
                </div>
                <!-- general info box -->
                <div class="card-body p-0">
                    <table class="table table-sm table-striped mb-0">
                <%
                            for(final Map.Entry<String, String> entry2 : entry1.getValue().entrySet()) {
                                String value = entry2.getValue();

                                if (!request.isUserInRole(Authentication.ROLE_ADMIN) && entry2.getKey().matches(".*([pP]assword|[sS]ecret).*")) {
                                    value = "***";
                                }
                %>
                        <tr>
                            <th style="width:auto;-webkit-hyphens: auto; -moz-hyphens: auto; -ms-hyphens: auto;"><%= WebSecurityUtils.sanitizeString(entry2.getKey()) %></th>
                            <td><%= WebSecurityUtils.sanitizeString(value) %></td>
                        </tr>
                <%
                            }
                %>
                    </table>
                </div>
            </div> <!-- panel -->
        <%
                }
        %>
        </div> <!-- card-columns -->
        <%
            } else {
        %>
        <strong>No Meta-Data available for this interface.</strong><br/><br/>
        <%
            }
          }
        %>
    </div> <!-- col -->
</div> <!-- row -->

<jsp:include page="/includes/bootstrap-footer.jsp" flush="false" />
