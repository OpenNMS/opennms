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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.SqlRestriction.Type;
import org.opennms.core.mate.api.EntityScopeProvider;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.search.api.Contexts;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.QueryUtils;
import org.opennms.netmgt.search.api.SearchContext;
import org.opennms.netmgt.search.api.SearchProvider;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;
import org.opennms.netmgt.search.providers.SearchResultItemBuilder;

/**
 * Finds nodes by the host names of their IP interfaces, which may differ from the node label.
 */
public class NodeIpHostNameSearchProvider implements SearchProvider {

    private final NodeDao nodeDao;
    private final EntityScopeProvider entityScopeProvider;

    public NodeIpHostNameSearchProvider(final NodeDao nodeDao, final EntityScopeProvider entityScopeProvider) {
        this.nodeDao = Objects.requireNonNull(nodeDao);
        this.entityScopeProvider = Objects.requireNonNull(entityScopeProvider);
    }

    @Override
    public SearchContext getContext() {
        return Contexts.Node;
    }

    @Override
    public SearchResult query(final SearchQuery query) {
        final List<String> tokens = query.getTokens();
        final List<String> contains = tokens.stream().map(token -> "%" + QueryUtils.escapeLike(token) + "%").collect(Collectors.toList());
        final int maxResults = query.getMaxResults();
        // One node more than requested tells whether there are more, without counting all of them
        final List<OnmsNode> containing = nodeDao.findMatching(hostNameLike(contains).orderBy("label").limit(maxResults + 1).toCriteria());
        final boolean more = containing.size() > maxResults;

        final List<OnmsNode> matchingNodes = new ArrayList<>();
        if (more) {
            // The best matches may not be among the first by label, so fetch the host names starting with the input first
            final List<String> startsWith = new ArrayList<>(contains);
            startsWith.set(0, QueryUtils.escapeLike(tokens.get(0)) + "%");
            matchingNodes.addAll(nodeDao.findMatching(hostNameLike(startsWith).orderBy("label").limit(maxResults).toCriteria()));
        }
        containing.stream().limit(maxResults)
                .filter(node -> matchingNodes.stream().noneMatch(n -> n.getId().equals(node.getId())))
                .forEach(matchingNodes::add);

        final List<SearchResultItem> searchResultItems = matchingNodes.stream().map(node -> {
            final SearchResultItem searchResultItem = new SearchResultItemBuilder().withOnmsNode(node, entityScopeProvider).build();
            node.getIpInterfaces().stream()
                    .filter(ipInterface -> isDistinctHostName(node, ipInterface) && QueryUtils.matchesAll(ipInterface.getIpHostName(), tokens))
                    .forEach(ipInterface -> searchResultItem.addMatch(new Match("ipInterface.ipHostName", "IP Host Name", ipInterface.getIpHostName()).asIdentifier()));
            return searchResultItem;
        }).collect(Collectors.toList());
        return new SearchResult(Contexts.Node).withMore(more).withResults(searchResultItems);
    }

    // Interfaces without a resolvable name carry their address as host name, which the address search covers.
    // A host name the node is labeled with is covered by the label search.
    private static CriteriaBuilder hostNameLike(final List<String> patterns) {
        final String allPatternsMatch = patterns.stream().map(pattern -> " AND i.iphostname ILIKE ?").collect(Collectors.joining());
        final Type[] types = new Type[patterns.size()];
        Arrays.fill(types, Type.STRING);
        return new CriteriaBuilder(OnmsNode.class)
                .sql("EXISTS (SELECT 1 FROM ipinterface i WHERE i.nodeid = {alias}.nodeid AND i.iphostname <> i.ipaddr"
                                + " AND lower(i.iphostname) <> lower({alias}.nodelabel)" + allPatternsMatch + ")",
                        patterns.toArray(), types);
    }

    private static boolean isDistinctHostName(final OnmsNode node, final OnmsIpInterface ipInterface) {
        return ipInterface.getIpHostName() != null
                && !ipInterface.getIpHostName().equals(InetAddressUtils.str(ipInterface.getIpAddress()))
                && !ipInterface.getIpHostName().equalsIgnoreCase(node.getLabel());
    }
}
