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
package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.PollerConfig;
import org.opennms.netmgt.config.poller.Package;
import org.opennms.web.rest.v2.model.IpInterfacePollingPackageDto;

public class IpInterfacePollingPackagesTest {

    private static final String ADDR = "192.168.1.1";

    private PollerConfig m_config;
    private Package m_alpha;
    private Package m_zeta;

    @Before
    public void setUp() {
        m_config = mock(PollerConfig.class);
        m_alpha = new Package("alpha");
        m_zeta = new Package("zeta");
        when(m_config.getPackage("alpha")).thenReturn(m_alpha);
        when(m_config.getPackage("zeta")).thenReturn(m_zeta);
    }

    @Test
    public void testPackagesSortedByNameWithEnabledServicesOnly() {
        when(m_config.getAllPackageMatches(ADDR)).thenReturn(List.of("zeta", "alpha"));
        when(m_config.isServiceInPackageAndEnabled("ICMP", m_alpha)).thenReturn(true);
        when(m_config.isServiceInPackageAndEnabled("SNMP", m_alpha)).thenReturn(false);
        when(m_config.isServiceInPackageAndEnabled("ICMP", m_zeta)).thenReturn(true);
        when(m_config.isServiceInPackageAndEnabled("SNMP", m_zeta)).thenReturn(true);

        final List<IpInterfacePollingPackageDto> result =
                IpInterfacePollingPackages.compute(m_config, ADDR, List.of("SNMP", "ICMP"));

        assertEquals(List.of("alpha", "zeta"), result.stream().map(IpInterfacePollingPackageDto::getName).toList());
        assertEquals(List.of("ICMP"), result.get(0).getServices());
        assertEquals(List.of("ICMP", "SNMP"), result.get(1).getServices());
    }

    @Test
    public void testNoMatchingPackagesIsEmpty() {
        when(m_config.getAllPackageMatches(ADDR)).thenReturn(List.of());

        assertTrue(IpInterfacePollingPackages.compute(m_config, ADDR, List.of("ICMP")).isEmpty());
    }

    @Test
    public void testNoServicesStillListsPackagesWithEmptyServices() {
        when(m_config.getAllPackageMatches(ADDR)).thenReturn(List.of("alpha"));

        final List<IpInterfacePollingPackageDto> result = IpInterfacePollingPackages.compute(m_config, ADDR, List.of());

        assertEquals(1, result.size());
        assertEquals("alpha", result.get(0).getName());
        assertEquals(List.of(), result.get(0).getServices());
    }

    @Test
    public void testUnknownPackageNameIsSkipped() {
        when(m_config.getAllPackageMatches(ADDR)).thenReturn(List.of("alpha", "gone"));

        final List<IpInterfacePollingPackageDto> result = IpInterfacePollingPackages.compute(m_config, ADDR, List.of());

        assertEquals(List.of("alpha"), result.stream().map(IpInterfacePollingPackageDto::getName).toList());
    }

    // The map rebuild flushes the filter cache and runs every package's filter: a GET only reads the map.
    @Test
    public void testDoesNotRebuildThePackageMap() {
        when(m_config.getAllPackageMatches(ADDR)).thenReturn(List.of("alpha"));

        IpInterfacePollingPackages.compute(m_config, ADDR, List.of());

        verify(m_config, never()).rebuildPackageIpListMap();
    }
}
