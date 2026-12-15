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
package org.opennms.netmgt.search.service;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.Test;
import org.opennms.netmgt.search.api.Contexts;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;

public class DefaultSearchServiceTest {

    @Test
    public void verifyBestMatchSurvivesTheLimit() {
        final List<SearchResultItem> items = new ArrayList<>();
        for (int i = 10; i < 30; i++) {
            items.add(node("atl-router" + i));
        }
        items.add(node("router1"));
        items.add(node("router1-mgmt"));
        items.add(node("bos-router1"));

        final SearchQuery query = query("router1", 3);
        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(new SearchResult(Contexts.Node).withResults(items)), query);

        assertThat(results, hasSize(1));
        assertThat(labels(results.get(0)), contains("router1", "router1-mgmt", "bos-router1"));
        assertTrue(results.get(0).hasMore());
    }

    @Test
    public void verifyItemsOfSeveralProvidersAreMerged() {
        final SearchResultItem byCategory = node("node1");
        byCategory.getMatches().clear();
        byCategory.addMatch(new Match("category.name", "Category", "Web-Servers"));
        final SearchResultItem byService = node("node1");
        byService.getMatches().clear();
        byService.addMatch(new Match("service.name", "Monitored Service", "Web"));
        final SearchResultItem byMetaData = node("node2");
        byMetaData.getMatches().clear();
        byMetaData.addMatch(new Match("requisition:hook", "Meta-Data", "webhook-enabled"));

        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(
                new SearchResult(Contexts.Node).withResults(List.of(byMetaData)),
                new SearchResult(Contexts.Node).withResults(List.of(byCategory)),
                new SearchResult(Contexts.Node).withResults(List.of(byService))), query("web", 10));

        assertThat(results, hasSize(1));
        assertThat(labels(results.get(0)), contains("node1", "node2"));
        assertThat(results.get(0).getResults().get(0).getMatches(), hasSize(2));
        assertFalse(results.get(0).hasMore());
    }

    @Test
    public void verifyClosestMatchesOfFieldAreKept() {
        final SearchResultItem item = action("node1");
        for (int i = 50; i < 60; i++) {
            item.addMatch(new Match("ipInterface.ipAddress", "IP Address", "110.1.1." + i).asIdentifier());
        }
        item.addMatch(new Match("ipInterface.ipAddress", "IP Address", "10.1.1.5").asIdentifier());
        item.addMatch(new Match("category.name", "Category", "10.1.1.5-peers"));

        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(
                new SearchResult(Contexts.Node).withResults(List.of(item))), query("10.1.1.5", 10));

        final List<String> values = results.get(0).getResults().get(0).getMatches().stream().map(Match::getValue).collect(Collectors.toList());
        assertThat(values, contains("10.1.1.5", "110.1.1.50", "110.1.1.51", "10.1.1.5-peers"));
    }

    @Test
    public void verifyWeightOutranksRelevance() {
        final SearchResultItem pinned = action("Configure OpenNMS");
        pinned.setWeight(1000);
        final SearchResultItem exact = action("Configure");

        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(
                new SearchResult(Contexts.Action).withResults(List.of(exact, pinned))), query("configure", 10));

        assertThat(labels(results.get(0)), contains("Configure OpenNMS", "Configure"));
    }

    @Test
    public void verifyMoreIsKeptFromProviders() {
        final SearchResult providerResult = new SearchResult(Contexts.Node).withResults(List.of(node("router1"))).withMore(true);
        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(providerResult), query("router1", 10));
        assertTrue(results.get(0).hasMore());
    }

    @Test
    public void verifyContextsAreOrderedByWeight() {
        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(
                new SearchResult(Contexts.Action).withResults(List.of(action("Edit Requisition 'router1'"))),
                new SearchResult(Contexts.Node).withResults(List.of(node("router1"))),
                SearchResult.EMPTY), query("router1", 10));
        assertEquals(List.of(Contexts.Node, Contexts.Action), results.stream().map(SearchResult::getContext).collect(Collectors.toList()));
    }

    @Test
    public void verifyInfoIsOnlyDeterminedForReturnedItems() {
        final List<String> lookups = new ArrayList<>();
        final SearchResult providerResult = new SearchResult(Contexts.Node);
        for (String label : List.of("atl-router1", "router1", "dal-router1")) {
            final SearchResultItem item = node(label);
            item.setInfo(() -> {
                lookups.add(label);
                return label;
            });
            providerResult.addItem(item);
        }
        final List<SearchResult> results = DefaultSearchService.mergeAndRank(List.of(providerResult), query("router1", 1));
        assertTrue(lookups.isEmpty());
        results.get(0).getResults().forEach(SearchResultItem::getInfo);
        assertThat(lookups, contains("router1"));
    }

    private static SearchQuery query(final String input, final int maxResults) {
        final SearchQuery query = new SearchQuery(input);
        query.setMaxResults(maxResults);
        return query;
    }

    private static SearchResultItem node(final String label) {
        final SearchResultItem item = new SearchResultItem();
        item.setIdentifier(label);
        item.setLabel(label);
        item.addMatch(new Match("label", "Node Label", label).asIdentifier());
        return item;
    }

    private static SearchResultItem action(final String label) {
        final SearchResultItem item = new SearchResultItem();
        item.setIdentifier(label);
        item.setLabel(label);
        return item;
    }

    private static List<String> labels(final SearchResult result) {
        return result.getResults().stream().map(SearchResultItem::getLabel).collect(Collectors.toList());
    }
}
