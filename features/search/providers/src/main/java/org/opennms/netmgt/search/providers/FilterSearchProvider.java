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

import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.opennms.core.criteria.Criteria;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.mate.api.EntityScopeProvider;
import org.opennms.netmgt.dao.api.CategoryDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.api.ServiceTypeDao;
import org.opennms.netmgt.filter.api.FilterDao;
import org.opennms.netmgt.filter.api.FilterParseException;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.search.api.Contexts;
import org.opennms.netmgt.search.api.QueryUtils;
import org.opennms.netmgt.search.api.SearchContext;
import org.opennms.netmgt.search.api.SearchProvider;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Treats the input as a filter rule, such as <code>categoryName == 'Routers'</code> or <code>isICMP</code>,
 * and returns the nodes matching it.
 */
public class FilterSearchProvider implements SearchProvider {

    private static final Logger LOG = LoggerFactory.getLogger(FilterSearchProvider.class);

    // A rule compares, combines or negates
    private static final Pattern OPERATOR = Pattern.compile(
            "[=<>~&|!]|\\s(?:LIKE|IPLIKE)\\s|\\bIPLIKE\\s*\\(|\\sIN\\s*\\(|\\sIS\\s+(?:NOT\\s+)?(?:NULL|DISTINCT)", Pattern.CASE_INSENSITIVE);

    // The only rules without an operator: isICMP, notisICMP, catincRouters
    private static final Pattern PREFIXED_VALUE = Pattern.compile("(is|notis|catinc)(.+)");

    private final FilterDao filterDao;
    private final NodeDao nodeDao;
    private final ServiceTypeDao serviceTypeDao;
    private final CategoryDao categoryDao;
    private final EntityScopeProvider entityScopeProvider;

    public FilterSearchProvider(final FilterDao filterDao, final NodeDao nodeDao, final ServiceTypeDao serviceTypeDao, final CategoryDao categoryDao, final EntityScopeProvider entityScopeProvider) {
        this.filterDao = Objects.requireNonNull(filterDao);
        this.nodeDao = Objects.requireNonNull(nodeDao);
        this.serviceTypeDao = Objects.requireNonNull(serviceTypeDao);
        this.categoryDao = Objects.requireNonNull(categoryDao);
        this.entityScopeProvider = Objects.requireNonNull(entityScopeProvider);
    }

    @Override
    public SearchContext getContext() {
        return Contexts.Node;
    }

    @Override
    public SearchResult query(SearchQuery query) {
        final String input = query.getInput().trim();
        // The filter DAO logs each rule it cannot parse, so ordinary search terms must not reach it
        if (!isPotentialRule(input)) {
            return SearchResult.EMPTY;
        }
        try {
            final SortedMap<Integer, String> nodeMap = filterDao.getNodeMap(input);
            if (nodeMap.isEmpty()) {
                return SearchResult.EMPTY;
            }
            final CriteriaBuilder criteriaBuilder = new CriteriaBuilder(OnmsNode.class)
                    .in("id", nodeMap.keySet())
                    .orderBy("label")
                    .distinct()
                    .limit(query.getMaxResults());
            final Criteria criteria = criteriaBuilder.toCriteria();
            final List<OnmsNode> matchingNodes = nodeDao.findMatching(criteria);
            final List<SearchResultItem> searchResultItems = matchingNodes.stream()
                    .map(node -> new SearchResultItemBuilder()
                            .withOnmsNode(node, entityScopeProvider)
                            .withMatch("filter.criteria", "Filter Criteria", input).build())
                    .collect(Collectors.toList());
            return new SearchResult(Contexts.Node).withResults(searchResultItems).withMore(nodeMap.size() > matchingNodes.size());
        } catch (FilterParseException ex) {
            LOG.debug("Cannot parse expression: {}: {}", input, ex.getMessage());
        }
        return SearchResult.EMPTY;
    }

    boolean isPotentialRule(final String input) {
        if (OPERATOR.matcher(input).find()) {
            return true;
        }
        // Rules may group with parentheses: (isICMP) AND (catincRouters)
        return QueryUtils.tokenize(input.replaceAll("[()]", " ")).stream().anyMatch(this::isPrefixedValue);
    }

    // Only names that exist, otherwise each label starting with "is" would be taken for a rule
    private boolean isPrefixedValue(final String token) {
        final Matcher prefixedValue = PREFIXED_VALUE.matcher(token);
        if (!prefixedValue.matches()) {
            return false;
        }
        final String name = prefixedValue.group(2);
        return "catinc".equals(prefixedValue.group(1))
                ? categoryDao.findByName(name) != null
                : serviceTypeDao.findByName(name) != null;
    }
}
