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
import static org.junit.Assert.assertNull;

import org.apache.cxf.jaxrs.ext.search.SearchUtils;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;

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
    public void onlyALiteralWithNoWildcardIsComparedExactly() {
        assertEquals(InetAddressUtils.addr("fe80:0000:0000:0000:0000:0000:0000:0001%5"), IpAddressFilterCriteriaBehavior.literal("fe80::1%5", false));
        assertEquals(InetAddressUtils.addr("192.168.1.1"), IpAddressFilterCriteriaBehavior.literal("192.168.1.1", false));
        assertNull(IpAddressFilterCriteriaBehavior.literal("192.168.1.1-5", false));
        assertNull(IpAddressFilterCriteriaBehavior.literal("192.168.%.%", true));
        assertNull(IpAddressFilterCriteriaBehavior.literal("fe80::1%eth0", false));
        // Never resolved through DNS
        assertNull(IpAddressFilterCriteriaBehavior.literal("localhost", false));
    }
}
