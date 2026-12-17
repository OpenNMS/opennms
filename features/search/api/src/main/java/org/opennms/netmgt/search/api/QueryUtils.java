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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public abstract class QueryUtils {

    private QueryUtils() {}

    public static Object ilike(String input) {
        return "%" + escapeLike(input) + "%";
    }

    /**
     * Escapes the wildcards of a LIKE pattern, so the input is matched literally.
     */
    public static String escapeLike(String input) {
        return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public static boolean equals(Integer checkMe, String input) {
        if (checkMe == null) {
            return false;
        }
        return checkMe.toString().equals(input);
    }

    public static boolean matches(String checkMe, String input) {
        if (checkMe == null) {
            return false;
        }
        return checkMe.toLowerCase(Locale.ROOT).contains(input.toLowerCase(Locale.ROOT));
    }

    /**
     * Splits the input at whitespace. Words which only differ in case are returned once.
     */
    public static List<String> tokenize(String input) {
        if (input == null) {
            return List.of();
        }
        final Map<String, String> tokens = new LinkedHashMap<>();
        for (String token : input.trim().split("\\s+")) {
            if (!token.isEmpty()) {
                tokens.putIfAbsent(token.toLowerCase(Locale.ROOT), token);
            }
        }
        return List.copyOf(tokens.values());
    }

    /**
     * @return the token and the other notations in which a stored value may contain it.
     */
    public static List<String> variants(String token) {
        final List<String> variants = new ArrayList<>();
        variants.add(token);
        variants.addAll(Ipv6Terms.expand(token));
        return variants;
    }

    /**
     * @return true if <code>checkMe</code> contains a variant of every token, ignoring case.
     */
    public static boolean matchesAllVariants(String checkMe, Collection<String> tokens) {
        if (checkMe == null || tokens.isEmpty()) {
            return false;
        }
        return tokens.stream().allMatch(token -> matchesAny(checkMe, variants(token)));
    }

    /**
     * @return true if every token occurs in <code>checkMe</code>, ignoring case.
     */
    public static boolean matchesAll(String checkMe, Collection<String> tokens) {
        if (checkMe == null || tokens.isEmpty()) {
            return false;
        }
        return tokens.stream().allMatch(token -> matches(checkMe, token));
    }

    /**
     * @return true if at least one token occurs in <code>checkMe</code>, ignoring case.
     */
    public static boolean matchesAny(String checkMe, Collection<String> tokens) {
        if (checkMe == null) {
            return false;
        }
        return tokens.stream().anyMatch(token -> matches(checkMe, token));
    }

    /**
     * @return true if at least one of the values contains every token, ignoring case.
     */
    public static boolean anyMatchesAll(List<String> checkMe, Collection<String> tokens) {
        if (checkMe != null) {
            return checkMe.stream().anyMatch(it -> matchesAll(it, tokens));
        }
        return false;
    }

    public static boolean matches(List<String> checkMe, String input) {
        if (checkMe != null) {
            return checkMe.stream().anyMatch(it -> matches(it, input));
        }
        return false;
    }

    public static <T> List<T> shrink(List<T> input, int maxResults) {
        Objects.requireNonNull(input);
        final List<T> subList = input.subList(0, Math.min(maxResults, input.size()));
        return subList;
    }

    public static String getFirstMatch(List<String> aliases, String input) {
        return aliases.stream().filter(alias -> matches(alias, input)).findFirst()
                .orElseThrow(() -> new RuntimeException("Could not find any match"));
    }

    public static String getFirstMatch(List<String> aliases, Collection<String> tokens) {
        return aliases.stream().filter(alias -> matchesAll(alias, tokens)).findFirst()
                .orElseThrow(() -> new RuntimeException("Could not find any match"));
    }
}