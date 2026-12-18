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
package org.opennms.netmgt.dao.jaxb;

import java.util.HashSet;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.opennms.features.config.exception.ConfigConversionException;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.ConfigValidator;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.opennms.netmgt.config.jdbc.JdbcDataCollection;
import org.opennms.netmgt.config.jdbc.JdbcDataCollectionConfig;
import org.opennms.netmgt.config.jdbc.JdbcDataCollectionConfigRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rejects JDBC data collection configurations that pass the schema but that the collector can't use: a column type
 * such as {@code timeticks} that the schema allows but {@link org.opennms.netmgt.collection.api.AttributeType}
 * doesn't know, and everything {@link JdbcDataCollectionConfigRules} checks, including the id of the configuration.
 *
 * <p>The configuration manager finds it with {@link java.util.ServiceLoader} and runs it on every write: the v2 and
 * the {@code /rest/cm} REST APIs, the DAO, and the import of the configuration upgrade, which runs before the DAO
 * has started. The upgrade first drops the collections that break a rule, see {@link #prepareImport}, so the other
 * collections of a file are still imported.</p>
 */
public class JdbcDataCollectionConfigValidator implements ConfigValidator {

    private static final Logger LOG = LoggerFactory.getLogger(JdbcDataCollectionConfigValidator.class);

    /** the JSON key of the collections, see {@link JdbcDataCollectionConfig} */
    static final String COLLECTIONS = "jdbc-collection";

    /** the JSON key of the former RRD repository, see {@link JdbcDataCollectionConfig} */
    static final String RRD_REPOSITORY = "rrdRepository";

    @Override
    public String getConfigName() {
        return JdbcDataCollectionConfigDaoCm.CONFIG_NAME;
    }

    @Override
    public void validate(final ConfigUpdateInfo info) {
        final String idProblem = JdbcDataCollectionConfigRules.validateSourceId(info.getConfigId());
        if (idProblem != null) {
            throw new ValidationException(idProblem);
        }
        final JSONObject json = info.getConfigJson();
        if (json == null) {
            throw new ValidationException(String.format("%s config %s is empty.", info.getConfigName(), info.getConfigId()));
        }
        final JdbcDataCollectionConfig config;
        try {
            config = ConfigConvertUtil.jsonToObject(json.toString(), JdbcDataCollectionConfig.class);
        } catch (final ConfigConversionException e) {
            throw new ValidationException(ConfigConvertUtil.rootCauseMessage(e));
        }
        final String problem = JdbcDataCollectionConfigRules.validate(config);
        if (problem != null) {
            throw new ValidationException(problem);
        }
        for (final String warning : JdbcDataCollectionConfigRules.warnings(config)) {
            LOG.warn("JDBC data collection configuration {}: {}", info.getConfigId(), warning);
        }
    }

    /**
     * Drops the collections that {@link #validate} would reject, and every collection after the first of the same
     * name, which the collector ignored, and logs each with the reason. The old DAO read files without any checks,
     * and a collection the collector can't run must not keep the other collections of its file from being imported.
     */
    @Override
    public JSONObject prepareImport(final ConfigUpdateInfo info) {
        final JSONObject json = info.getConfigJson();
        warnIfCustomRrdRepository(info.getConfigId(), json == null ? null : json.optString(RRD_REPOSITORY, null));
        final JSONArray collections = json == null ? null : json.optJSONArray(COLLECTIONS);
        if (collections == null) {
            return json;
        }
        final JSONArray kept = new JSONArray();
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < collections.length(); i++) {
            final Object entry = collections.get(i);
            String problem;
            try {
                final JdbcDataCollection collection = ConfigConvertUtil.jsonToObject(entry.toString(), JdbcDataCollection.class);
                problem = JdbcDataCollectionConfigRules.validateCollection(collection);
                if (problem == null) {
                    final String name = collection.getName().trim();
                    if (!names.add(name)) {
                        problem = "Collection '" + name + "' is defined more than once.";
                    }
                }
            } catch (final ConfigConversionException e) {
                problem = ConfigConvertUtil.rootCauseMessage(e);
            }
            if (problem == null) {
                kept.put(entry);
            } else {
                final String name = entry instanceof JSONObject ? ((JSONObject) entry).optString("name", "") : "";
                LOG.warn("JDBC data collection configuration {}: collection {} is not imported, the collector can't use it: {}",
                        info.getConfigId(), name.isBlank() ? String.valueOf(i + 1) : "'" + name.trim() + "'", problem);
            }
        }
        if (kept.length() == collections.length()) {
            return json;
        }
        final JSONObject result = new JSONObject(json.toString());
        result.put(COLLECTIONS, kept);
        return result;
    }

    /**
     * The collector now always writes to {@link JdbcDataCollectionConfig#rrdBaseDir()}. Write a warning when the
     * former file points to a different directory, because the existing RRD files stay in that directory.
     */
    private static void warnIfCustomRrdRepository(final String configId, final String rrdRepository) {
        if (JdbcDataCollectionConfig.isCustomRrdRepository(rrdRepository)) {
            final String expected = JdbcDataCollectionConfig.rrdBaseDir();
            LOG.warn("JDBC data collection configuration {} sets rrdRepository=\"{}\". JDBC data collection now writes to {}, "
                    + "which comes from rrd.base.dir in opennms.properties. "
                    + "Move the existing RRD files to {}, or set rrd.base.dir so that the two paths are the same.",
                    configId, rrdRepository, expected, expected);
        }
    }
}
