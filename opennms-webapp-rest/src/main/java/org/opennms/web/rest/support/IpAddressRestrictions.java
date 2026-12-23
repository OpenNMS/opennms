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

import org.opennms.core.criteria.restrictions.Restriction;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.utils.InetAddressUtils;

/**
 * What a literal IP address in a FIQL filter matches, the same for every IP address property: an IPv6
 * scope narrows, and no scope means any scope. {@code fe80::1%5} matches only the address stored with
 * scope 5, while {@code fe80::1} (or {@code fe80::1%0}, which Java reads as no scope) matches it on
 * every scope and on none. An IPv4 address is matched exactly.
 * <p>
 * These restrictions name a mapped property, so they work on a joined property too, where
 * {@code iplike} can't be used. {@link IpAddressFilterCriteriaBehavior} applies the same rule to a
 * property of the root alias.
 */
public final class IpAddressRestrictions {

    private IpAddressRestrictions() {
    }

    /** Whether the address is IPv6 with no scope, and so matches the stored address on every scope. */
    static boolean matchesEveryScope(final InetAddress address) {
        return address instanceof Inet6Address a6 && a6.getScopeId() == 0;
    }

    /** The rows whose property is this address. */
    public static Restriction matches(final String property, final InetAddress address) {
        return matchesEveryScope(address)
                ? Restrictions.like(property, everyScopePattern(address))
                : Restrictions.eq(property, address);
    }

    /** The other rows, those with no address included, as {@code !=} does on any property. */
    public static Restriction excludes(final String property, final InetAddress address) {
        return Restrictions.or(
                matchesEveryScope(address)
                        ? Restrictions.not(Restrictions.like(property, everyScopePattern(address)))
                        : Restrictions.ne(property, address),
                Restrictions.isNull(property));
    }

    /**
     * An IPv6 address is stored in full form, always 39 characters, followed by {@code %scope} when it
     * has one. So only the address itself, on any scope or none, starts with its own full form.
     */
    private static String everyScopePattern(final InetAddress address) {
        return InetAddressUtils.str(address) + "%";
    }
}
