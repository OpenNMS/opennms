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
import java.util.function.Function;

import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.cxf.jaxrs.ext.search.ConditionType;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.core.utils.IplikeSqlTranslator;
import org.opennms.web.api.InterfaceAddresses;

/**
 * {@link CriteriaBehavior} for a FIQL filter on an IP address property, of the root alias or of a joined
 * one. It applies to the property its query term names, so one instance serves any of them.
 * <ul>
 * <li>A literal IPv6 address with a numeric scope matches only that scope: {@code fe80::1%5}. Without a
 * scope, or with {@code %0}, which Java reads as none, it matches every scope: {@code fe80::1} also finds
 * {@code fe80::1%5}. Any textual form works.</li>
 * <li>A literal IPv4 address is compared exactly.</li>
 * <li>Anything else is an {@code iplike} pattern: {@code 192.168.*.*}, {@code 10.0.0.1-5} or
 * {@code fe80:*:*:*:*:*:*:1%5}. One that can match no address, such as a host name, is refused with
 * status 400: a mistake should not look like an empty result, and with {@code !=} it would match every row,
 * also for the bulk updates and deletes that use the same filter.</li>
 * </ul>
 * With {@code !=}, rows that have no address are kept. The ordering operators take a literal, and compare
 * the address as the text it is stored as.
 */
public class IpAddressFilterCriteriaBehavior extends CriteriaBehavior<String> {

    public IpAddressFilterCriteriaBehavior() {
        super(Function.identity());
        // The restriction is added in beforeVisit, never as the default property restriction.
        setSkipPropertyByDefault(true);
    }

    /** Not supported: the restriction needs the property, so call the overload that takes it. */
    @Override
    public void beforeVisit(final CriteriaBuilder b, final Object v, final ConditionType c, final boolean w) {
        throw new UnsupportedOperationException("An IP address filter needs the property it applies to.");
    }

    @Override
    public void beforeVisit(final CriteriaBuilder b, final String property, final Object v, final ConditionType c, final boolean w) {
        final String value = (String) v;
        if (value != null && (c == ConditionType.EQUALS || c == ConditionType.NOT_EQUALS)) {
            checkCanMatch(property, value, w);
        }
        switch (c) {
            case EQUALS:
                if (value == null) {
                    b.isNull(property);
                } else if (isExactLiteral(value, w)) {
                    b.eq(property, literal(value, w));
                } else {
                    b.iplikeProperty(property, iplikeRule(value, w));
                }
                break;
            case NOT_EQUALS:
                if (value == null) {
                    b.isNotNull(property);
                } else {
                    b.or(isExactLiteral(value, w)
                                    ? Restrictions.ne(property, literal(value, w))
                                    : Restrictions.not(Restrictions.iplikeProperty(property, iplikeRule(value, w))),
                            Restrictions.isNull(property));
                }
                break;
            case LESS_THAN:
                b.lt(property, orderedLiteral(property, value, w));
                break;
            case LESS_OR_EQUALS:
                b.le(property, orderedLiteral(property, value, w));
                break;
            case GREATER_THAN:
                b.gt(property, orderedLiteral(property, value, w));
                break;
            case GREATER_OR_EQUALS:
                b.ge(property, orderedLiteral(property, value, w));
                break;
            default:
                throw new IllegalArgumentException("Illegal condition type for an IP address expression: " + c);
        }
    }

    /** @throws WebApplicationException with status 400 when the value is not a literal address */
    static InetAddress orderedLiteral(final String property, final String value, final boolean wildcard) {
        final InetAddress literal = value == null ? null : literal(value, wildcard);
        if (literal == null) {
            throw badRequest("Ordering by '" + property + "' needs a literal IP address.");
        }
        return literal;
    }

    /**
     * Refuses a value that is neither a literal address nor a pattern some address can match, such as a host
     * name or {@code 10.0.0.300}.
     *
     * @throws WebApplicationException with status 400
     */
    static void checkCanMatch(final String property, final String value, final boolean wildcard) {
        if (literal(value, wildcard) == null && !IplikeSqlTranslator.canMatch(iplikePattern(value, wildcard))) {
            throw badRequest("Filtering by '" + property + "' needs an IP address or a valid IPLIKE pattern.");
        }
    }

    static WebApplicationException badRequest(final String message) {
        return new WebApplicationException(Response.status(Response.Status.BAD_REQUEST)
                .type(MediaType.TEXT_PLAIN)
                .entity(message)
                .build());
    }

    /**
     * Whether a value names one stored address, to compare for equality: an IPv4 address, or an IPv6 one
     * with a scope. An IPv6 address without a scope is not one, as it matches every scope.
     */
    public static boolean isExactLiteral(final String value, final boolean wildcard) {
        final InetAddress literal = literal(value, wildcard);
        return literal != null && !(literal instanceof Inet6Address a6 && a6.getScopeId() == 0);
    }

    /**
     * The {@code iplike} rule that matches what a value does. A literal is put in full form, as
     * {@code iplike} needs; one without a scope matches every scope there.
     */
    public static String iplikeRule(final String value, final boolean wildcard) {
        final InetAddress literal = literal(value, wildcard);
        return literal != null ? InetAddressUtils.str(literal) : iplikePattern(value, wildcard);
    }

    /**
     * The address a value names, or null when it is a pattern. A value with a FIQL wildcard is always
     * a pattern. A host name is a pattern too: it is never resolved through DNS.
     */
    public static InetAddress literal(final String value, final boolean wildcard) {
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
