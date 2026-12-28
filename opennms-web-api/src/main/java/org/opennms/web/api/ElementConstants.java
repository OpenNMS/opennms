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
package org.opennms.web.api;

import org.opennms.netmgt.model.WebUiUrls;

/**
 * Shared constants and builders for links to network element pages. The Vue page links come from
 * {@link WebUiUrls} in opennms-model, which the resource types in opennms-dao use too; they stay
 * here because JSPs and other web code refer to them by these names.
 */
public final class ElementConstants {

    /**
     * The Vue node detail page. Callers append a node id or foreignSource:foreignId.
     * It is a hash route, so it takes no query parameters. It is relative to the
     * webapp context root (the pages' {@code <base href>}).
     * <p>
     * As a compile-time constant, its value is copied into every class that uses it. A change
     * takes effect only once those classes are rebuilt, which matters for plugins built
     * outside this repository.
     */
    public static final String NODE_DETAILS_URI = WebUiUrls.NODE_DETAILS_URI;

    /**
     * The Vue node list page, relative to the webapp context root. It is a compile-time constant,
     * as {@link #NODE_DETAILS_URI} is.
     */
    public static final String NODE_LIST_URI = WebUiUrls.NODE_LIST_URI;

    /**
     * The Vue page that finds an IP interface by its database id and replaces itself with the
     * interface's page. Callers append the id, or use {@link #ipInterfaceByIdUri}. Relative to the
     * webapp context root, as {@link #NODE_DETAILS_URI} is.
     */
    public static final String IP_INTERFACE_BY_ID_URI = WebUiUrls.IP_INTERFACE_BY_ID_URI;

    /**
     * The Vue IP interface page: {@code ui/index.html#/node/<node>/interface/<address>}, relative to
     * the webapp context root. See {@link WebUiUrls#ipInterfaceUri}.
     *
     * @param node the node id or {@code foreignSource:foreignId}; not null
     * @param ipAddress the interface's address as stored, with an IPv6 scope if it has one; not null
     */
    public static String ipInterfaceUri(final String node, final String ipAddress) {
        return WebUiUrls.ipInterfaceUri(node, ipAddress);
    }

    /**
     * The Vue SNMP interface page: {@code ui/index.html#/node/<node>/snmpinterface/<ifIndex>},
     * relative to the webapp context root. See {@link WebUiUrls#snmpInterfaceUri}.
     *
     * @param node the node id or {@code foreignSource:foreignId}; not null
     * @param ifIndex not null
     */
    public static String snmpInterfaceUri(final String node, final String ifIndex) {
        return WebUiUrls.snmpInterfaceUri(node, ifIndex);
    }

    /**
     * The Vue node page for a node id or {@code foreignSource:foreignId}. See
     * {@link WebUiUrls#nodeDetailsUri}.
     *
     * @param node not null
     */
    public static String nodeDetailsUri(final String node) {
        return WebUiUrls.nodeDetailsUri(node);
    }

    /**
     * {@link #IP_INTERFACE_BY_ID_URI} for an id as a caller sent it. See
     * {@link WebUiUrls#ipInterfaceByIdUri}.
     *
     * @param ipInterfaceId not null
     */
    public static String ipInterfaceByIdUri(final String ipInterfaceId) {
        return WebUiUrls.ipInterfaceByIdUri(ipInterfaceId);
    }

    private ElementConstants() {
    }
}
