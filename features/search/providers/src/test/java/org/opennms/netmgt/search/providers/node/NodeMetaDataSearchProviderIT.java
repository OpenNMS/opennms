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
import org.opennms.netmgt.model.OnmsMetaData;
import org.opennms.netmgt.model.OnmsNode;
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
public class NodeMetaDataSearchProviderIT {

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private EntityScopeProvider entityScopeProvider;

    private NodeMetaDataSearchProvider provider;

    @Before
    public void setUp() {
        provider = new NodeMetaDataSearchProvider(nodeDao, entityScopeProvider);
        saveNode("node1", "rack", "RackA-Blue");
        saveNode("node2", "rack", "RackB-Blue");
        saveNode("node3", "password", "RackA-Blue");
        nodeDao.flush();
    }

    @Test
    public void verifyValueIsMatchedIgnoringCase() {
        final SearchResult result = provider.query(new SearchQuery("racka BLUE"));
        assertThat(labels(result), contains("node1"));
        assertEquals("RackA-Blue", result.getResults().get(0).getMatches().get(0).getValue());
    }

    @Test
    public void verifyWildcardsAreMatchedLiterally() {
        saveNode("node4", "rack", "Rack_C");
        nodeDao.flush();
        assertThat(labels(provider.query(new SearchQuery("rack_"))), contains("node4"));
        assertTrue(provider.query(new SearchQuery("r%k")).isEmpty());
    }

    @Test
    public void verifyAllWordsMustOccur() {
        assertThat(labels(provider.query(new SearchQuery("blue rack"))), contains("node1", "node2"));
        assertTrue(provider.query(new SearchQuery("blue rackc")).isEmpty());
    }

    private void saveNode(final String label, final String key, final String value) {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode(label).setForeignSource("search").setForeignId(label).setType(OnmsNode.NodeType.ACTIVE);
        builder.getCurrentNode().getMetaData().add(new OnmsMetaData("requisition", key, value));
        nodeDao.save(builder.getCurrentNode());
    }

    private static List<String> labels(final SearchResult result) {
        return result.getResults().stream().map(SearchResultItem::getLabel).collect(Collectors.toList());
    }
}
