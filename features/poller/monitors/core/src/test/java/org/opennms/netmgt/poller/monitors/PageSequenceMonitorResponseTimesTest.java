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

import java.net.InetAddress;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;
import org.opennms.netmgt.poller.PollStatus;
import org.opennms.netmgt.poller.mock.MockMonitoredService;

/**
 * Non-finite response times must never reach the PollStatus: they cannot be marshalled
 * in the RPC response when the poll runs on a Minion.
 */
public class PageSequenceMonitorResponseTimesTest {

    @Test
    public void nonFiniteValuesAreRemovedAndNothingIsAdded() {
        final Map<String, Number> times = new LinkedHashMap<>();
        times.put(PollStatus.PROPERTY_RESPONSE_TIME, Double.NaN);
        times.put("login-page", Double.NaN);
        times.put("a", Double.POSITIVE_INFINITY);
        times.put("b", Double.NEGATIVE_INFINITY);

        PageSequenceMonitor.removeNonFiniteValues(times);

        assertTrue("A failed poll must not record a response time", times.isEmpty());
    }

    @Test
    public void finiteValuesAreUnchanged() {
        final Map<String, Number> times = new LinkedHashMap<>();
        times.put(PollStatus.PROPERTY_RESPONSE_TIME, 87.0);
        times.put("home-page", 42.0);

        PageSequenceMonitor.removeNonFiniteValues(times);

        assertEquals(2, times.size());
        assertEquals(87.0, times.get(PollStatus.PROPERTY_RESPONSE_TIME).doubleValue(), 0.0);
        assertEquals(42.0, times.get("home-page").doubleValue(), 0.0);
    }

    @Test
    public void pollWithoutPageSequenceIsDown() throws Exception {
        final Map<String, Object> params = new HashMap<>();
        params.put("retry", "0");

        final PollStatus status = new PageSequenceMonitor().poll(service(), params);

        assertTrue("Expected Down without page-sequence", status.isUnavailable());
        assertTrue(status.getReason(), status.getReason().startsWith("Invalid parameter to monitor"));
        assertFalse(status.getProperties().containsKey(PollStatus.PROPERTY_RESPONSE_TIME));
    }

    @Test
    public void pollWithInvalidPageSequenceIsDown() throws Exception {
        final Map<String, Object> params = new HashMap<>();
        params.put("retry", "0");
        params.put("page-sequence", "<page-sequence><page path=\"/\"");

        final PollStatus status = new PageSequenceMonitor().poll(service(), params);

        assertTrue("Expected Down with an invalid page-sequence", status.isUnavailable());
        assertFalse(status.getProperties().containsKey(PollStatus.PROPERTY_RESPONSE_TIME));
    }

    private static MockMonitoredService service() throws Exception {
        return new MockMonitoredService(1, "localhost", InetAddress.getLoopbackAddress(), "HTTP");
    }
}
