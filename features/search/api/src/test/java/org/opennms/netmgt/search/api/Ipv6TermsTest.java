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
package org.opennms.netmgt.search.api;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class Ipv6TermsTest {

    private static final String STORED = "2001:0db8:0000:0000:0000:0000:0001:0010";

    @Test
    public void verifyCompressedAddress() {
        // A complete address names a single host, not the addresses sharing its leading groups
        assertThat(Ipv6Terms.expand("2001:db8::1:10"), contains(STORED));
        assertThat(Ipv6Terms.expand("2001:DB8::1:10"), contains(STORED));
        assertThat(Ipv6Terms.expand("2001:db8::1"), contains("2001:0db8:0000:0000:0000:0000:0000:0001"));
        assertThat(Ipv6Terms.expand("::1"), contains("0000:0000:0000:0000:0000:0000:0000:0001"));
    }

    @Test
    public void verifyAddressWithoutLeadingZeros() {
        assertThat(Ipv6Terms.expand("2001:db8:0:0:0:0:1:10"), contains(STORED));
        assertThat(Ipv6Terms.expand(STORED), empty());
    }

    @Test
    public void verifyAddressBeingEntered() {
        assertThat(Ipv6Terms.expand("2001:db8"), contains("2001:0db8"));
        assertThat(Ipv6Terms.expand("2001:db8:"), contains("2001:0db8:"));
        // The last group may get more digits
        assertThat(Ipv6Terms.expand("2001:d"), contains("2001:0d", "2001:00d", "2001:000d"));
        // Only the groups before the compression are known
        assertThat(Ipv6Terms.expand("2001:db8::"), hasItem("2001:0db8:0000"));
        assertThat(Ipv6Terms.expand("2001:db8::1:"), contains("2001:0db8:0000"));
    }

    @Test
    public void verifyFragment() {
        assertThat(Ipv6Terms.expand(":1:10"), contains(":0001:10", ":0001:010", ":0001:0010"));
        assertThat(Ipv6Terms.expand("db8:0:0"), contains("0db8:0000:0", "0db8:0000:00", "0db8:0000:000", "0db8:0000:0000",
                "db8:0000:0", "db8:0000:00", "db8:0000:000", "db8:0000:0000"));
        // The fragment may start within a group
        assertThat(Ipv6Terms.expand("b8:0:0"), hasItem("b8:0000:0000"));
    }

    @Test
    public void verifyMacAddressesAndTimesAreNotExpanded() {
        for (String term : new String[]{"00:1a:2b:3c:4d:5e", "a4:1f:72", "00:1a:", "10:30"}) {
            assertThat(term, Ipv6Terms.expand(term), empty());
        }
    }

    @Test
    public void verifyStoredNotation() {
        assertTrue(Ipv6Terms.isStoredNotation(STORED));
        assertFalse(Ipv6Terms.isStoredNotation("2001:db8::1:10"));
        assertFalse(Ipv6Terms.isStoredNotation("00:1a:2b:3c:4d:5e"));
        assertFalse(Ipv6Terms.isStoredNotation("router1"));
    }

    @Test
    public void verifyOtherTermsAreNotExpanded() {
        for (String term : new String[]{"router1", "10.1.1.5", "db8", "node:label", "2001:db8:::1", "1:2:3:4:5:6:7:8:9", "12345:1", "::ffff:10.1.1.5", "1::2::3"}) {
            assertThat(term, Ipv6Terms.expand(term), empty());
        }
    }
}
