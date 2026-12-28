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
package org.opennms.web.element;

import java.io.IOException;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.opennms.web.api.ElementConstants;
import org.opennms.web.api.Util;

/**
 * Serves the legacy SNMP interface page URL,
 * {@code element/snmpinterface.jsp?node=<id|foreignSource:foreignId>&ifindex=<ifIndex>}, as a redirect to
 * the Vue SNMP interface page. Without an ifIndex it goes to the node, and without a node to the node
 * list.
 * <p>
 * Keep this URL, as for {@link IpInterfaceRedirectServlet}: links outside the web UI use it.
 * <p>
 * Nothing is looked up here, as in {@link NodeDetailsRedirectServlet}. The Vue page resolves a foreign
 * id and shows its own "invalid" and "not found" states.
 */
public class SnmpInterfaceRedirectServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    // GET only (HEAD comes with it): nothing posts to this URL, so a POST gets HttpServlet's 405.
    @Override
    protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
        final String target = getTargetPath(request.getParameter("node"), request.getParameter("ifindex"));
        response.sendRedirect(Util.calculateUrlBase(request, target));
    }

    static String getTargetPath(final String node, final String ifIndex) {
        if (present(node) && present(ifIndex)) {
            return ElementConstants.snmpInterfaceUri(node, ifIndex);
        }
        if (present(node)) {
            return ElementConstants.nodeDetailsUri(node);
        }
        return ElementConstants.NODE_LIST_URI;
    }

    private static boolean present(final String value) {
        return value != null && !value.isBlank();
    }
}
