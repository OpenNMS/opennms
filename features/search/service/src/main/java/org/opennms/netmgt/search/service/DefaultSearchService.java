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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.SearchContext;
import org.opennms.netmgt.search.api.SearchProvider;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResult;
import org.opennms.netmgt.search.api.SearchResultItem;
import org.opennms.netmgt.search.api.SearchService;
import org.osgi.framework.BundleContext;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class DefaultSearchService implements SearchService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultSearchService.class);

    // Number of items requested from each provider, unless the query asks for more
    static final int MIN_CANDIDATES = 50;

    // Number of values returned for each matched field of an item
    static final int MAX_MATCHES_PER_FIELD = 3;

    private final BundleContext bundleContext;

    public DefaultSearchService(final BundleContext bundleContext) {
        this.bundleContext = Objects.requireNonNull(bundleContext);
    }

    @Override
    public List<SearchResult> query(final SearchQuery query) {
        Objects.requireNonNull(query);
        if (query.getMaxResults() <= 0) {
            query.setMaxResults(SearchQuery.DEFAULT_MAX_RESULT);
        }

        // Enforce minimum length, otherwise don't query
        if (query.getTokens().isEmpty()) {
            return Collections.emptyList();
        }

        // The providers do not order by relevance, so ask them for more than requested and cut after ranking
        final SearchQuery candidateQuery = query.withMaxResults(Math.max(query.getMaxResults(), MIN_CANDIDATES));

        final List<SearchResult> providerResults = new ArrayList<>();
        try {
            final ServiceReference<SearchProvider>[] allServiceReferences = (ServiceReference<SearchProvider>[]) bundleContext.getServiceReferences(SearchProvider.class.getCanonicalName(), null);
            if (allServiceReferences != null) {
                for (ServiceReference<SearchProvider> eachReference : allServiceReferences) {
                    final SearchProvider service = bundleContext.getService(eachReference);
                    if (query.getContext() == null || service.getContext().contributesTo(query.getContext())) {
                        try {
                            providerResults.add(service.query(candidateQuery));
                        } catch (Exception ex) {
                            LOG.error("Could not execute query for provider", ex);
                        } finally {
                            bundleContext.ungetService(eachReference);
                        }
                    }
                }
            }
        } catch (InvalidSyntaxException e) {
            LOG.error("Could not fetch search providers", e);
        }
        return mergeAndRank(providerResults, query);
    }

    /**
     * Groups the results of all providers by context, then orders the items of each context by weight,
     * relevance and label and limits them to {@link SearchQuery#getMaxResults()}.
     * The matches of the returned items are trimmed to {@link #MAX_MATCHES_PER_FIELD} values per field.
     */
    static List<SearchResult> mergeAndRank(final List<SearchResult> providerResults, final SearchQuery query) {
        final Map<SearchContext, SearchResult> resultMap = new HashMap<>();
        for (SearchResult providerResult : providerResults) {
            final SearchResult mergedResult = resultMap.computeIfAbsent(providerResult.getContext(), SearchResult::new);
            mergedResult.setMore(mergedResult.hasMore() || providerResult.hasMore());
            providerResult.getResults().forEach(mergedResult::addItem);
        }

        final List<SearchResult> rankedResults = resultMap.values().stream()
                .filter(searchResult -> !searchResult.isEmpty())
                .map(searchResult -> {
                        final Map<SearchResultItem, Integer> scores = new IdentityHashMap<>();
                        searchResult.getResults().forEach(item -> scores.put(item, RelevanceScorer.score(item, query)));
                        final List<SearchResultItem> limitedAndSortedItems = searchResult.getResults().stream()
                                .sorted(Comparator.comparing(SearchResultItem::getWeight).reversed()
                                        .thenComparing(Comparator.<SearchResultItem, Integer>comparing(scores::get).reversed())
                                        .thenComparing(SearchResultItem::getLabel))
                                .limit(query.getMaxResults())
                                .collect(Collectors.toList());
                        final boolean more = searchResult.hasMore() || searchResult.getResults().size() > limitedAndSortedItems.size();
                        return new SearchResult(searchResult.getContext()).withMore(more).withResults(limitedAndSortedItems);
                    }
                )
                .sorted(Comparator.comparingInt(searchResult -> searchResult.getContext().getWeight()))
                .collect(Collectors.toList());
        for (SearchResult rankedResult : rankedResults) {
            rankedResult.getResults().forEach(item -> limitMatches(item, query));
        }
        return rankedResults;
    }

    // A node may match with hundreds of addresses or services, only the closest ones are returned
    private static void limitMatches(final SearchResultItem item, final SearchQuery query) {
        final Map<String, List<Match>> matchesByField = item.getMatches().stream()
                .collect(Collectors.groupingBy(Match::getId, LinkedHashMap::new, Collectors.toList()));
        if (matchesByField.values().stream().allMatch(matches -> matches.size() <= MAX_MATCHES_PER_FIELD)) {
            return;
        }
        item.getMatches().clear();
        matchesByField.values().forEach(matches -> matches.stream()
                .sorted(Comparator.comparingDouble((Match match) -> RelevanceScorer.rate(match.getValue(), query)).reversed())
                .limit(MAX_MATCHES_PER_FIELD)
                .forEach(item.getMatches()::add));
    }
}
