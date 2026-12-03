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
package org.opennms.features.datachoices.internal.usagestatistics;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;
import org.opennms.core.criteria.Criteria;
import org.opennms.netmgt.enlinkd.persistence.api.BridgeBridgeLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.BridgeMacLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.CdpLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.IsIsLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.LldpLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.OspfLinkDao;
import org.opennms.netmgt.enlinkd.persistence.api.UserDefinedLinkDao;

public class EnlinkdCountsTest {

    @Test
    public void testLinksByProtocol() {
        final CdpLinkDao cdpLinkDao = mock(CdpLinkDao.class);
        when(cdpLinkDao.countAll()).thenReturn(3);
        final LldpLinkDao lldpLinkDao = mock(LldpLinkDao.class);
        when(lldpLinkDao.countAll()).thenReturn(5);
        final OspfLinkDao ospfLinkDao = mock(OspfLinkDao.class);
        when(ospfLinkDao.countAll()).thenReturn(2);
        final IsIsLinkDao isisLinkDao = mock(IsIsLinkDao.class);
        when(isisLinkDao.countAll()).thenReturn(0);
        final BridgeBridgeLinkDao bridgeBridgeLinkDao = mock(BridgeBridgeLinkDao.class);
        when(bridgeBridgeLinkDao.countAll()).thenReturn(4);
        final BridgeMacLinkDao bridgeMacLinkDao = mock(BridgeMacLinkDao.class);
        when(bridgeMacLinkDao.countMatching(any(Criteria.class))).thenReturn(6);
        final UserDefinedLinkDao userDefinedLinkDao = mock(UserDefinedLinkDao.class);
        when(userDefinedLinkDao.countAll()).thenReturn(1);

        final UsageStatisticsReporter reporter = new UsageStatisticsReporter();
        reporter.setCdpLinkDao(cdpLinkDao);
        reporter.setLldpLinkDao(lldpLinkDao);
        reporter.setOspfLinkDao(ospfLinkDao);
        reporter.setIsisLinkDao(isisLinkDao);
        reporter.setBridgeBridgeLinkDao(bridgeBridgeLinkDao);
        reporter.setBridgeMacLinkDao(bridgeMacLinkDao);
        reporter.setUserDefinedLinkDao(userDefinedLinkDao);

        final Map<String, Long> expected = new TreeMap<>();
        expected.put("BRIDGE", 10L);
        expected.put("CDP", 3L);
        expected.put("ISIS", 0L);
        expected.put("LLDP", 5L);
        expected.put("OSPF", 2L);
        expected.put("USERDEFINED", 1L);
        assertEquals(expected, reporter.getEnlinkdLinksByProtocol());
    }
}
