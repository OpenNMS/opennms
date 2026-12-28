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
package org.opennms.netmgt.telemetry.protocols.bmp.adapter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.util.Collections;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;

public class BmpRouterResolverTest {
    private static final InetAddress SOURCE = InetAddressUtils.addr("198.51.100.7");
    private static final InetAddress BGP_ID = InetAddressUtils.addr("10.0.0.1");

    private InterfaceToNodeCache interfaceToNodeCache;
    private NodeDao nodeDao;
    private BmpRouterResolver resolver;

    @Before
    public void setUp() {
        this.interfaceToNodeCache = mock(InterfaceToNodeCache.class);
        when(this.interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.empty());
        this.nodeDao = mock(NodeDao.class);
        when(this.nodeDao.findNodeWithMetaData(anyString(), anyString(), anyString(), anyBoolean())).thenReturn(Collections.emptyList());
        this.resolver = new BmpRouterResolver(this.interfaceToNodeCache, this.nodeDao, null);
    }

    @Test
    public void sourceAddressWins() {
        when(this.interfaceToNodeCache.getFirstNodeId("Default", SOURCE)).thenReturn(Optional.of(1));
        when(this.interfaceToNodeCache.getFirstNodeId("Default", BGP_ID)).thenReturn(Optional.of(2));

        final BmpRouterResolver.Router router = this.resolver.resolve("Default", SOURCE, BGP_ID).get();
        assertThat(router.nodeId, is(1));
        assertThat(router.address, is(SOURCE));
    }

    @Test
    public void bgpIdentifierIsNotTakenForAnInterface() {
        // Another node may have the address the identifier looks like
        when(this.interfaceToNodeCache.getFirstNodeId("Default", BGP_ID)).thenReturn(Optional.of(2));

        assertThat(this.resolver.resolve("Default", SOURCE, BGP_ID).isPresent(), is(false));
    }

    @Test
    public void metaDataOfANodeAtAnotherLocationDoesNotMatch() {
        final OnmsMonitoringLocation elsewhere = mock(OnmsMonitoringLocation.class);
        when(elsewhere.getLocationName()).thenReturn("Elsewhere");
        final OnmsNode node = mock(OnmsNode.class);
        when(node.getId()).thenReturn(3);
        when(node.getLocation()).thenReturn(elsewhere);
        when(this.nodeDao.findNodeWithMetaData("requisition", "bgpId", "10.0.0.1", true)).thenReturn(Collections.singletonList(node));

        this.resolver.setMetaDataNodeLookup("requisition:bgpId");

        assertThat(this.resolver.resolve("Default", SOURCE, BGP_ID).isPresent(), is(false));
    }

    @Test
    public void unknownRouterWithoutMetaDataKeyIsIgnored() {
        assertThat(this.resolver.resolve("Default", SOURCE, BGP_ID).isPresent(), is(false));
        assertThat(this.resolver.resolve("Default", SOURCE, null).isPresent(), is(false));
        verify(this.nodeDao, never()).findNodeWithMetaData(anyString(), anyString(), anyString(), anyBoolean());
    }

    @Test
    public void metaDataMatchesListsOfIdentifiers() {
        final OnmsIpInterface primary = mock(OnmsIpInterface.class);
        when(primary.getIpAddress()).thenReturn(InetAddressUtils.addr("192.0.2.10"));
        final OnmsNode node = mock(OnmsNode.class);
        when(node.getId()).thenReturn(3);
        when(node.getPrimaryInterface()).thenReturn(primary);
        final OnmsMonitoringLocation location = mock(OnmsMonitoringLocation.class);
        when(location.getLocationName()).thenReturn("Default");
        when(node.getLocation()).thenReturn(location);
        when(this.nodeDao.findNodeWithMetaData("requisition", "bgpId", "10.0.0.1", true)).thenReturn(Collections.singletonList(node));

        this.resolver.setMetaDataNodeLookup("requisition:bgpId");

        final BmpRouterResolver.Router router = this.resolver.resolve("Default", SOURCE, BGP_ID).get();
        assertThat(router.nodeId, is(3));
        assertThat(router.address, is(InetAddressUtils.addr("192.0.2.10")));
    }

    @Test
    public void metaDataResultsAreCached() {
        this.resolver.setMetaDataNodeLookup("requisition:bgpId");

        assertThat(this.resolver.resolve("Default", SOURCE, BGP_ID).isPresent(), is(false));
        assertThat(this.resolver.resolve("Default", SOURCE, BGP_ID).isPresent(), is(false));
        verify(this.nodeDao, times(1)).findNodeWithMetaData(anyString(), anyString(), anyString(), anyBoolean());
    }
}
