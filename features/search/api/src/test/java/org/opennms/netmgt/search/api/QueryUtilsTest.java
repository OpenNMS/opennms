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
package org.opennms.netmgt.search.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Locale;

import org.junit.Test;

public class QueryUtilsTest {

    @Test
    public void verifyTokenize() {
        assertEquals(List.of("core", "sw1"), QueryUtils.tokenize("  core \t sw1 "));
        assertEquals(List.of("Core", "sw1"), QueryUtils.tokenize("Core sw1 core"));
        assertEquals(List.of(), QueryUtils.tokenize("   "));
        assertEquals(List.of(), QueryUtils.tokenize(null));
    }

    @Test
    public void verifyMatchesAll() {
        assertTrue(QueryUtils.matchesAll("dal-core-sw1", List.of("SW1", "core")));
        assertFalse(QueryUtils.matchesAll("dal-core-sw1", List.of("core", "sw2")));
        assertFalse(QueryUtils.matchesAll(null, List.of("core")));
        assertFalse(QueryUtils.matchesAll("dal-core-sw1", List.of()));
    }

    @Test
    public void verifyMatchesAny() {
        assertTrue(QueryUtils.matchesAny("Cisco", List.of("cisco", "c9300")));
        assertFalse(QueryUtils.matchesAny("Juniper", List.of("cisco", "c9300")));
    }

    @Test
    public void verifyMatchingDoesNotDependOnDefaultLocale() {
        final Locale defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertTrue(QueryUtils.matches("SWITCH-IDF", "idf"));
            assertEquals(List.of("IDF"), QueryUtils.tokenize("IDF idf"));
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }

    @Test
    public void verifyLikeWildcardsAreEscaped() {
        assertEquals("%core\\_sw%", QueryUtils.ilike("core_sw"));
        assertEquals("100\\%", QueryUtils.escapeLike("100%"));
        assertEquals("a\\\\b", QueryUtils.escapeLike("a\\b"));
    }
}
