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
 * Serves the legacy IP interface page URL as a redirect to the Vue IP interface page:
 * <ul>
 * <li>{@code element/interface.jsp?node=<id|foreignSource:foreignId>&intf=<address>} goes to the
 * interface's page;</li>
 * <li>{@code element/interface.jsp?ipinterfaceid=<id>} goes to the Vue page that finds the interface by
 * its id and replaces itself with the interface's page. It wins over {@code node} and {@code intf},
 * as it did on the JSP.</li>
 * </ul>
 * Without an address it goes to the node, and without a node to the node list.
 * <p>
 * Keep this URL. Links outside the web UI use it: RSS, emails, chat, bookmarks and the event text
 * stored in the database. It also needs no {@code #fragment}, which the browser does not send to
 * the server, so a client that is not a browser can follow it.
 * <p>
 * Nothing is looked up here, as in {@link NodeDetailsRedirectServlet}. The Vue pages resolve a foreign
 * id and show their own "invalid" and "not found" states.
 */
public class IpInterfaceRedirectServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    // GET only (HEAD comes with it): nothing posts to this URL, so a POST gets HttpServlet's 405.
    @Override
    protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
        final String target = getTargetPath(request.getParameter("ipinterfaceid"), request.getParameter("node"), request.getParameter("intf"));
        response.sendRedirect(Util.calculateUrlBase(request, target));
    }

    static String getTargetPath(final String ipInterfaceId, final String node, final String intf) {
        if (present(ipInterfaceId)) {
            return ElementConstants.ipInterfaceByIdUri(ipInterfaceId);
        }
        if (present(node) && present(intf)) {
            return ElementConstants.ipInterfaceUri(node, intf);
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
