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
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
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
public class NodeIpHostNameSearchProviderIT {

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private EntityScopeProvider entityScopeProvider;

    private NodeIpHostNameSearchProvider provider;

    @Before
    public void setUp() {
        provider = new NodeIpHostNameSearchProvider(nodeDao, entityScopeProvider);
        // These sort before the node with the host name starting with the input
        for (int i = 0; i < 10; i++) {
            saveNode("a-node" + i, "10.0.0." + i, "mirror" + i + ".pubqa.example.org");
        }
        saveNode("laysan.example.org", "10.0.1.1", "pubqa.example.org");
        saveNode("unresolved", "10.0.2.1", "10.0.2.1");
        saveNode("unnamed", "10.0.3.1", null);
        nodeDao.flush();
    }

    @Test
    public void verifyNodeIsFoundByHostName() {
        final SearchResult result = provider.query(query("pubqa.example.org", 20));
        assertThat(result.getResults(), hasSize(11));
        final SearchResultItem item = result.getResults().stream().filter(i -> "laysan.example.org".equals(i.getLabel())).findFirst().get();
        final List<Match> matches = item.getMatches();
        assertThat(matches, hasSize(1));
        assertEquals("ipInterface.ipHostName", matches.get(0).getId());
        assertEquals("pubqa.example.org", matches.get(0).getValue());
        assertTrue(matches.get(0).identifies());
    }

    @Test
    public void verifyHostNamesStartingWithInputAreReturnedWhenTruncated() {
        final SearchResult result = provider.query(query("pubqa", 5));
        assertTrue(result.hasMore());
        final List<String> labels = labels(result);
        assertEquals("laysan.example.org", labels.get(0));
        assertEquals(labels.size(), labels.stream().distinct().count());
    }

    @Test
    public void verifyWildcardsAreMatchedLiterally() {
        saveNode("b-node1", "10.0.9.1", "edge_sw1.example.org");
        saveNode("b-node2", "10.0.9.2", "edgeXsw2.example.org");
        nodeDao.flush();
        assertThat(labels(provider.query(query("edge_sw", 20))), contains("b-node1"));
        assertThat(provider.query(query("edge%example", 20)).getResults(), empty());
    }

    @Test
    public void verifyAllWordsMustOccur() {
        assertThat(labels(provider.query(query("example mirror3", 20))), contains("a-node3"));
        assertThat(provider.query(query("pubqa laysan", 20)).getResults(), empty());
    }

    @Test
    public void verifyAddressAsHostNameIsLeftToAddressSearch() {
        assertThat(provider.query(query("10.0.2.1", 20)).getResults(), empty());
        assertThat(provider.query(query("10.0", 20)).getResults(), empty());
    }

    @Test
    public void verifyHostNameEqualToLabelIsLeftToLabelSearch() {
        saveNode("core1.example.org", "10.0.4.1", "CORE1.example.org");
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode("core2.example.org").setForeignSource("search").setForeignId("core2").setType(OnmsNode.NodeType.ACTIVE);
        builder.addInterface("10.0.5.1").setIsManaged("M").setIsSnmpPrimary("P");
        builder.addInterface("10.0.5.2").setIsManaged("M").setIsSnmpPrimary("N");
        builder.getCurrentNode().getIpInterfaceByIpAddress("10.0.5.1").setIpHostName("core2.example.org");
        builder.getCurrentNode().getIpInterfaceByIpAddress("10.0.5.2").setIpHostName("core2-mgmt.example.org");
        nodeDao.save(builder.getCurrentNode());
        nodeDao.flush();

        assertThat(provider.query(query("core1", 20)).getResults(), empty());
        final SearchResult result = provider.query(query("core2", 20));
        assertThat(labels(result), contains("core2.example.org"));
        final List<Match> matches = result.getResults().get(0).getMatches();
        assertThat(matches, hasSize(1));
        assertEquals("core2-mgmt.example.org", matches.get(0).getValue());
    }

    @Test
    public void verifyMoreIsOnlyFlaggedWhenTruncated() {
        assertTrue(provider.query(query("pubqa", 10)).hasMore());
        assertFalse(provider.query(query("pubqa", 11)).hasMore());
        assertThat(provider.query(query("pubqa", 10)).getResults().size(), lessThanOrEqualTo(20));
    }

    private void saveNode(final String label, final String ipAddress, final String hostName) {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode(label).setForeignSource("search").setForeignId("fid" + label.hashCode()).setType(OnmsNode.NodeType.ACTIVE);
        builder.addInterface(ipAddress).setIsManaged("M").setIsSnmpPrimary("P");
        builder.getCurrentNode().getIpInterfaces().forEach(ipInterface -> ipInterface.setIpHostName(hostName));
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
