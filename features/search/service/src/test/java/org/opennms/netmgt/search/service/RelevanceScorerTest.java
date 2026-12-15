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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.opennms.netmgt.search.api.Match;
import org.opennms.netmgt.search.api.SearchQuery;
import org.opennms.netmgt.search.api.SearchResultItem;

public class RelevanceScorerTest {

    @Test
    public void verifyQuality() {
        assertEquals(RelevanceScorer.EXACT, RelevanceScorer.quality("Router1", "router1"));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.quality("router1-mgmt", "router1"));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.quality("router10", "router1"));
        assertEquals(RelevanceScorer.WHOLE_WORD, RelevanceScorer.quality("atl-router1", "router1"));
        assertEquals(RelevanceScorer.WHOLE_WORD, RelevanceScorer.quality("atl-router1.example.org", "router1"));
        assertEquals(RelevanceScorer.WORD_PREFIX, RelevanceScorer.quality("atl-router10", "router1"));
        assertEquals(RelevanceScorer.SUBSTRING, RelevanceScorer.quality("xrouter1", "router1"));
        assertEquals(0, RelevanceScorer.quality("switch1", "router1"));
        assertEquals(0, RelevanceScorer.quality(null, "router1"));
    }

    @Test
    public void verifyBestOccurrenceCounts() {
        // The first occurrence is inside a word, the second one is a whole word
        assertEquals(RelevanceScorer.WHOLE_WORD, RelevanceScorer.quality("xcore-core", "core"));
    }

    @Test
    public void verifyIpAddresses() {
        assertEquals(RelevanceScorer.EXACT, RelevanceScorer.quality("10.1.1.5", "10.1.1.5"));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.quality("10.1.1.50", "10.1.1.5"));
        assertEquals(RelevanceScorer.SUBSTRING, RelevanceScorer.quality("110.1.1.5", "10.1.1.5"));
    }

    @Test
    public void verifyIpv6Notations() {
        final String stored = "2001:0db8:0000:0000:0000:0000:0001:0010";
        assertEquals(RelevanceScorer.EXACT, RelevanceScorer.quality(stored, "2001:db8::1:10"));
        assertEquals(RelevanceScorer.EXACT, RelevanceScorer.quality(stored, "2001:db8:0:0:0:0:1:10"));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.quality(stored, "2001:db8"));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.quality(stored, "2001:db8::"));
        assertEquals(0, RelevanceScorer.quality(stored, "2001:db8::1"));
        assertEquals(0, RelevanceScorer.quality(stored, "2001:db9::1:10"));
        // Only addresses are rated in another notation
        assertEquals(0, RelevanceScorer.quality("uplink 2001:0db8", "2001:db8"));
    }

    @Test
    public void verifyIdentifierOutranksSharedProperty() {
        final SearchQuery query = new SearchQuery("web");
        final SearchResultItem byLabel = item("web", new Match("label", "Node Label", "web").asIdentifier());
        final SearchResultItem byCategory = item("node1", new Match("category.name", "Category", "web"));
        assertEquals(100, RelevanceScorer.score(byLabel, query));
        assertEquals(50, RelevanceScorer.score(byCategory, query));
    }

    @Test
    public void verifyAdditionalMatchesAddBonus() {
        final SearchQuery query = new SearchQuery("web");
        final SearchResultItem oneMatch = item("node1", new Match("category.name", "Category", "Web-Servers"));
        final SearchResultItem twoMatches = item("node2",
                new Match("category.name", "Category", "Web-Servers"),
                new Match("service.name", "Monitored Service", "Web"));
        assertEquals(40, RelevanceScorer.score(oneMatch, query));
        assertEquals(55, RelevanceScorer.score(twoMatches, query));
    }

    @Test
    public void verifyBestValueOfFieldCounts() {
        final SearchQuery query = new SearchQuery("10.1.1.5");
        final SearchResultItem item = item("node1",
                new Match("ipInterface.ipAddress", "IP Address", "110.1.1.5").asIdentifier(),
                new Match("ipInterface.ipAddress", "IP Address", "10.1.1.5").asIdentifier());
        // Several values of the same field add no bonus
        assertEquals(100, RelevanceScorer.score(item, query));
    }

    @Test
    public void verifyEachWordIsRated() {
        final SearchQuery query = new SearchQuery("core sw1");
        final SearchResultItem wholeWords = item("dal-core-sw1", new Match("label", "Node Label", "dal-core-sw1").asIdentifier());
        final SearchResultItem partialWords = item("score-sw10", new Match("label", "Node Label", "score-sw10").asIdentifier());
        assertEquals(60, RelevanceScorer.score(wholeWords, query));
        assertEquals(30, RelevanceScorer.score(partialWords, query));
    }

    @Test
    public void verifyWholeInputOutranksSeparateWords() {
        final SearchQuery query = new SearchQuery("core sw1");
        final SearchResultItem phrase = item("core sw1", new Match("label", "Node Label", "core sw1").asIdentifier());
        final SearchResultItem words = item("sw1 core", new Match("label", "Node Label", "sw1 core").asIdentifier());
        assertTrue(RelevanceScorer.score(phrase, query) > RelevanceScorer.score(words, query));
    }

    @Test
    public void verifyItemsWithoutMatchesAreRatedByLabel() {
        final SearchQuery query = new SearchQuery("snmp");
        assertEquals(RelevanceScorer.WHOLE_WORD, RelevanceScorer.score(item("Configure SNMP Community Names by IP"), query));
        assertEquals(RelevanceScorer.PREFIX, RelevanceScorer.score(item("SNMP Interface Poller"), query));
    }

    private static SearchResultItem item(final String label, final Match... matches) {
        final SearchResultItem item = new SearchResultItem();
        item.setIdentifier(label);
        item.setLabel(label);
        for (Match match : matches) {
            item.addMatch(match);
        }
        return item;
    }
}
