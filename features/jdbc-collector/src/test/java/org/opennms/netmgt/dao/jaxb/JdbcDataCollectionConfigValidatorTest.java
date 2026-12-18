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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.opennms.core.test.ConfigurationTestUtils;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.opennms.netmgt.config.jdbc.JdbcDataCollectionConfig;

public class JdbcDataCollectionConfigValidatorTest {

    private final JdbcDataCollectionConfigValidator validator = new JdbcDataCollectionConfigValidator();

    @Test
    public void importKeepsAValidConfigurationAsIs() throws Exception {
        final JSONObject json = shipped("jdbc-datacollection-config.xml");
        assertSame(json, validator.prepareImport(info("default", json)));
    }

    /**
     * The upgrade must not lose a whole file for one collection the collector can't use: only that collection is
     * left out, and so is every collection after the first of the same name, which the collector ignored.
     */
    @Test
    public void importDropsOnlyTheCollectionsTheCollectorCannotUse() throws Exception {
        final JSONObject json = shipped("jdbc-datacollection-config.xml");
        final JSONArray collections = json.getJSONArray(JdbcDataCollectionConfigValidator.COLLECTIONS);
        final String first = collections.getJSONObject(0).getString("name");
        final int count = collections.length();

        final JSONObject noRrd = new JSONObject(collections.getJSONObject(0).toString());
        noRrd.put("name", "NoRrd");
        noRrd.remove("rrd");
        collections.put(noRrd);
        final JSONObject badType = new JSONObject(collections.getJSONObject(0).toString());
        badType.put("name", "BadType");
        firstQuery(badType).getJSONObject("columns").getJSONArray("column").getJSONObject(0).put("type", "timeticks");
        collections.put(badType);
        collections.put(new JSONObject(collections.getJSONObject(0).toString()));

        final JSONObject prepared = validator.prepareImport(info("default", json));

        assertEquals(count, prepared.getJSONArray(JdbcDataCollectionConfigValidator.COLLECTIONS).length());
        assertEquals(first, prepared.getJSONArray(JdbcDataCollectionConfigValidator.COLLECTIONS).getJSONObject(0).getString("name"));
        assertEquals(json.optString("rrdRepository"), prepared.optString("rrdRepository"));
        // what is left passes as any other write
        validator.validate(info("default", prepared));
    }

    /** The collector runs every query of a collection, also two of the same name. */
    @Test
    public void importKeepsACollectionWithTwoQueriesOfTheSameName() throws Exception {
        final JSONObject json = shipped("jdbc-datacollection.d/postgresql.xml");
        final JSONArray queries = json.getJSONArray(JdbcDataCollectionConfigValidator.COLLECTIONS).getJSONObject(0)
                .getJSONObject("queries").getJSONArray("query");
        queries.put(new JSONObject(queries.getJSONObject(0).toString()));

        assertSame(json, validator.prepareImport(info("postgresql", json)));
        validator.validate(info("postgresql", json));
    }

    @Test
    public void validationAcceptsWhatTheCollectorCopesWith() throws Exception {
        final JSONObject json = shipped("jdbc-datacollection.d/postgresql.xml");
        final JSONObject query = firstQuery(json.getJSONArray(JdbcDataCollectionConfigValidator.COLLECTIONS).getJSONObject(0));
        // truncated by the RRD persister
        query.getJSONObject("columns").getJSONArray("column").getJSONObject(0).put("alias", "an-alias-longer-than-rrdtool-allows");
        query.remove("instance-column");
        validator.validate(info("_custom", json));
    }

    @Test
    public void validationRejectsAnUnsafeId() throws Exception {
        final JSONObject json = shipped("jdbc-datacollection.d/postgresql.xml");
        assertThrows(ValidationException.class, () -> validator.validate(info("-mysql", json)));
    }

    private static JSONObject firstQuery(final JSONObject collection) {
        return collection.getJSONObject("queries").getJSONArray("query").getJSONObject(0);
    }

    private static ConfigUpdateInfo info(final String id, final JSONObject json) {
        return new ConfigUpdateInfo(JdbcDataCollectionConfigDaoCm.CONFIG_NAME, id, json);
    }

    private static JSONObject shipped(final String file) throws Exception {
        try (InputStream in = ConfigurationTestUtils.getInputStreamForConfigFile(file)) {
            return new JSONObject(ConfigConvertUtil.objectToJson(JaxbUtils.unmarshal(JdbcDataCollectionConfig.class, in)));
        }
    }
}
