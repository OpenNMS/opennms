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
package org.opennms.netmgt.scheduler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FirstRunOffsetTest {

    private static final long INTERVAL = 300_000;

    @Test
    public void sameKeyGetsSameOffset() {
        assertEquals(FirstRunOffset.of("1/10.0.0.1/ICMP", INTERVAL, Long.MAX_VALUE),
                FirstRunOffset.of("1/10.0.0.1/ICMP", INTERVAL, Long.MAX_VALUE));
    }

    @Test
    public void offsetIsInTheIntervalAndBelowTheMaximum() {
        for (int i = 0; i < 10_000; i++) {
            final String key = i + "/10.0.0.1/ICMP";
            final long offset = FirstRunOffset.of(key, INTERVAL, Long.MAX_VALUE);
            assertTrue(offset + " is not in the interval", offset >= 0 && offset < INTERVAL);
            assertEquals(offset + " is not a multiple of one second", 0, offset % 1000);
            final long limited = FirstRunOffset.of(key, INTERVAL, 60_000);
            assertTrue(limited + " is not below the maximum", limited >= 0 && limited < 60_000);
        }
    }

    @Test
    public void noOffsetWhenTheMaximumOrTheIntervalIsZeroOrLess() {
        assertEquals(0, FirstRunOffset.of("1/10.0.0.1/ICMP", INTERVAL, 0));
        assertEquals(0, FirstRunOffset.of("1/10.0.0.1/ICMP", 0, Long.MAX_VALUE));
        assertEquals(0, FirstRunOffset.of("1/10.0.0.1/ICMP", -1, Long.MAX_VALUE));
    }

    @Test
    public void similarKeysAreSpreadOverTheInterval() {
        // 10,000 keys that differ only in the node ID must fill each tenth of the interval approximately equally.
        final int[] buckets = new int[10];
        for (int i = 0; i < 10_000; i++) {
            buckets[(int) (FirstRunOffset.of(i + "/10.0.0.1/ICMP", INTERVAL, Long.MAX_VALUE) * 10 / INTERVAL)]++;
        }
        for (final int count : buckets) {
            assertTrue("a tenth of the interval has " + count + " of 10,000 keys", count > 800 && count < 1200);
        }
    }
}
