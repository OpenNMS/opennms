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
package org.opennms.core.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class IplikeSqlTranslatorTest {

    /**
     * Every case in the iplike reference corpus (tests.dat from the
     * OpenNMS/iplike repository, also covered DB-side by IPLikeCoverageIT)
     * must either translate with identical match semantics or be declared
     * untranslatable so callers fall back to iplike().
     */
    @Test
    public void testCorpusParity() throws Exception {
        int translated = 0;
        final List<String> untranslatable = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                getClass().getResourceAsStream("iplike-tests.dat"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                final String[] cols = line.split("\\s+");
                final String value = cols[0], rule = cols[1];
                final boolean expected = Boolean.parseBoolean(cols[2]);

                final Boolean got = IplikeSqlTranslator.matches(value, rule);
                if (got == null) {
                    assertNull("untranslatable rule must yield a null predicate: " + rule,
                            IplikeSqlTranslator.toSqlPredicate(rule, "ipaddr"));
                    untranslatable.add(rule);
                    continue;
                }
                translated++;
                assertEquals("value=" + value + " rule=" + rule, expected, got);
                assertNotNull("translatable rule must yield a predicate: " + rule,
                        IplikeSqlTranslator.toSqlPredicate(rule, "ipaddr"));
            }
        }
        assertTrue("expected most of the corpus to translate, got " + translated, translated >= 30);
        for (final String rule : untranslatable) {
            // only zone-id rules and wildcard-before-constrained-field IPv6
            // rules (not a bounded union of ranges) may fall back
            assertTrue("unexpected untranslatable rule: " + rule,
                    rule.contains("%") || rule.matches(".*\\*.*:.*[0-9a-f].*"));
        }
    }

    @Test
    public void testCanMatch() {
        for (final String pattern : new String[] { "*.*.*.*", "10.0.0.1", "10.0.0.1-300", "1,2,3-5.*.*.0", "*:*:*:*:*:*:*:*",
                "fe80:*:*:*:*:*:*:1%5", "2001:db8:0:0:0:0:0:0-ffff", "*:*:*:*:*:*:*:1" }) {
            assertTrue(pattern, IplikeSqlTranslator.canMatch(pattern));
        }
        for (final String pattern : new String[] { null, "", "core-router", "10.0.0.300", "10.0.0.5-1", "10.0.*", "10.0.0.0/8", "10.0.0.-1",
                "10.0.0.1%5", "fe80::*", "fe80:*:*:*:*:*:*:1%eth0", "fe80:*:*:*:*:*:*:1%0", "fe80:*:*:*:*:*:*:1%", "g:*:*:*:*:*:*:*" }) {
            assertFalse(pattern, IplikeSqlTranslator.canMatch(pattern));
        }
    }

    @Test
    public void testMatchAllTranslatesToNotNull() {
        assertEquals("ipaddr IS NOT NULL", IplikeSqlTranslator.toSqlPredicate("*.*.*.*", "ipaddr"));
        assertEquals("{alias}.ipaddr IS NOT NULL",
                IplikeSqlTranslator.toSqlPredicate("*:*:*:*:*:*:*:*", "{alias}.ipaddr"));
    }

    @Test
    public void testNegatedPredicateCallsFunctionOncePerRow() {
        assertEquals("NOT (ipaddr IS NOT NULL AND EXISTS (SELECT 1 FROM (SELECT opennms_safe_inet(ipaddr)"
                + " AS opennms_iplike_addr OFFSET 0) opennms_iplike_addr_s WHERE opennms_iplike_addr IS NOT NULL"
                + " AND (opennms_iplike_addr = inet '10.0.0.1'"
                + " OR (opennms_iplike_addr >= inet '10.0.0.3' AND opennms_iplike_addr <= inet '10.0.0.4'))))",
                IplikeSqlTranslator.toNegatedSqlPredicate("10.0.0.1,3-4", "ipaddr"));
        assertEquals("{alias}.ipaddr IS NULL",
                IplikeSqlTranslator.toNegatedSqlPredicate("*.*.*.*", "{alias}.ipaddr"));
        assertNull(IplikeSqlTranslator.toNegatedSqlPredicate("fe80:*:*:*:*:*:*:*%45", "ipaddr"));
        assertNull(IplikeSqlTranslator.toNegatedSqlPredicate(null, "ipaddr"));
    }

    @Test
    public void testNegatedPredicateFallsBackAboveItsCap() {
        // 128 and 256 ranges: both translate as positive predicates
        assertNotNull(IplikeSqlTranslator.toNegatedSqlPredicate("10.1-128.1.*", "ipaddr"));
        assertNotNull(IplikeSqlTranslator.toSqlPredicate("10.*.1.1", "ipaddr"));
        assertNull(IplikeSqlTranslator.toNegatedSqlPredicate("10.*.1.1", "ipaddr"));
    }

    @Test
    public void testSingleRangePredicate() {
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND ("
                + "(opennms_safe_inet(ipaddr) >= inet '10.0.1.0'"
                + " AND opennms_safe_inet(ipaddr) <= inet '10.0.3.255')))",
                IplikeSqlTranslator.toSqlPredicate("10.0.1-3.*", "ipaddr"));
    }

    @Test
    public void testExactAddressPredicate() {
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND "
                + "(opennms_safe_inet(ipaddr) = inet '192.168.1.1'))",
                IplikeSqlTranslator.toSqlPredicate("192.168.1.1", "ipaddr"));
    }

    @Test
    public void testAdjacentListCoalesces() {
        // 0, 1, 2 in the third octet are adjacent /24s -> one contiguous range
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND ("
                + "(opennms_safe_inet(ipaddr) >= inet '192.168.0.0'"
                + " AND opennms_safe_inet(ipaddr) <= inet '192.168.2.255')))",
                IplikeSqlTranslator.toSqlPredicate("192.168.0,1,2.*", "ipaddr"));
    }

    @Test
    public void testCompoundPatternEmitsDisjointRanges() {
        final String sql = IplikeSqlTranslator.toSqlPredicate("192.168.0,1,2-4.0-20", "ipaddr");
        assertNotNull(sql);
        // 5 third-octet values x constrained fourth octet -> 5 disjoint ranges
        assertEquals(5, sql.split(" OR ", -1).length);
    }

    @Test
    public void testIpv6RangePredicate() {
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND ("
                + "(opennms_safe_inet(ipaddr) >= inet 'fe80:0:0:0:0:0:0:0'"
                + " AND opennms_safe_inet(ipaddr) <= inet 'fe80:0:0:0:0:0:0:ff')))",
                IplikeSqlTranslator.toSqlPredicate(
                        "fe80:0000:0000:0000:0000:0000:0000:0000-00ff", "ipaddr"));
    }

    @Test
    public void testIpv4MappedIpv6RendersAsFamily6() {
        // InetAddress.getByAddress() would collapse ::ffff:0:0/96 to an
        // Inet4Address; the emitted literal must stay 8-group IPv6 so it
        // compares equal to what opennms_safe_inet() yields for the value
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND "
                + "(opennms_safe_inet(ipaddr) = inet '0:0:0:0:0:ffff:102:304'))",
                IplikeSqlTranslator.toSqlPredicate("0:0:0:0:0:ffff:0102:0304", "ipaddr"));
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches(
                "0000:0000:0000:0000:0000:ffff:0102:0304", "0:0:0:0:0:ffff:0102:0304"));
    }

    @Test
    public void testZoneIdValueNeverMatchesIpv4Rules() {
        // zone ids are IPv6-only; iplike() returns false for IPv4 values
        // carrying one, and opennms_safe_inet() must not strip it
        assertEquals(Boolean.FALSE, IplikeSqlTranslator.matches("1.2.3.4%eth0", "1.2.3.*"));
    }

    /**
     * A descending range stored as a segment would make recurse() enumerate
     * every preceding combination through a zero-iteration loop that never
     * reaches the MAX_RANGES backstop — 65536^2 dead paths for this pattern.
     * Descending segments must be dropped before expansion, making this
     * return (untranslatable) immediately.
     */
    @Test(timeout = 5000)
    public void testDescendingRangeReturnsImmediately() {
        assertNull(IplikeSqlTranslator.toSqlPredicate("0-ffff:0-ffff:1-0:0:0:0:0:0", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("192.168.5-3.1", "ipaddr"));
    }

    @Test
    public void testDescendingListElementIsDroppedNotFatal() {
        // iplike's BETWEEN matches nothing for 5-3, so only the 7 survives
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("192.168.7.1", "192.168.5-3,7.1"));
        assertEquals(Boolean.FALSE, IplikeSqlTranslator.matches("192.168.4.1", "192.168.5-3,7.1"));
        assertEquals("(ipaddr IS NOT NULL AND opennms_safe_inet(ipaddr) IS NOT NULL AND "
                + "(opennms_safe_inet(ipaddr) = inet '192.168.7.1'))",
                IplikeSqlTranslator.toSqlPredicate("192.168.5-3,7.1", "ipaddr"));
    }

    @Test
    public void testExpansionCapFallsBack() {
        // 3 x 254 x 6 x 2 = 9,144 ranges, past MAX_RANGES
        assertNull(IplikeSqlTranslator.toSqlPredicate(
                "10,172,192.1-254.1,3,5,7,9,11.0-100,200-255", "ipaddr"));
    }

    @Test
    public void testExpansionCapBoundary() {
        // 512 disjoint addresses translate, 768 fall back
        assertNotNull(IplikeSqlTranslator.toSqlPredicate("10.*.1.1,3", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("10.*.1.1,3,5", "ipaddr"));
    }

    @Test
    public void testCaseAndLeadingZeroValues() {
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("FE80:0:0:0:0:0:0:1", "fe80:*:*:*:*:*:*:*"));
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("fe80:0:0:0:0:0:0:1", "FE80:*:*:*:*:*:*:*"));
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("010.1.1.1", "10.1.1.1"));
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("0010.1.1.1", "10.1.1.1"));
        assertEquals(Boolean.FALSE, IplikeSqlTranslator.matches("10.1.1.0256", "10.1.1.*"));
    }

    @Test
    public void testWildcardListElementMatchesAnything() {
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("fe80:0:0:0:0:0:0:2", "fe80:0:0:0:0:0:0:1,*"));
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches("10.0.0.2", "10.0.0.1,*"));
    }

    @Test
    public void testOverlongHexComponentFallsBack() {
        assertNull(IplikeSqlTranslator.toSqlPredicate("0:0:0:0:0:0:0:00001", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("0:0:0:0:0:0:0:0-10000", "ipaddr"));
        assertNotNull(IplikeSqlTranslator.toSqlPredicate("0:0:0:0:0:0:0:0001", "ipaddr"));
    }

    @Test
    public void testZoneIdPatternFallsBack() {
        assertNull(IplikeSqlTranslator.toSqlPredicate("fe80:*:*:*:*:*:*:*%45", "ipaddr"));
    }

    @Test
    public void testMalformedPatternsFallBack() {
        assertNull(IplikeSqlTranslator.toSqlPredicate("1.2.3", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("1.2.3.4.5", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("a.b.c.d", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate("", "ipaddr"));
        assertNull(IplikeSqlTranslator.toSqlPredicate(null, "ipaddr"));
    }

    @Test
    public void testZoneIdValueMatchesLikeIplike() {
        // the C implementation ignores the value's zone when the rule has none
        assertEquals(Boolean.TRUE, IplikeSqlTranslator.matches(
                "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%4", "fe80:*:*:*:*:*:*:*"));
    }

    @Test
    public void testDisabledViaSystemProperty() {
        System.setProperty(IplikeSqlTranslator.ENABLED_PROPERTY, "false");
        try {
            assertNull(IplikeSqlTranslator.toSqlPredicate("192.168.1.1", "ipaddr"));
            assertNull(IplikeSqlTranslator.toNegatedSqlPredicate("192.168.1.1", "ipaddr"));
        } finally {
            System.clearProperty(IplikeSqlTranslator.ENABLED_PROPERTY);
        }
    }
}
