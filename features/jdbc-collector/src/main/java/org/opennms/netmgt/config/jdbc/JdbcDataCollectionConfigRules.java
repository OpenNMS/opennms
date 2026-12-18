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
package org.opennms.netmgt.config.jdbc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The checks a JDBC data collection configuration must pass before it is stored, beyond what the schema of the
 * configuration manager checks: values the collector cannot work without, value ranges and uniqueness. Nothing the
 * collector copes with is rejected, as the upgrade imports the former files through these rules: an alias longer
 * than RRDtool allows and a query name used twice in a collection only get a {@link #warnings warning}, because the
 * RRD persister truncates the alias and the collector runs both queries.
 *
 * <p>The configuration manager runs them on every write, including the import of the configuration upgrade (see
 * {@link org.opennms.netmgt.dao.jaxb.JdbcDataCollectionConfigValidator}). The v2 REST API checks the same rules on its
 * DTOs first to name the offending field, and the UI mirrors them in
 * {@code ui/src/lib/jdbcDataCollectionValidator.ts}; keep the three in step.</p>
 */
public final class JdbcDataCollectionConfigRules {

    /**
     * The longest datasource name RRDtool can store; the alias of a column becomes that name. The RRD persister
     * truncates a longer one, other time series strategies store it as is.
     */
    public static final int MAX_ALIAS_LENGTH = 19;

    /**
     * The id of a configuration becomes part of the REST path and of the file name of a download, and was the
     * name of a file in {@code jdbc-datacollection.d/}, so it is kept to what is safe in all three. It does not
     * start with '.' (a hidden file, or '..') or '-' (an option on a command line).
     */
    public static final Pattern SOURCE_ID = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9._-]*");

    public static final Pattern RRA = Pattern.compile("RRA:(AVERAGE|MIN|MAX|LAST):\\d*\\.?\\d+:\\d+:\\d+");

    private JdbcDataCollectionConfigRules() {
    }

    /**
     * @return the problem, or null when there is none
     */
    public static String validateSourceId(final String id) {
        if (isBlank(id)) {
            return "The source id is required.";
        }
        if (!SOURCE_ID.matcher(id).matches()) {
            return "Source id '" + id + "' must start with a letter, digit or '_' and contain only letters, digits, '.', '_' and '-'.";
        }
        return null;
    }

    /**
     * @return the first problem of the configuration, or null when there is none
     */
    public static String validate(final JdbcDataCollectionConfig config) {
        if (config == null) {
            return "The configuration is required.";
        }
        final Set<String> names = new HashSet<>();
        for (final JdbcDataCollection collection : orEmpty(config.getJdbcDataCollections())) {
            final String message = validateCollection(collection);
            if (message != null) {
                return message;
            }
            if (!names.add(collection.getName().trim())) {
                return "Collection '" + collection.getName().trim() + "' is defined more than once.";
            }
        }
        return null;
    }

    /**
     * @return what is stored but works differently than configured, e.g. an alias the RRD persister truncates;
     *         empty when there is nothing
     */
    public static List<String> warnings(final JdbcDataCollectionConfig config) {
        final List<String> warnings = new ArrayList<>();
        if (config == null) {
            return warnings;
        }
        for (final JdbcDataCollection collection : orEmpty(config.getJdbcDataCollections())) {
            final Set<String> queryNames = new HashSet<>();
            for (final JdbcQuery query : orEmpty(collection == null ? null : collection.getQueries())) {
                final String queryName = query == null || query.getQueryName() == null ? null : query.getQueryName().trim();
                if (queryName != null && !queryNames.add(queryName)) {
                    warnings.add("Collection '" + collection.getName() + "': " + duplicateQueryWarning(queryName));
                }
                for (final JdbcColumn column : orEmpty(query == null ? null : query.getJdbcColumns())) {
                    final String warning = column == null ? null : aliasWarning(column.getAlias());
                    if (warning != null) {
                        warnings.add("Collection '" + collection.getName() + "', query '" + query.getQueryName() + "': " + warning);
                    }
                }
            }
        }
        return warnings;
    }

    /**
     * The collector runs every query, also one whose name another query of the collection already uses; both store
     * their values in the attribute group of that name and share its availability check.
     */
    public static String duplicateQueryWarning(final String queryName) {
        return "query '" + queryName + "' is defined more than once; the collector runs each of them, and they share one attribute group.";
    }

    /**
     * @return the warning for an alias longer than {@link #MAX_ALIAS_LENGTH}, or null when there is none
     */
    public static String aliasWarning(final String alias) {
        if (alias == null || alias.trim().length() <= MAX_ALIAS_LENGTH) {
            return null;
        }
        return "alias '" + alias.trim() + "' is longer than " + MAX_ALIAS_LENGTH
                + " characters, the longest datasource name RRDtool can store; RRD files store it truncated.";
    }

    /**
     * @return the first problem of the collection, without the checks across collections, or null when there is none
     */
    public static String validateCollection(final JdbcDataCollection collection) {
        if (collection == null) {
            return "The collection is required.";
        }
        if (isBlank(collection.getName())) {
            return "The collection name is required.";
        }
        final String name = collection.getName().trim();
        final JdbcRrd rrd = collection.getJdbcRrd();
        if (rrd == null || rrd.getStep() == null || rrd.getStep() < 1) {
            return "Collection '" + name + "': the RRD step must be a positive number of seconds.";
        }
        final List<String> rras = rrd.getJdbcRras();
        if (rras == null || rras.isEmpty()) {
            return "Collection '" + name + "': at least one RRA is required.";
        }
        for (final String rra : rras) {
            if (rra == null || !RRA.matcher(rra.trim()).matches()) {
                return "Collection '" + name + "': RRA '" + rra + "' is not of the form RRA:<AVERAGE|MIN|MAX|LAST>:<xff>:<steps>:<rows>.";
            }
        }
        final List<JdbcQuery> queries = orEmpty(collection.getQueries());
        for (int i = 0; i < queries.size(); i++) {
            final JdbcQuery query = queries.get(i);
            final String message = validateQuery(query);
            if (message != null) {
                return "Collection '" + name + "', query " + describeQuery(query, i) + ": " + message;
            }
        }
        return null;
    }

    private static String validateQuery(final JdbcQuery query) {
        if (query == null) {
            return "the query is required.";
        }
        if (isBlank(query.getQueryName())) {
            return "the name is required.";
        }
        if (query.getRecheckInterval() < 0) {
            return "the recheck interval must not be negative.";
        }
        if (isBlank(query.getIfType())) {
            return "the interface type is required.";
        }
        if (query.getJdbcStatement() == null || isBlank(query.getJdbcStatement().getJdbcQuery())) {
            return "the SQL statement is required.";
        }
        final List<JdbcColumn> columns = orEmpty(query.getJdbcColumns());
        if (columns.isEmpty()) {
            return "at least one column is required.";
        }
        final Set<String> aliases = new HashSet<>();
        for (int i = 0; i < columns.size(); i++) {
            final JdbcColumn column = columns.get(i);
            final String message = validateColumn(column);
            if (message != null) {
                return "column " + (i + 1) + ": " + message;
            }
            if (!aliases.add(column.getAlias().trim())) {
                return "alias '" + column.getAlias().trim() + "' is used by more than one column.";
            }
        }
        return null;
    }

    private static String validateColumn(final JdbcColumn column) {
        if (column == null) {
            return "the column is required.";
        }
        if (isBlank(column.getColumnName())) {
            return "the name is required.";
        }
        if (column.getDataType() == null) {
            return "the type is required, one of gauge, counter or string.";
        }
        if (isBlank(column.getAlias())) {
            return "the alias is required.";
        }
        return null;
    }

    private static String describeQuery(final JdbcQuery query, final int index) {
        return query == null || isBlank(query.getQueryName()) ? String.valueOf(index + 1) : "'" + query.getQueryName().trim() + "'";
    }

    private static <T> List<T> orEmpty(final List<T> list) {
        return list == null ? List.of() : list;
    }

    private static boolean isBlank(final String value) {
        return value == null || value.trim().isEmpty();
    }
}
