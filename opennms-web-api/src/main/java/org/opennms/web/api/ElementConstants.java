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

import com.google.common.net.UrlEscapers;

/**
 * Shared constants and builders for links to network element pages.
 */
public final class ElementConstants {

    /**
     * The Vue node detail page. Callers append a node id or foreignSource:foreignId.
     * It is a hash route, so it takes no query parameters. It is relative to the
     * webapp context root (the pages' {@code <base href>}).
     * <p>
     * As a compile-time constant, its value is copied into every class that uses it. A change
     * takes effect only once those classes are rebuilt, which matters for plugins built
     * outside this repository. {@code NodeResourceType} in opennms-dao keeps its own copy.
     */
    public static final String NODE_DETAILS_URI = "ui/index.html#/node/";

    /**
     * The Vue node list page, relative to the webapp context root. It is a compile-time constant,
     * as {@link #NODE_DETAILS_URI} is.
     */
    public static final String NODE_LIST_URI = "ui/index.html#/nodes";

    /**
     * The Vue page that finds an IP interface by its database id and replaces itself with the
     * interface's page. Callers append the id, or use {@link #ipInterfaceByIdUri}. Relative to the webapp context root, as
     * {@link #NODE_DETAILS_URI} is. {@code NodeResourceType} in opennms-dao keeps its own copy.
     */
    public static final String IP_INTERFACE_BY_ID_URI = "ui/index.html#/interface/";

    /**
     * The Vue IP interface page: {@code ui/index.html#/node/<node>/interface/<address>}, relative to
     * the webapp context root. Each part is one path segment of the hash route, so reserved
     * characters are escaped: a scoped IPv6 address's {@code %} becomes {@code %25}, which the Vue
     * router decodes back. {@code :} is legal in a segment and stays.
     * {@code NodeResourceType.ipInterfaceLink} in opennms-dao builds the same link.
     *
     * @param node the node id or {@code foreignSource:foreignId}; not null
     * @param ipAddress the interface's address as stored, with an IPv6 scope if it has one; not null
     */
    public static String ipInterfaceUri(final String node, final String ipAddress) {
        return nodeDetailsUri(node) + "/interface/" + segment(ipAddress);
    }

    /**
     * The Vue node page for a node id or {@code foreignSource:foreignId}, escaped as one path segment
     * as {@link #ipInterfaceUri} escapes it.
     *
     * @param node not null
     */
    public static String nodeDetailsUri(final String node) {
        return NODE_DETAILS_URI + segment(node);
    }

    /**
     * {@link #IP_INTERFACE_BY_ID_URI} for an id as a caller sent it, escaped as one path segment. An id
     * that is not a number reaches the Vue page, which says it is invalid.
     *
     * @param ipInterfaceId not null
     */
    public static String ipInterfaceByIdUri(final String ipInterfaceId) {
        return IP_INTERFACE_BY_ID_URI + segment(ipInterfaceId);
    }

    private static String segment(final String value) {
        return UrlEscapers.urlPathSegmentEscaper().escape(value);
    }

    private ElementConstants() {
    }
}
