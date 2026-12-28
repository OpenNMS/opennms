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
package org.opennms.netmgt.model;

import com.google.common.net.UrlEscapers;

/**
 * Links to the Vue web UI's node, IP interface and SNMP interface pages, relative to the webapp context root (the
 * pages' {@code <base href>}). They are in opennms-model, although they are about the UI, because
 * opennms-dao and opennms-web-api both depend on it and opennms-dao cannot depend on opennms-web-api.
 * So the resource types in opennms-dao and the web modules (through
 * {@code org.opennms.web.api.ElementConstants}) build the same links.
 * <p>
 * Each part a caller passes in is one path segment of the hash route, so reserved characters are
 * escaped: a scoped IPv6 address's {@code %} becomes {@code %25}, which the Vue router decodes back,
 * and a {@code /} in a foreign id becomes {@code %2F}. {@code :} is legal in a segment and stays.
 */
public final class WebUiUrls {

    /**
     * The Vue node detail page. Callers append a node id or foreignSource:foreignId, or use
     * {@link #nodeDetailsUri}. It is a hash route, so it takes no query parameters.
     * <p>
     * As a compile-time constant, its value is copied into every class that uses it. A change
     * takes effect only once those classes are rebuilt, which matters for plugins built
     * outside this repository.
     */
    public static final String NODE_DETAILS_URI = "ui/index.html#/node/";

    /** The Vue node list page. It is a compile-time constant, as {@link #NODE_DETAILS_URI} is. */
    public static final String NODE_LIST_URI = "ui/index.html#/nodes";

    /**
     * The Vue page that finds an IP interface by its database id and replaces itself with the
     * interface's page. Callers append the id, or use {@link #ipInterfaceByIdUri}.
     */
    public static final String IP_INTERFACE_BY_ID_URI = "ui/index.html#/interface/";

    /**
     * The Vue IP interface page: {@code ui/index.html#/node/<node>/interface/<address>}.
     *
     * @param node the node id or {@code foreignSource:foreignId}; not null
     * @param ipAddress the interface's address as stored, with an IPv6 scope if it has one; not null
     */
    public static String ipInterfaceUri(final String node, final String ipAddress) {
        return nodeDetailsUri(node) + "/interface/" + segment(ipAddress);
    }

    /**
     * The Vue SNMP interface page: {@code ui/index.html#/node/<node>/snmpinterface/<ifIndex>}.
     *
     * @param node the node id or {@code foreignSource:foreignId}; not null
     * @param ifIndex not null
     */
    public static String snmpInterfaceUri(final String node, final String ifIndex) {
        return nodeDetailsUri(node) + "/snmpinterface/" + segment(ifIndex);
    }

    /**
     * The Vue node page for a node id or {@code foreignSource:foreignId}.
     *
     * @param node not null
     */
    public static String nodeDetailsUri(final String node) {
        return NODE_DETAILS_URI + segment(node);
    }

    /**
     * {@link #IP_INTERFACE_BY_ID_URI} for an id as a caller sent it. An id that is not a number
     * reaches the Vue page, which says it is invalid.
     *
     * @param ipInterfaceId not null
     */
    public static String ipInterfaceByIdUri(final String ipInterfaceId) {
        return IP_INTERFACE_BY_ID_URI + segment(ipInterfaceId);
    }

    private static String segment(final String value) {
        return UrlEscapers.urlPathSegmentEscaper().escape(value);
    }

    private WebUiUrls() {
    }
}
