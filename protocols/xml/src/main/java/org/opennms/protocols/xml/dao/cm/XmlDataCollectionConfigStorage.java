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

package org.opennms.protocols.xml.dao.cm;

import static org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigDaoCm.CONFIG_NAME;
import static org.opennms.protocols.xml.dao.cm.XmlDataCollectionConfigDaoCm.GROUPS_CONFIG_NAME;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.json.JSONArray;
import org.json.JSONObject;
import org.opennms.features.config.dao.api.ConfigData;
import org.opennms.features.config.dao.api.ConfigDefinition;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.features.config.service.api.JsonAsString;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.opennms.protocols.xml.config.XmlDataCollectionConfig;
import org.opennms.protocols.xml.config.XmlGroups;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads and writes the two configurations of the XML collector as they are stored in the configuration manager,
 * that is without the {@code import-groups} resolution {@link XmlDataCollectionConfigDaoCm} applies for the
 * collector. Shared by that DAO and the configuration REST service, so the conversion between JSON and the
 * {@code org.opennms.protocols.xml.config} model lives in one place.
 */
public final class XmlDataCollectionConfigStorage {

    private static final Logger LOG = LoggerFactory.getLogger(XmlDataCollectionConfigStorage.class);

    static final String CONFIG_ID = ConfigDefinition.DEFAULT_CONFIG_ID;

    private XmlDataCollectionConfigStorage() {
    }

    /** @return the stored configuration as is, without resolved {@code import-groups} */
    public static Optional<XmlDataCollectionConfig> readConfig(final ConfigurationManagerService cms) {
        return cms.getJSONConfiguration(CONFIG_NAME, CONFIG_ID).map(json -> fromJson(json, XmlDataCollectionConfig.class));
    }

    public static void writeConfig(final ConfigurationManagerService cms, final XmlDataCollectionConfig config) {
        final JsonAsString json = toJson(config);
        if (cms.getJSONConfiguration(CONFIG_NAME, CONFIG_ID).isPresent()) {
            cms.updateConfiguration(CONFIG_NAME, CONFIG_ID, json, true);
        } else {
            cms.registerConfiguration(CONFIG_NAME, CONFIG_ID, json);
        }
    }

    /** @return the ids of every stored group file, read with one access to the configuration manager */
    public static Set<String> groupFileIds(final ConfigurationManagerService cms) {
        return new TreeSet<>(storedGroupFiles(cms).keySet());
    }

    /**
     * Reads every group file with one access to the configuration manager, which loads and parses the whole set on
     * each access, even when it is asked for a single one.
     *
     * @return every group file, sorted by id
     */
    public static Map<String, XmlGroups> readGroupFiles(final ConfigurationManagerService cms) {
        final Map<String, XmlGroups> groupFiles = new TreeMap<>();
        storedGroupFiles(cms).forEach((id, json) -> groupFiles.put(id, fromJson(json, XmlGroups.class)));
        return groupFiles;
    }

    public static Optional<XmlGroups> readGroupFile(final ConfigurationManagerService cms, final String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(storedGroupFiles(cms).get(id)).map(json -> fromJson(json, XmlGroups.class));
    }

    /** Stores a group file, as a new one unless {@code exists}. */
    public static void writeGroupFile(final ConfigurationManagerService cms, final String id, final XmlGroups groups, final boolean exists) {
        if (exists) {
            cms.updateConfiguration(GROUPS_CONFIG_NAME, id, toJson(groups), true);
        } else {
            cms.registerConfiguration(GROUPS_CONFIG_NAME, id, toJson(groups));
        }
    }

    public static void deleteGroupFile(final ConfigurationManagerService cms, final String id) {
        cms.unregisterConfiguration(GROUPS_CONFIG_NAME, id);
    }

    public static JsonAsString toJson(final Object config) {
        return new JsonAsString(ConfigConvertUtil.objectToJson(config));
    }

    /** Converts a stored configuration, see {@link #withoutEmptyContainers(JSONObject)}. */
    static <T> T fromJson(final JSONObject json, final Class<T> type) {
        return ConfigConvertUtil.jsonToObject(withoutEmptyContainers(new JSONObject(json.toString())).toString(), type);
    }

    /**
     * Removes empty objects and arrays. The configuration manager fills in an empty object for every optional child
     * missing in a stored configuration, e.g. {@code "request":{"parameter":[],"header":[]}} for a source without
     * request. Read as is, such a source would get a {@link org.opennms.protocols.xml.config.Request} where the XML
     * configuration had none.
     *
     * <p>An explicit but empty element is removed as well, so {@code <request/>} is read as no request at all. That
     * is equivalent: an empty request means the defaults ({@code GET}, no parameters or headers), and so does a
     * missing one.</p>
     */
    static JSONObject withoutEmptyContainers(final JSONObject json) {
        for (final String key : new ArrayList<>(json.keySet())) {
            final Object value = json.get(key);
            if (value instanceof JSONObject) {
                withoutEmptyContainers((JSONObject) value);
                if (((JSONObject) value).isEmpty()) {
                    json.remove(key);
                }
            } else if (value instanceof JSONArray) {
                final JSONArray array = (JSONArray) value;
                for (final Object item : array) {
                    if (item instanceof JSONObject) {
                        withoutEmptyContainers((JSONObject) item);
                    }
                }
                if (array.isEmpty()) {
                    json.remove(key);
                }
            }
        }
        return json;
    }

    /** @return the group files as stored, by id; one access to the configuration manager */
    static Map<String, JSONObject> storedGroupFiles(final ConfigurationManagerService cms) {
        return stored(cms, GROUPS_CONFIG_NAME);
    }

    private static Map<String, JSONObject> stored(final ConfigurationManagerService cms, final String configName) {
        return cms.getConfigData(configName)
                .map(ConfigData::getConfigs)
                .map(configs -> (Map<String, JSONObject>) new TreeMap<>(configs))
                .orElseGet(TreeMap::new);
    }

    // ------------------------------------------------------------ snapshot

    /**
     * Takes a copy of both configurations as stored, to put them back with {@link Snapshot#restore()} when a change
     * that spans several configurations fails part way.
     */
    public static Snapshot snapshot(final ConfigurationManagerService cms) {
        final Map<String, String> groupFiles = new TreeMap<>();
        storedGroupFiles(cms).forEach((id, json) -> groupFiles.put(id, json.toString()));
        final JSONObject config = stored(cms, CONFIG_NAME).get(CONFIG_ID);
        return new Snapshot(cms, config == null ? null : config.toString(), groupFiles);
    }

    public static final class Snapshot {
        private final ConfigurationManagerService cms;
        private final String config;
        private final Map<String, String> groupFiles;

        private Snapshot(final ConfigurationManagerService cms, final String config, final Map<String, String> groupFiles) {
            this.cms = cms;
            this.config = config;
            this.groupFiles = groupFiles;
        }

        /**
         * Puts both configurations back as they were. Every step is tried, even when an earlier one fails; failures
         * are logged.
         *
         * @return true when every step succeeded
         */
        public boolean restore() {
            boolean restored = true;
            final Set<String> current = groupFileIds(cms);
            for (final Map.Entry<String, String> groupFile : groupFiles.entrySet()) {
                restored &= attempt("group file " + groupFile.getKey(), () -> {
                    final JsonAsString json = new JsonAsString(groupFile.getValue());
                    if (current.contains(groupFile.getKey())) {
                        cms.updateConfiguration(GROUPS_CONFIG_NAME, groupFile.getKey(), json, true);
                    } else {
                        cms.registerConfiguration(GROUPS_CONFIG_NAME, groupFile.getKey(), json);
                    }
                });
            }
            for (final String id : current) {
                if (!groupFiles.containsKey(id)) {
                    restored &= attempt("group file " + id, () -> cms.unregisterConfiguration(GROUPS_CONFIG_NAME, id));
                }
            }
            restored &= attempt("configuration " + CONFIG_NAME, () -> {
                final boolean exists = cms.getJSONConfiguration(CONFIG_NAME, CONFIG_ID).isPresent();
                if (config == null) {
                    if (exists) {
                        cms.unregisterConfiguration(CONFIG_NAME, CONFIG_ID);
                    }
                } else if (exists) {
                    cms.updateConfiguration(CONFIG_NAME, CONFIG_ID, new JsonAsString(config), true);
                } else {
                    cms.registerConfiguration(CONFIG_NAME, CONFIG_ID, new JsonAsString(config));
                }
            });
            return restored;
        }

        private static boolean attempt(final String what, final Runnable step) {
            try {
                step.run();
                return true;
            } catch (final RuntimeException e) {
                LOG.error("Failed to restore the XML collector {}.", what, e);
                return false;
            }
        }
    }
}
