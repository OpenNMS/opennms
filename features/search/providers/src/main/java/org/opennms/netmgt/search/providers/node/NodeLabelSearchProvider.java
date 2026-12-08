/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2019-2019 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2019 The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is a registered trademark of The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * OpenNMS(R) is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with OpenNMS(R).  If not, see:
 *      http://www.gnu.org/licenses/
 *
 * For more information contact:
 *     OpenNMS(R) Licensing <license@opennms.org>
 *     http://www.opennms.org/
 *     http://www.opennms.com/
 *******************************************************************************/

package org.opennms.netmgt.search.providers.node;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.opennms.core.criteria.Criteria;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.Restriction;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.mate.api.EntityScopeProvider;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.search.api.Contexts;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.SearchContext;
import org.opennms.netmgt.search.api.SearchProvider;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;
import org.opennms.netmgt.search.api.QueryUtils;
import org.opennms.netmgt.search.providers.SearchResultItemBuilder;
import org.opennms.netmgt.search.providers.TokenRestrictions;

import com.google.common.collect.Lists;

public class NodeLabelSearchProvider implements SearchProvider {

    private final NodeDao nodeDao;
    private final EntityScopeProvider entityScopeProvider;

    public NodeLabelSearchProvider(final NodeDao nodeDao, final EntityScopeProvider entityScopeProvider) {
        this.nodeDao = Objects.requireNonNull(nodeDao);
        this.entityScopeProvider = Objects.requireNonNull(entityScopeProvider);
    }

    @Override
    public SearchContext getContext() {
        return Contexts.Node;
    }

    @Override
    public SearchResult query(final SearchQuery query) {
        final String input = query.getInput();
        final List<String> tokens = query.getTokens();
        final List<Restriction> identifiers = Lists.newArrayList(Restrictions.eq("foreignId", input));
        // Try if input could be an id
        try {
            int nodeId = Integer.parseInt(input);
            identifiers.add(Restrictions.eq("id", nodeId));
        } catch (NumberFormatException ex) {
            // expected, we ignore it
        }
        final List<Restriction> restrictions = Lists.newArrayList(
                TokenRestrictions.ilikeAll("label", tokens),
                Restrictions.eq("foreignSource", input)
        );
        restrictions.addAll(identifiers);
        final CriteriaBuilder criteriaBuilder = new CriteriaBuilder(OnmsNode.class)
                .or(restrictions.toArray(new Restriction[restrictions.size()]))
                .distinct();
        final int totalCount = nodeDao.countMatching(criteriaBuilder.toCriteria());
        final Criteria criteria = criteriaBuilder.orderBy("label").limit(query.getMaxResults()).toCriteria();
        final Map<Integer, OnmsNode> matchingNodes = new LinkedHashMap<>();
        if (totalCount > query.getMaxResults()) {
            // The best matches may not be among the first by label, so fetch the nodes with a matching ID
            // and the labels starting with the input first
            nodeDao.findMatching(new CriteriaBuilder(OnmsNode.class)
                    .or(identifiers.toArray(new Restriction[identifiers.size()]))
                    .orderBy("label").limit(query.getMaxResults()).toCriteria())
                    .forEach(node -> matchingNodes.putIfAbsent(node.getId(), node));
            nodeDao.findMatching(new CriteriaBuilder(OnmsNode.class)
                    .and(TokenRestrictions.startsWith("label", tokens))
                    .orderBy("label").limit(query.getMaxResults()).toCriteria())
                    .forEach(node -> matchingNodes.putIfAbsent(node.getId(), node));
        }
        nodeDao.findMatching(criteria).forEach(node -> matchingNodes.putIfAbsent(node.getId(), node));
        final List<SearchResultItem> searchResultItems = matchingNodes.values().stream().map(node -> {
            final SearchResultItem searchResultItem = new SearchResultItemBuilder().withOnmsNode(node, entityScopeProvider).build();
            if (QueryUtils.equals(node.getId(), input)) {
                searchResultItem.addMatch(new Match("id", "Node ID", node.getId().toString()).asIdentifier());
            }
            if (QueryUtils.matches(node.getForeignId(), input)) {
                searchResultItem.addMatch(new Match("foreignId", "Foreign ID", node.getForeignId()).asIdentifier());
            }
            if (QueryUtils.matches(node.getForeignSource(), input)) {
                searchResultItem.addMatch(new Match("foreignSource", "Foreign Source", node.getForeignSource()));
            }
            if (QueryUtils.matchesAll(node.getLabel(), tokens)) {
                searchResultItem.addMatch(new Match("label", "Node Label", node.getLabel()).asIdentifier());
            }
            return searchResultItem;
        }).collect(Collectors.toList());
        final SearchResult searchResult = new SearchResult(Contexts.Node).withMore(totalCount > searchResultItems.size()).withResults(searchResultItems);
        return searchResult;
    }
}
