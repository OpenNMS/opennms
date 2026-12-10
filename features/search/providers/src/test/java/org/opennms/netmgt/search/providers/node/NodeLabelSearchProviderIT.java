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
public class NodeLabelSearchProviderIT {

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private EntityScopeProvider entityScopeProvider;

    private NodeLabelSearchProvider provider;

    @Before
    public void setUp() {
        provider = new NodeLabelSearchProvider(nodeDao, entityScopeProvider);
        // These sort before the labels starting with the input
        for (int i = 10; i < 20; i++) {
            saveNode("atl-router" + i, "10.0.0." + i);
        }
        saveNode("router1", "10.0.1.1");
        saveNode("router1-mgmt", "10.0.1.2");
        saveNode("dal-core-sw1", "10.0.2.1");
        saveNode("dal-edge-sw1", "10.0.2.2");
        nodeDao.flush();
    }

    @Test
    public void verifyLabelsStartingWithInputAreReturnedWhenTruncated() {
        final SearchResult result = provider.query(query("router1", 5));
        assertTrue(result.hasMore());
        final List<String> labels = labels(result);
        assertThat(labels.subList(0, 2), contains("router1", "router1-mgmt"));
        assertEquals(labels.size(), labels.stream().distinct().count());
    }

    @Test
    public void verifyNodeWithMatchingIdIsReturnedWhenTruncated() {
        final OnmsNode node = nodeDao.findByForeignId("search", "fid" + "router1".hashCode());
        node.setLabel("zeta");
        nodeDao.update(node);
        // These contain the IDs and sort before the node which has them
        for (int i = 0; i < 6; i++) {
            saveNode("lab-" + node.getId() + "-" + node.getForeignId() + "-" + i, "10.0.3." + i);
        }
        nodeDao.flush();

        final SearchResult byId = provider.query(query(node.getId().toString(), 5));
        assertTrue(byId.hasMore());
        assertEquals("zeta", labels(byId).get(0));

        final SearchResult byForeignId = provider.query(query(node.getForeignId(), 5));
        assertTrue(byForeignId.hasMore());
        assertEquals("zeta", labels(byForeignId).get(0));
    }

    @Test
    public void verifyWildcardsAreMatchedLiterally() {
        saveNode("core_sw1", "10.0.4.1");
        saveNode("core_sw2", "10.0.4.2");
        saveNode("coreXsw3", "10.0.4.3");
        saveNode("core%sw4", "10.0.4.4");
        nodeDao.flush();

        assertThat(labels(provider.query(query("core_sw", 5))), contains("core_sw1", "core_sw2"));
        assertThat(labels(provider.query(query("e%s", 5))), contains("core%sw4"));
        // Truncated, so the labels starting with the input are fetched as well
        assertThat(labels(provider.query(query("core_", 1))), contains("core_sw1"));
    }

    @Test
    public void verifyAllWordsMustOccurInAnyOrder() {
        assertThat(labels(provider.query(query("sw1 core", 5))), contains("dal-core-sw1"));
        assertThat(labels(provider.query(query("sw1 dal", 5))), contains("dal-core-sw1", "dal-edge-sw1"));
        assertTrue(provider.query(query("sw1 atl", 5)).isEmpty());
    }

    @Test
    public void verifyLabelMatchIdentifiesNode() {
        final SearchResultItem item = provider.query(query("dal-core", 5)).getResults().get(0);
        assertThat(item.getMatches(), hasSize(1));
        final Match match = item.getMatches().get(0);
        assertEquals("dal-core-sw1", match.getValue());
        assertTrue(match.identifies());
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
