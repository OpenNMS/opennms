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
package org.opennms.netmgt.search.providers;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.TreeMap;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.mate.api.EntityScopeProvider;
import org.opennms.netmgt.dao.api.CategoryDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.api.ServiceTypeDao;
import org.opennms.netmgt.filter.api.FilterDao;
import org.opennms.netmgt.model.OnmsCategory;
import org.opennms.netmgt.model.OnmsServiceType;
import org.opennms.netmgt.search.api.SearchQuery;

public class FilterSearchProviderTest {

    private FilterDao filterDao;
    private FilterSearchProvider provider;

    @Before
    public void setUp() {
        filterDao = mock(FilterDao.class);
        when(filterDao.getNodeMap(anyString())).thenReturn(new TreeMap<>());

        final ServiceTypeDao serviceTypeDao = mock(ServiceTypeDao.class);
        when(serviceTypeDao.findByName("ICMP")).thenReturn(new OnmsServiceType("ICMP"));
        final CategoryDao categoryDao = mock(CategoryDao.class);
        when(categoryDao.findByName("Routers")).thenReturn(new OnmsCategory("Routers"));

        provider = new FilterSearchProvider(filterDao, mock(NodeDao.class), serviceTypeDao, categoryDao, mock(EntityScopeProvider.class));
    }

    @Test
    public void verifySearchTermsAreNotParsedAsRule() {
        for (String input : new String[]{"router1", "NMS-1", "10.1.1.5", "2001:db8::1", "isp-router", "island", "catincoming",
                "cisco or juniper", "routers in dallas", "this is it", "core sw1", "(island)", "iplike"}) {
            assertTrue(input, provider.query(new SearchQuery(input)).isEmpty());
        }
        verifyNoInteractions(filterDao);
    }

    @Test
    public void verifyRulesAreParsed() {
        for (String input : new String[]{"categoryName == 'Routers'", "nodelabel LIKE '%core%'", "IPADDR IPLIKE 10.*.*.*",
                "IPADDR != '0.0.0.0'", "nodesysoid IS NOT NULL", "foreignsource IN ('a', 'b')", "isICMP", "notisICMP", "catincRouters",
                "isICMP & catincRouters", "isICMP AND catincRouters", "!isICMP",
                "(isICMP) AND (catincRouters)", "IPLIKE(ipaddr, '10.*.*.*')"}) {
            provider.query(new SearchQuery(input));
            verify(filterDao).getNodeMap(input);
        }
        verify(filterDao, never()).validateRule(anyString());
    }
}
