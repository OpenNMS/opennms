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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

public class TimeSeriesTest {

    @After
    public void tearDown() {
        System.clearProperty(TimeSeries.TIMESERIES_STRATEGY_PROPERTY);
    }

    @Test
    public void defaultsToRrd() {
        TimeSeries.checkStrategySupported();
        assertEquals(TimeSeries.Strategy.RRD, TimeSeries.getTimeseriesStrategy());
    }

    @Test
    public void acceptsIntegration() {
        System.setProperty(TimeSeries.TIMESERIES_STRATEGY_PROPERTY, "integration");
        TimeSeries.checkStrategySupported();
        assertEquals(TimeSeries.Strategy.INTEGRATION, TimeSeries.getTimeseriesStrategy());
    }

    @Test
    public void rejectsNewts() {
        System.setProperty(TimeSeries.TIMESERIES_STRATEGY_PROPERTY, "Newts");
        final IllegalStateException e = assertThrows(IllegalStateException.class, TimeSeries::checkStrategySupported);
        assertTrue(e.getMessage().contains("no longer supported"));
        assertThrows(IllegalStateException.class, TimeSeries::getTimeseriesStrategy);
    }
}
