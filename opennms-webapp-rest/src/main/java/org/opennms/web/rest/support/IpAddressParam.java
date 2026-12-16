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
package org.opennms.web.rest.support;

/**
 * The OpenAPI wording for an IP address supplied in a request. {@link org.opennms.web.api.InterfaceAddresses}
 * parses the address and finds the interface.
 */
public final class IpAddressParam {

    /** OpenAPI description of an {@code ipAddress} path parameter that names an interface. */
    public static final String PATH_DESCRIPTION = "Literal IPv4 or IPv6 address of the interface. An IPv6 scope id must be the "
            + "numeric interface index, such as `%5`; send its `%` as `%25`. The scope is part of the address: "
            + "`fe80::1%6` does not match an interface stored as `fe80::1%5`. An IPv6 address sent without a scope, "
            + "or with `%0`, matches the node's only interface with that address; when several interfaces share it, "
            + "it matches none of them and the answer names their scopes.";

    /** OpenAPI description of the 400 for an {@code ipAddress} path parameter that is not a literal address. */
    public static final String MALFORMED_DESCRIPTION = "The address is not a literal IPv4 or IPv6 address, or an IPv6 scope id "
            + "is not a numeric interface index.";

    private IpAddressParam() {
    }
}
