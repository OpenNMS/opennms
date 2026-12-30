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

import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

import org.opennms.netmgt.search.api.Ipv6Terms;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.QueryUtils;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResultItem;

/**
 * Rates how well a {@link SearchResultItem} matches a {@link SearchQuery}.
 *
 * Each matched value is rated by where the search term occurs in it. Values which name the item itself
 * (see {@link Match#identifies()}) count in full, values of properties shared with other items count half.
 * Items which matched on several fields get a small bonus.
 */
final class RelevanceScorer {

    static final int EXACT = 100;
    static final int PREFIX = 80;
    static final int WHOLE_WORD = 60;
    static final int WORD_PREFIX = 40;
    static final int SUBSTRING = 20;

    static final double SHARED_PROPERTY_FACTOR = 0.5;
    static final int ADDITIONAL_MATCH_BONUS = 5;
    static final int MAX_BONUS = 15;

    private RelevanceScorer() {}

    static int score(final SearchResultItem item, final SearchQuery query) {
        final List<String> tokens = query.getTokens();
        if (tokens.isEmpty()) {
            return 0;
        }
        final String phrase = query.getInput().trim();
        final List<Match> matches = item.getMatches();

        // Items without matches, such as actions, were found by their label
        if (matches.isEmpty()) {
            return (int) Math.round(rate(phrase, tokens, term -> quality(item.getLabel(), term)));
        }
        final double rating = rate(phrase, tokens, term -> matches.stream()
                .mapToDouble(match -> quality(match.getValue(), term) * (match.identifies() ? 1 : SHARED_PROPERTY_FACTOR))
                .max().orElse(0));
        final long matchedFields = matches.stream().map(Match::getId).distinct().count();
        final int bonus = (int) Math.min(MAX_BONUS, (matchedFields - 1) * ADDITIONAL_MATCH_BONUS);
        return (int) Math.round(rating) + bonus;
    }

    /**
     * Rates a single value against the query, without regard to the field it belongs to.
     */
    static double rate(final String value, final SearchQuery query) {
        return rate(query.getInput().trim(), query.getTokens(), term -> quality(value, term));
    }

    // Either the input matched as a whole, or each word is rated on its own
    private static double rate(final String phrase, final List<String> tokens, final ToDoubleFunction<String> termRating) {
        final double tokenRating = tokens.stream().mapToDouble(termRating).average().orElse(0);
        return Math.max(termRating.applyAsDouble(phrase), tokenRating);
    }

    /**
     * Rates the best occurrence of <code>term</code> in <code>value</code>, ignoring case.
     *
     * @return one of {@link #EXACT}, {@link #PREFIX}, {@link #WHOLE_WORD}, {@link #WORD_PREFIX}, {@link #SUBSTRING}
     *         or 0 if the term does not occur.
     */
    static int quality(final String value, final String term) {
        if (value == null || term == null || term.isEmpty()) {
            return 0;
        }
        if (!Ipv6Terms.isStoredNotation(value)) {
            return occurrence(value, term);
        }
        // An address may contain the term in another notation
        return QueryUtils.variants(term).stream().mapToInt(variant -> occurrence(value, variant)).max().orElse(0);
    }

    private static int occurrence(final String value, final String term) {
        final String v = value.toLowerCase(Locale.ROOT);
        final String t = term.toLowerCase(Locale.ROOT);
        if (v.equals(t)) {
            return EXACT;
        }
        if (v.startsWith(t)) {
            return PREFIX;
        }
        int best = 0;
        for (int start = v.indexOf(t, 1); start >= 0 && best < WHOLE_WORD; start = v.indexOf(t, start + 1)) {
            final int end = start + t.length();
            final boolean wordStart = !Character.isLetterOrDigit(v.charAt(start - 1));
            final boolean wordEnd = end == v.length() || !Character.isLetterOrDigit(v.charAt(end));
            best = Math.max(best, wordStart ? (wordEnd ? WHOLE_WORD : WORD_PREFIX) : SUBSTRING);
        }
        return best;
    }
}
