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
package org.opennms.netmgt.search.providers.node;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.mate.api.EntityScopeProvider;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.NetworkBuilder;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

@RunWith(OpenNMSJUnit4ClassRunner.class)
@ContextConfiguration(locations={
        "classpath:/META-INF/opennms/applicationContext-mockSnmpPeerFactory.xml",
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-mockConfigManager.xml",
        "classpath:/META-INF/opennms/applicationContext-commonConfigs.xml",
        "classpath:/META-INF/opennms/applicationContext-rpc-client-mock.xml"
})
@JUnitConfigurationEnvironment
@JUnitTemporaryDatabase(reuseDatabase = false)
@Transactional
public class NodeIpSearchProviderIT {

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private EntityScopeProvider entityScopeProvider;

    private NodeIpSearchProvider provider;

    @Before
    public void setUp() {
        provider = new NodeIpSearchProvider(nodeDao, entityScopeProvider);
        // These sort before the node with the address starting with the input
        for (int i = 0; i < 10; i++) {
            saveNode("a-node" + i, "110.1.1.5" + i);
        }
        saveNode("z-node", "10.1.1.5");
        saveNode("v6-node-a", "2001:db8::1:10");
        saveNode("v6-node-b", "2001:db8::2:20");
        // These share a subnet with, and sort before, the node with the exact address
        for (int i = 0; i < 10; i++) {
            saveNode("a6-node" + i, "fd00:0:0:12::1" + i);
        }
        saveNode("z6-node", "fd00:0:0:12::1");
        nodeDao.flush();
    }

    @Test
    public void verifyAddressesStartingWithInputAreReturnedWhenTruncated() {
        final SearchResult result = provider.query(query("10.1.1.5", 5));
        assertTrue(result.hasMore());
        final List<String> labels = labels(result);
        assertEquals("z-node", labels.get(0));
        assertEquals(labels.size(), labels.stream().distinct().count());

        final List<Match> matches = result.getResults().get(0).getMatches();
        assertThat(matches, hasSize(1));
        assertEquals("10.1.1.5", matches.get(0).getValue());
        assertTrue(matches.get(0).identifies());
    }

    @Test
    public void verifyPartialAddress() {
        final SearchResult result = provider.query(query("1.1.5", 20));
        assertThat(result.getResults(), hasSize(11));
        assertThat(labels(result), hasItem("z-node"));
    }

    @Test
    public void verifyIpv6Notations() {
        for (String input : new String[]{"2001:db8::1:10", "2001:DB8::1:10", "2001:db8:0:0:0:0:1:10", "2001:0db8:0000:0000:0000:0000:0001:0010"}) {
            final SearchResult result = provider.query(query(input, 20));
            assertThat(input, labels(result), contains("v6-node-a"));
            assertFalse(input, result.hasMore());
            assertEquals(input, "2001:0db8:0000:0000:0000:0000:0001:0010", result.getResults().get(0).getMatches().get(0).getValue());
        }
        assertThat(labels(provider.query(query("2001:db8", 20))), contains("v6-node-a", "v6-node-b"));
        assertThat(labels(provider.query(query("2001:db8::", 20))), contains("v6-node-a", "v6-node-b"));
        assertTrue(provider.query(query("2001:db9::1:10", 20)).isEmpty());
    }

    @Test
    public void verifyCompressedAddressFindsOnlyItsHost() {
        final SearchResult result = provider.query(query("fd00:0:0:12::1", 5));
        assertThat(labels(result), contains("z6-node"));
        assertFalse(result.hasMore());
        assertTrue(provider.query(query("fd00:0:0:12::", 5)).hasMore());
    }

    private void saveNode(final String label, final String ipAddress) {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode(label).setForeignSource("search").setForeignId("fid" + label.hashCode()).setType(OnmsNode.NodeType.ACTIVE);
        builder.addInterface(ipAddress).setIsManaged("M").setIsSnmpPrimary("P");
        nodeDao.save(builder.getCurrentNode());
    }

    private static SearchQuery query(final String input, final int maxResults) {
        final SearchQuery query = new SearchQuery(input);
        query.setMaxResults(maxResults);
        return query;
    }

    private static List<String> labels(final SearchResult result) {
        return result.getResults().stream().map(SearchResultItem::getLabel).collect(Collectors.toList());
    }
}
