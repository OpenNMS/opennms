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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import javax.ws.rs.WebApplicationException;

import org.apache.cxf.jaxrs.ext.search.ConditionType;
import org.apache.cxf.jaxrs.ext.search.SearchUtils;
import org.junit.Test;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.model.OnmsIpInterface;

public class IpAddressFilterCriteriaBehaviorTest {

    /** The value as the search visitor hands it over: CXF rewrites it only when it has a FIQL '*'. */
    private static String visited(final String fiqlValue) {
        return SearchUtils.containsWildcard(fiqlValue) ? SearchUtils.toSqlWildcardString(fiqlValue, false) : fiqlValue;
    }

    @Test
    public void cxfEscapesALiteralPercentOnlyInAWildcardValue() {
        // What the decoding below relies on.
        assertEquals("fe80:%:dddd\\%5", visited("fe80:*:dddd%5"));
        assertEquals("fe80::1%5", visited("fe80::1%5"));
    }

    @Test
    public void wildcardsBecomeIplikeStarsAndAScopeStaysAPercent() {
        assertEquals("192.168.*.*", IpAddressFilterCriteriaBehavior.iplikePattern(visited("192.168.*.*"), true));
        assertEquals("*.*.*.*", IpAddressFilterCriteriaBehavior.iplikePattern(visited("*.*.*.*"), true));
        assertEquals("1,*.*.*.*", IpAddressFilterCriteriaBehavior.iplikePattern(visited("1,*.*.*.*"), true));
        assertEquals("fe80:*:*:*:*:*:*:dddd%5", IpAddressFilterCriteriaBehavior.iplikePattern(visited("fe80:*:*:*:*:*:*:dddd%5"), true));
    }

    @Test
    public void aValueWithNoWildcardIsUsedAsIs() {
        assertEquals("192.168.1.1-5", IpAddressFilterCriteriaBehavior.iplikePattern(visited("192.168.1.1-5"), false));
        assertEquals("fe80:0:0:0:0:0:0:1%5", IpAddressFilterCriteriaBehavior.iplikePattern(visited("fe80:0:0:0:0:0:0:1%5"), false));
    }

    @Test
    public void onlyALiteralWithNoWildcardIsAnAddress() {
        assertEquals(InetAddressUtils.addr("fe80:0000:0000:0000:0000:0000:0000:0001%5"), IpAddressFilterCriteriaBehavior.literal("fe80::1%5", false));
        assertEquals(InetAddressUtils.addr("192.168.1.1"), IpAddressFilterCriteriaBehavior.literal("192.168.1.1", false));
        assertNull(IpAddressFilterCriteriaBehavior.literal("192.168.1.1-5", false));
        assertNull(IpAddressFilterCriteriaBehavior.literal("192.168.%.%", true));
        assertNull(IpAddressFilterCriteriaBehavior.literal("fe80::1%eth0", false));
        // Never resolved through DNS
        assertNull(IpAddressFilterCriteriaBehavior.literal("localhost", false));
    }

    @Test
    public void anIpv6LiteralWithoutAScopeIsARuleForEveryScope() {
        for (final String literal : new String[] { "fe80::1", "FE80::1", "fe80::1%0", "fe80:0:0:0:0:0:0:1" }) {
            assertFalse(literal, IpAddressFilterCriteriaBehavior.isExactLiteral(literal, false));
            assertEquals("fe80:0000:0000:0000:0000:0000:0000:0001", IpAddressFilterCriteriaBehavior.iplikeRule(literal, false));
        }
        assertTrue(IpAddressFilterCriteriaBehavior.isExactLiteral("fe80::1%5", false));
        assertEquals("fe80:0000:0000:0000:0000:0000:0000:0001%5", IpAddressFilterCriteriaBehavior.iplikeRule("fe80::1%5", false));
        assertTrue(IpAddressFilterCriteriaBehavior.isExactLiteral("192.168.1.1", false));
        assertFalse(IpAddressFilterCriteriaBehavior.isExactLiteral("192.168.1.1-5", false));
        assertFalse(IpAddressFilterCriteriaBehavior.isExactLiteral("localhost", false));
    }

    @Test
    public void anOrderingOperatorNeedsALiteral() {
        final CriteriaBuilder builder = new CriteriaBuilder(OnmsIpInterface.class);
        new IpAddressFilterCriteriaBehavior().beforeVisit(builder, "ipAddress", "10.0.0.1", ConditionType.GREATER_THAN, false);
        assertEquals(List.of(Restrictions.gt("ipAddress", InetAddressUtils.addr("10.0.0.1"))), List.copyOf(builder.toCriteria().getRestrictions()));

        assertBadRequest(builder, "10.0.0.%", ConditionType.GREATER_THAN, true);
        assertBadRequest(builder, "localhost", ConditionType.LESS_OR_EQUALS, false);
    }

    /** For != it would match every row, which a bulk delete with the same filter would then remove. */
    @Test
    public void aValueThatCanMatchNoAddressIsRefused() {
        final CriteriaBuilder builder = new CriteriaBuilder(OnmsIpInterface.class);
        for (final String value : new String[] { "10.0.0.300", "core-router", "10.0.0.5-1", "fe80::1%eth0" }) {
            assertBadRequest(builder, value, ConditionType.EQUALS, false);
            assertBadRequest(builder, value, ConditionType.NOT_EQUALS, false);
        }
        assertBadRequest(builder, "10.0.%", ConditionType.EQUALS, true);
        assertBadRequest(builder, "10.0.%", ConditionType.NOT_EQUALS, true);
        assertTrue(builder.toCriteria().getRestrictions().isEmpty());

        for (final String value : new String[] { "10.0.0.1", "10.0.0.1-5", "fe80::1", "fe80::1%5", "fe80:0:0:0:0:0:0:1-2%5" }) {
            new IpAddressFilterCriteriaBehavior().beforeVisit(builder, "ipAddress", value, ConditionType.NOT_EQUALS, false);
        }
        new IpAddressFilterCriteriaBehavior().beforeVisit(builder, "ipAddress", "10.0.%.%", ConditionType.NOT_EQUALS, true);
        assertEquals(6, builder.toCriteria().getRestrictions().size());
    }

    private static void assertBadRequest(final CriteriaBuilder builder, final String value, final ConditionType condition, final boolean wildcard) {
        final WebApplicationException e = assertThrows(value, WebApplicationException.class, () -> new IpAddressFilterCriteriaBehavior()
                .beforeVisit(builder, "ipAddress", value, condition, wildcard));
        assertEquals(400, e.getResponse().getStatus());
    }

    @Test
    public void theOverloadWithoutAPropertyIsNotSupported() {
        assertThrows(UnsupportedOperationException.class, () -> new IpAddressFilterCriteriaBehavior()
                .beforeVisit(new CriteriaBuilder(OnmsIpInterface.class), "10.0.0.1", ConditionType.EQUALS, false));
    }

    @Test
    public void everyIpAddressPropertyTakesIplikePatterns() {
        for (final Set<SearchProperty> properties : List.of(SearchProperties.ALARM_SERVICE_PROPERTIES, SearchProperties.EVENT_SERVICE_PROPERTIES,
                SearchProperties.IF_SERVICE_SERVICE_PROPERTIES, SearchProperties.IP_INTERFACE_SERVICE_PROPERTIES, SearchProperties.NODE_SERVICE_PROPERTIES,
                SearchProperties.NOTIFICATION_SERVICE_PROPERTIES, SearchProperties.OUTAGE_SERVICE_PROPERTIES, SearchProperties.SNMP_INTERFACE_SERVICE_PROPERTIES,
                SearchProperties.NODE_IP_INTERFACE_SERVICE_PROPERTIES, SearchProperties.NODE_SNMP_INTERFACE_SERVICE_PROPERTIES)) {
            for (final SearchProperty property : properties) {
                assertEquals(property.getId(), property.type == SearchProperty.SearchPropertyType.IP_ADDRESS, property.iplike);
            }
        }
    }
}
