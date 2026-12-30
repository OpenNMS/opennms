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

import java.io.Serializable;
import java.net.InetAddress;

import javax.ws.rs.core.Response.Status;
import javax.ws.rs.core.UriInfo;

import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.web.api.InterfaceAddresses;
import org.opennms.web.rest.support.Aliases;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Abstract Web Service using REST for entities that depend on OnmsNode.
 *
 * @author <a href="agalue@opennms.org">Alejandro Galue</a>
 */
public abstract class AbstractNodeDependentRestService<T,Q,K extends Serializable,I extends Serializable> extends AbstractDaoRestService<T,Q,K,I> {

    @Autowired
    protected NodeDao m_nodeDao;

    protected void updateCriteria(final UriInfo uriInfo, final CriteriaBuilder builder) {
        builder.alias("node", Aliases.node.toString());
        final String nodeCriteria = getNodeCriteria(uriInfo);
        if (nodeCriteria.contains(":")) {
            String[] parts = nodeCriteria.split(":");
            builder.eq("node.foreignSource", parts[0]);
            builder.eq("node.foreignId", parts[1]);
        } else {
            builder.eq("node.id", Integer.parseInt(nodeCriteria));
        }
    }

    protected OnmsNode getNode(final UriInfo uriInfo) {
        final String lookupCriteria = getNodeCriteria(uriInfo);
        return m_nodeDao.get(lookupCriteria);
    }

    /**
     * The node's interface named by an {@code {ipAddress}} path value, looked up in the order every
     * interface endpoint uses: the address is checked before anything is read, then the node is looked
     * up, then the interface with exactly that address and IPv6 scope ({@link org.opennms.web.api.InterfaceAddresses#findInterface}).
     *
     * @return the interface, or null when the node does not exist or has no interface with that address;
     *     the caller answers that with its own status
     * @throws javax.ws.rs.WebApplicationException 400 when the value is not a literal address, or its
     *     IPv6 scope is not a numeric interface index; 404 naming the scopes when an unscoped IPv6
     *     address matches several interfaces
     */
    protected OnmsIpInterface findInterface(final UriInfo uriInfo, final String ipAddress) {
        return findInterface(uriInfo, ipAddress, Status.NOT_FOUND);
    }

    /**
     * As {@link #findInterface(UriInfo, String)}, for a caller whose not-found status is not 404.
     *
     * @param ambiguousStatus the status to answer an unscoped IPv6 address that matches several
     *     interfaces with, which should be the caller's own not-found status; null to return null instead
     */
    protected OnmsIpInterface findInterface(final UriInfo uriInfo, final String ipAddress, final Status ambiguousStatus) {
        final InetAddress address = parseAddress(ipAddress);
        final OnmsNode node = getNode(uriInfo);
        if (node == null) {
            return null;
        }
        final OnmsIpInterface iface = InterfaceAddresses.findInterface(node, address);
        if (iface == null && ambiguousStatus != null) {
            final String ambiguity = InterfaceAddresses.ambiguity(node, address, ipAddress, getNodeCriteria(uriInfo));
            if (ambiguity != null) {
                throw getException(ambiguousStatus, ambiguity);
            }
        }
        return iface;
    }

    /**
     * Parses an {@code {ipAddress}} path segment as a literal address, answering anything else with 400.
     */
    protected static InetAddress parseAddress(final String ipAddress) {
        try {
            return InterfaceAddresses.parseLiteral(ipAddress);
        } catch (final IllegalArgumentException e) {
            throw getException(Status.BAD_REQUEST, e.getMessage());
        }
    }

    protected String getNodeCriteria(final UriInfo uriInfo) {
        return uriInfo.getPathSegments(true).get(1).getPath();
    }

}
