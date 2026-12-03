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
package org.opennms.netmgt.poller.monitors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;
import org.opennms.netmgt.poller.PollStatus;

/**
 * Non-finite response times must never reach the PollStatus: they cannot be marshalled
 * in the RPC response when the poll runs on a Minion.
 */
public class PageSequenceMonitorResponseTimesTest {

    @Test
    public void failedAttemptReportsElapsedTimeInsteadOfNaN() {
        final Map<String, Number> times = new LinkedHashMap<>();
        times.put(PollStatus.PROPERTY_RESPONSE_TIME, Double.NaN);
        times.put("login-page", Double.NaN);

        PageSequenceMonitor.sanitizeResponseTimes(times, 1234.5);

        assertEquals(1234.5, times.get(PollStatus.PROPERTY_RESPONSE_TIME).doubleValue(), 0.0);
        assertFalse("A page that was never measured must be dropped", times.containsKey("login-page"));
        assertAllFinite(times);
    }

    @Test
    public void successfulAttemptIsUnchanged() {
        final Map<String, Number> times = new LinkedHashMap<>();
        times.put(PollStatus.PROPERTY_RESPONSE_TIME, 87.0);
        times.put("home-page", 42.0);

        PageSequenceMonitor.sanitizeResponseTimes(times, 9999.0);

        assertEquals(87.0, times.get(PollStatus.PROPERTY_RESPONSE_TIME).doubleValue(), 0.0);
        assertEquals(42.0, times.get("home-page").doubleValue(), 0.0);
    }

    @Test
    public void infiniteValuesAreDropped() {
        final Map<String, Number> times = new LinkedHashMap<>();
        times.put(PollStatus.PROPERTY_RESPONSE_TIME, 10.0);
        times.put("a", Double.POSITIVE_INFINITY);
        times.put("b", Double.NEGATIVE_INFINITY);

        PageSequenceMonitor.sanitizeResponseTimes(times, 10.0);

        assertFalse(times.containsKey("a"));
        assertFalse(times.containsKey("b"));
        assertAllFinite(times);
    }

    @Test
    public void noResponseTimeAddedWhenNoAttemptWasStarted() {
        final Map<String, Number> times = new LinkedHashMap<>();

        PageSequenceMonitor.sanitizeResponseTimes(times, 50.0);

        assertTrue(times.isEmpty());
    }

    private static void assertAllFinite(final Map<String, Number> times) {
        times.forEach((k, v) -> assertTrue(k + " should be finite", Double.isFinite(v.doubleValue())));
    }
}
