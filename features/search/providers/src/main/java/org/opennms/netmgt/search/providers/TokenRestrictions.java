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

import org.opennms.core.criteria.restrictions.Restriction;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.netmgt.search.api.QueryUtils;
import org.opennms.netmgt.search.api.SearchQuery;

/**
 * Builds the restrictions for the words of a {@link SearchQuery}.
 */
public abstract class TokenRestrictions {

    private TokenRestrictions() {}

    /**
     * Every token must occur in the attribute, in any order.
     */
    public static Restriction ilikeAll(final String attribute, final List<String> tokens) {
        return Restrictions.all(tokens.stream()
                .map(token -> (Restriction) Restrictions.ilike(attribute, QueryUtils.ilike(token)))
                .toList());
    }

    /**
     * Every token must occur in at least one of the attributes.
     */
    public static Restriction ilikeAllInAny(final List<String> attributes, final List<String> tokens) {
        return Restrictions.all(tokens.stream()
                .map(token -> (Restriction) Restrictions.any(attributes.stream()
                        .map(attribute -> (Restriction) Restrictions.ilike(attribute, QueryUtils.ilike(token)))
                        .toList()))
                .toList());
    }

    /**
     * The attribute must start with the first token and contain the others.
     */
    public static Restriction startsWith(final String attribute, final List<String> tokens) {
        final Restriction prefix = Restrictions.ilike(attribute, QueryUtils.escapeLike(tokens.get(0)) + "%");
        if (tokens.size() == 1) {
            return prefix;
        }
        return Restrictions.and(prefix, ilikeAll(attribute, tokens.subList(1, tokens.size())));
    }

    /**
     * A variant of every token must occur in the attribute, see {@link QueryUtils#variants(String)}.
     */
    public static Restriction ilikeAllVariants(final String attribute, final List<String> tokens) {
        return Restrictions.all(tokens.stream()
                .map(token -> (Restriction) Restrictions.any(QueryUtils.variants(token).stream()
                        .map(variant -> (Restriction) Restrictions.ilike(attribute, QueryUtils.ilike(variant)))
                        .toList()))
                .toList());
    }

    /**
     * The attribute must start with a variant of the first token and contain a variant of the others.
     */
    public static Restriction startsWithVariant(final String attribute, final List<String> tokens) {
        final Restriction prefix = Restrictions.any(QueryUtils.variants(tokens.get(0)).stream()
                .map(variant -> (Restriction) Restrictions.ilike(attribute, QueryUtils.escapeLike(variant) + "%"))
                .toList());
        if (tokens.size() == 1) {
            return prefix;
        }
        return Restrictions.and(prefix, ilikeAllVariants(attribute, tokens.subList(1, tokens.size())));
    }
}
