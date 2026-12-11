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

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;

import com.google.common.net.InetAddresses;

/**
 * Parses an IP address supplied in a request: a path segment or a query parameter.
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

    private static final Pattern NUMERIC_SCOPE = Pattern.compile("[0-9]{1,9}");

    private IpAddressParam() {
    }

    /**
     * A literal IPv4 or IPv6 address, an IPv6 one optionally with a {@code %scope} suffix, parsed the
     * way OpenNMS stores interface addresses ({@link InetAddressUtils#addr}), so the result equals
     * the stored address whatever textual form the caller used (compressed or full IPv6).
     * <p>
     * The address part is checked to be a literal first: {@code InetAddressUtils.addr} would resolve
     * a host name through DNS. A scope must be a numeric interface index ({@code %5}): Java would
     * resolve a scope name ({@code %eth0}) against the OpenNMS server's own network interfaces, while
     * OpenNMS stores the monitored device's index.
     *
     * @throws IllegalArgumentException when the value is blank, not a literal address, a scope suffix
     *     is put on an IPv4 address, or a scope is not a numeric interface index
     */
    public static InetAddress parseLiteral(final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("IP address must not be empty.");
        }
        final String trimmed = value.trim();
        final int scope = trimmed.indexOf('%');
        final String address = scope < 0 ? trimmed : trimmed.substring(0, scope);
        if (!InetAddresses.isInetAddress(address) || (scope >= 0 && !address.contains(":"))) {
            throw new IllegalArgumentException("Not a literal IP address: " + trimmed);
        }
        if (scope >= 0 && !NUMERIC_SCOPE.matcher(trimmed.substring(scope + 1)).matches()) {
            throw new IllegalArgumentException("An IPv6 scope must be a numeric interface index, such as %5: " + trimmed);
        }
        return InetAddressUtils.addr(trimmed);
    }

    /**
     * Whether two addresses are the same interface address. Unlike {@link InetAddress#equals}, an IPv6
     * scope id counts: a router can carry the same link-local address on several interfaces, told
     * apart only by scope, and OpenNMS stores each with its own {@code %scope}.
     */
    public static boolean sameAddress(final InetAddress a, final InetAddress b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (!a.equals(b)) {
            return false;
        }
        if (a instanceof Inet6Address a6 && b instanceof Inet6Address b6) {
            return a6.getScopeId() == b6.getScopeId();
        }
        return true;
    }

    /**
     * The node's interface with exactly this address ({@link #sameAddress}). Failing that, for an IPv6
     * address sent without a scope, the node's only interface with that address on some scope; when
     * several share it, none ({@link #ambiguity} says why). Use this, not
     * {@link OnmsNode#getIpInterfaceByIpAddress}, which ignores the IPv6 scope id and returns whichever
     * equal address it meets first.
     */
    public static OnmsIpInterface findInterface(final OnmsNode node, final InetAddress address) {
        for (final OnmsIpInterface iface : node.getIpInterfaces()) {
            if (sameAddress(address, iface.getIpAddress())) {
                return iface;
            }
        }
        final List<OnmsIpInterface> candidates = unscopedMatches(node, address);
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    /**
     * For an IPv6 address without a scope, the node's interfaces with that address on any scope. Empty
     * for IPv4 and for a scoped address, which never fall back. Java reads {@code %0} as no scope, and no
     * interface has index 0, so {@code %0} falls back too.
     */
    public static List<OnmsIpInterface> unscopedMatches(final OnmsNode node, final InetAddress address) {
        if (!(address instanceof Inet6Address requested) || requested.getScopeId() != 0) {
            return List.of();
        }
        return node.getIpInterfaces().stream()
                .filter(iface -> iface.getIpAddress() instanceof Inet6Address && requested.equals(iface.getIpAddress()))
                .toList();
    }

    /**
     * Why {@link #findInterface} found nothing, when the reason is that an unscoped IPv6 address matches
     * several interfaces; null otherwise.
     *
     * @param requested the address as the caller sent it
     * @param nodeName how the caller named the node
     */
    public static String ambiguity(final OnmsNode node, final InetAddress address, final String requested, final String nodeName) {
        final List<OnmsIpInterface> candidates = unscopedMatches(node, address);
        return candidates.size() > 1 ? ambiguousMessage(requested, nodeName, candidates) : null;
    }

    /** The answer for an unscoped IPv6 address that several of a node's interfaces share. */
    public static String ambiguousMessage(final String requested, final String nodeName, final List<OnmsIpInterface> candidates) {
        final String addresses = candidates.stream()
                .map(iface -> InetAddressUtils.str(iface.getIpAddress()))
                .sorted()
                .collect(Collectors.joining(", "));
        return requested + " matches " + candidates.size() + " interfaces of node " + nodeName + " (" + addresses
                + "). Add the scope to name one, sending its % as %25.";
    }
}
