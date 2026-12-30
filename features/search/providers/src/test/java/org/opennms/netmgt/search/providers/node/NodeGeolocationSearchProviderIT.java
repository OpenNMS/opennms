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
import static org.hamcrest.Matchers.hasSize;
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
import org.opennms.netmgt.model.OnmsAssetRecord;
import org.opennms.netmgt.model.OnmsGeolocation;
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
public class NodeGeolocationSearchProviderIT {

    @Autowired
    private NodeDao nodeDao;

    @Autowired
    private EntityScopeProvider entityScopeProvider;

    private NodeGeolocationSearchProvider provider;

    @Before
    public void setUp() {
        provider = new NodeGeolocationSearchProvider(nodeDao, entityScopeProvider);
        saveNode("dal-core-sw1", "10.0.0.1", "Dallas", "TX");
        saveNode("aus-core-sw1", "10.0.0.2", "Austin", "TX");
        nodeDao.flush();
    }

    @Test
    public void verifySearchByCity() {
        final SearchResult result = provider.query(new SearchQuery("dallas"));
        assertThat(labels(result), contains("dal-core-sw1"));
        assertThat(result.getResults().get(0).getMatches(), hasSize(1));
    }

    @Test
    public void verifyWordsInDifferentAddressFields() {
        assertThat(labels(provider.query(new SearchQuery("tx"))), contains("aus-core-sw1", "dal-core-sw1"));
        assertThat(labels(provider.query(new SearchQuery("austin tx"))), contains("aus-core-sw1"));
        assertTrue(provider.query(new SearchQuery("houston tx")).isEmpty());
    }

    private void saveNode(final String label, final String ipAddress, final String city, final String state) {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode(label).setForeignSource("search").setForeignId("fid" + label.hashCode()).setType(OnmsNode.NodeType.ACTIVE);
        builder.addInterface(ipAddress).setIsManaged("M").setIsSnmpPrimary("P");
        final OnmsGeolocation geolocation = new OnmsGeolocation();
        geolocation.setCity(city);
        geolocation.setState(state);
        final OnmsAssetRecord assetRecord = new OnmsAssetRecord();
        assetRecord.setGeolocation(geolocation);
        builder.getCurrentNode().setAssetRecord(assetRecord);
        nodeDao.save(builder.getCurrentNode());
    }

    private static List<String> labels(final SearchResult result) {
        return result.getResults().stream().map(SearchResultItem::getLabel).collect(Collectors.toList());
    }
}
