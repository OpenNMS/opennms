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

import java.net.InetAddress;
import java.util.function.Function;

import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.web.api.InterfaceAddresses;

/**
 * {@link CriteriaBehavior} for a FIQL filter on an IP address property of the root alias.
 * <ul>
 * <li>A literal address (IPv4, or IPv6 in any textual form with an optional numeric scope) follows
 * the rule of {@link IpAddressRestrictions}: {@code fe80::1%5} matches only scope 5, and
 * {@code fe80::1} matches every scope.</li>
 * <li>Anything else is an {@code iplike} pattern on the SQL column, as before: {@code 192.168.*.*},
 * {@code 10.0.0.1-5}, or {@code fe80:*:*:*:*:*:*:1}, which matches every scope.</li>
 * </ul>
 * With {@code !=}, rows that have no address are kept, for a literal as for a pattern.
 * <p>
 * The {@code iplike} restriction names the column of the root alias directly (see
 * {@link CriteriaBuilder#iplike}), so this behaviour works only on root-alias properties.
 */
public class IpAddressFilterCriteriaBehavior extends CriteriaBehavior<String> {

    /**
     * @param property the property of the root alias, compared to a literal address
     * @param column the SQL column of that property, for {@code iplike}
     */
    public IpAddressFilterCriteriaBehavior(final String property, final String column) {
        super(property, Function.identity(), (b, v, c, w) -> {
            final String value = (String) v;
            final InetAddress literal = value == null ? null : literal(value, w);
            switch (c) {
                case EQUALS:
                    if (value == null) {
                        b.isNull(property);
                    } else if (literal != null && IpAddressRestrictions.matchesEveryScope(literal)) {
                        // iplike ignores a stored scope when the rule has none, and in full form it
                        // becomes a native inet comparison that an index on the column answers
                        b.iplike(column, InetAddressUtils.str(literal));
                    } else if (literal != null) {
                        b.eq(property, literal);
                    } else {
                        b.iplike(column, iplikePattern(value, w));
                    }
                    break;
                case NOT_EQUALS:
                    if (value == null) {
                        b.isNotNull(property);
                    } else if (literal != null && IpAddressRestrictions.matchesEveryScope(literal)) {
                        b.not().iplike(column, InetAddressUtils.str(literal));
                    } else if (literal != null) {
                        // As NOT iplike() does, and as the search visitor's != does: rows with no
                        // address are kept.
                        b.or(Restrictions.ne(property, literal), Restrictions.isNull(property));
                    } else {
                        b.not().iplike(column, iplikePattern(value, w));
                    }
                    break;
                default:
                    throw new IllegalArgumentException("Illegal condition type for an IP address expression: " + c);
            }
        });
        // The restriction is added in beforeVisit, never as the default property restriction.
        setSkipPropertyByDefault(true);
    }

    /**
     * The address a value names, or null when it is a pattern. A value with a FIQL wildcard is always
     * a pattern. A host name is a pattern too: it is never resolved through DNS.
     */
    static InetAddress literal(final String value, final boolean wildcard) {
        if (wildcard) {
            return null;
        }
        try {
            return InterfaceAddresses.parseLiteral(value);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The {@code iplike} rule for a value as the search visitor hands it over. A value with a FIQL
     * wildcard has had each {@code *} turned into {@code %}, and each {@code %}, {@code _} and
     * {@code \} that was already there escaped with a {@code \}: so an unescaped {@code %} is a
     * {@code *} again, and an escaped one is a scope's {@code %}. A value with no wildcard is
     * unchanged.
     */
    static String iplikePattern(final String value, final boolean wildcard) {
        if (!wildcard) {
            return value;
        }
        final StringBuilder pattern = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            final char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()) {
                pattern.append(value.charAt(++i));
            } else if (ch == '%') {
                pattern.append('*');
            } else {
                pattern.append(ch);
            }
        }
        return pattern.toString();
    }
}
