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

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.PostConstruct;

import org.json.JSONObject;
import org.opennms.features.config.dao.api.ConfigDefinition;
import org.opennms.features.config.exception.ConfigConversionException;
import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.ConfigurationManagerService;
import org.opennms.features.config.service.api.EventType;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.opennms.protocols.xml.config.XmlDataCollection;
import org.opennms.protocols.xml.config.XmlDataCollectionConfig;
import org.opennms.protocols.xml.config.XmlGroups;
import org.opennms.protocols.xml.config.XmlSource;
import org.opennms.protocols.xml.dao.XmlDataCollectionConfigDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Reads the XML collector configuration from the configuration manager.
 *
 * <p>It is stored as two configurations:</p>
 * <ul>
 *     <li>{@value #CONFIG_NAME}: the former {@code etc/xml-datacollection-config.xml}, one configuration only.</li>
 *     <li>{@value #GROUPS_CONFIG_NAME}: the group files the {@code <import-groups>} referred to (usually
 *     {@code etc/xml-datacollection/*.xml}, but any path below {@code etc} was allowed), one
 *     configuration per file. The configId is the file name without {@code .xml}.</li>
 * </ul>
 *
 * <p>An {@code <import-groups>} entry of a source names a group configuration. Both the configId
 * ({@code elasticsearch-cluster-stats}) and the former file path ({@code xml-datacollection/elasticsearch-cluster-stats.xml})
 * are accepted, so configurations imported from {@code etc} keep working unchanged. The groups are appended to the
 * source's own groups, as they were when they were read from files.</p>
 *
 * <p>The resolved configuration is cached and dropped whenever either configuration changes, so edits take effect
 * with the next collection, without a restart. This also covers changes to a group alone, which the file based DAO
 * never noticed.</p>
 *
 * <p>The collected values are always written to {@code ${rrd.base.dir}/snmp/}, as SNMP data collection does, because
 * the graphs only find RRD files below {@code rrd.base.dir}. A stored {@code rrdRepository} is kept, so that old files
 * still import, but it is ignored; a warning names it if it points to another directory.</p>
 */
public class XmlDataCollectionConfigDaoCm implements XmlDataCollectionConfigDao {

    private static final Logger LOG = LoggerFactory.getLogger(XmlDataCollectionConfigDaoCm.class);

    public static final String CONFIG_NAME = "xml-datacollection-config";
    public static final String GROUPS_CONFIG_NAME = "xml-datacollection-groups";

    private static final String XML_EXTENSION = ".xml";

    private ConfigurationManagerService configurationManagerService;

    /** incremented with every change, so a change that arrives while loading is not lost */
    private final AtomicLong generation = new AtomicLong();

    private volatile XmlDataCollectionConfig config;

    /** the custom repositories already warned about, so a reload does not repeat the warning */
    private final Set<String> warnedRrdRepositories = ConcurrentHashMap.newKeySet();

    public XmlDataCollectionConfigDaoCm() {
    }

    /**
     * For use outside of Spring: registers the change handlers right away.
     */
    public XmlDataCollectionConfigDaoCm(final ConfigurationManagerService configurationManagerService) {
        setConfigurationManagerService(configurationManagerService);
        registerHandlers();
    }

    /**
     * Required, so a context without a configuration manager fails at startup instead of at the first collection.
     */
    @Autowired
    public void setConfigurationManagerService(final ConfigurationManagerService configurationManagerService) {
        this.configurationManagerService = Objects.requireNonNull(configurationManagerService);
    }

    /**
     * The configId of the group configuration an {@code <import-groups>} entry refers to.
     *
     * @param importGroup a configId or a path relative to {@code etc}, e.g. {@code xml-datacollection/foo.xml}
     * @return the configId, e.g. {@code foo}
     */
    public static String toGroupsConfigId(final String importGroup) {
        String id = importGroup.trim().replace('\\', '/');
        id = id.substring(id.lastIndexOf('/') + 1);
        // case sensitive, like the upgrade that named the configuration after the file: foo.XML became foo.XML
        if (id.endsWith(XML_EXTENSION)) {
            id = id.substring(0, id.length() - XML_EXTENSION.length());
        }
        return id;
    }

    @Override
    public XmlDataCollectionConfig getConfig() {
        XmlDataCollectionConfig current = config;
        if (current == null) {
            synchronized (this) {
                current = config;
                if (current == null) {
                    final long loading = generation.get();
                    current = load();
                    if (loading == generation.get()) {
                        // nothing changed while loading
                        config = current;
                    }
                }
            }
        }
        return current;
    }

    @Override
    public XmlDataCollection getDataCollectionByName(final String name) {
        return getConfig().getDataCollectionByName(name);
    }

    @Override
    public XmlDataCollection getDataCollectionByIndex(final int idx) {
        return getConfig().getXmlDataCollections().get(idx);
    }

    /**
     * Drops the cached configuration, the next access reads it again from the configuration manager.
     */
    public void reload() {
        LOG.debug("XML data collection configuration changed, reloading it with the next access.");
        generation.incrementAndGet();
        config = null;
    }

    private XmlDataCollectionConfig load() {
        final long start = System.currentTimeMillis();
        final Optional<XmlDataCollectionConfig> json = XmlDataCollectionConfigStorage.readConfig(configurationManagerService);
        if (json.isEmpty()) {
            // The upgrade stores the shipped or the user's configuration, so none is there only if the upgrade could not import it.
            LOG.error("No configuration {}/{} is stored, the XML collector collects nothing. If the upgrade could not import "
                            + "etc/xml-datacollection-config.xml, its log names the error: fix the file and import it with \"Import XML files\" "
                            + "on the Upload / download tab of Admin > Configure XML Data Collection.",
                    CONFIG_NAME, ConfigDefinition.DEFAULT_CONFIG_ID);
            final XmlDataCollectionConfig empty = new XmlDataCollectionConfig();
            empty.setRrdRepository(rrdRepository());
            return empty;
        }
        final XmlDataCollectionConfig loaded = json.get();
        final String rrdRepository = rrdRepository();
        warnIfCustomRrdRepository(loaded.getRrdRepository(), rrdRepository);
        loaded.setRrdRepository(rrdRepository);
        // One access for all group files: the configuration manager parses the whole set on every access.
        final Map<String, JSONObject> groupFiles = loaded.getXmlDataCollections().stream()
                .flatMap(collection -> collection.getXmlSources().stream())
                .anyMatch(XmlSource::hasImportGroups)
                ? XmlDataCollectionConfigStorage.storedGroupFiles(configurationManagerService)
                : Map.of();
        for (final XmlDataCollection collection : loaded.getXmlDataCollections()) {
            for (final XmlSource source : collection.getXmlSources()) {
                importGroups(collection, source, groupFiles);
            }
        }
        LOG.info("Loaded XML data collection configuration with {} collections in {} ms.",
                loaded.getXmlDataCollections().size(), System.currentTimeMillis() - start);
        return loaded;
    }

    /**
     * @return the directory the XML collector writes to: {@code ${rrd.base.dir}/snmp/}, like SNMP data collection
     */
    static String rrdRepository() {
        return System.getProperty("rrd.base.dir", "/opt/opennms/share/rrd") + "/snmp/";
    }

    private void warnIfCustomRrdRepository(final String stored, final String expected) {
        if (isCustomRrdRepository(stored, expected) && warnedRrdRepositories.add(stored)) {
            LOG.warn("The XML data collection configuration sets rrdRepository=\"{}\". This value is ignored: the XML collector writes to {}, "
                            + "which comes from rrd.base.dir in opennms.properties. Move the existing RRD files to {}, or set rrd.base.dir "
                            + "so that the two paths are the same.",
                    stored, expected, expected);
        }
    }

    /**
     * Package-private for testing.
     *
     * @return true if {@code stored} names another directory than {@code expected}; false for a blank value and for a
     *         value with an unresolved {@code ${...}} placeholder, e.g. the shipped {@code ${install.share.dir}/rrd/snmp/}
     */
    static boolean isCustomRrdRepository(final String stored, final String expected) {
        if (stored == null || stored.isBlank() || stored.contains("${")) {
            return false;
        }
        try {
            return !Paths.get(stored.trim()).normalize().equals(Paths.get(expected).normalize());
        } catch (final InvalidPathException e) {
            return true;
        }
    }

    private void importGroups(final XmlDataCollection collection, final XmlSource source, final Map<String, JSONObject> groupFiles) {
        if (!source.hasImportGroups()) {
            return;
        }
        for (final String importGroup : source.getImportGroupsList()) {
            final String groupsId = toGroupsConfigId(importGroup);
            final JSONObject stored = groupFiles.get(groupsId);
            if (stored == null) {
                LOG.error("Collection {}, source {}: imported groups '{}' not found (configuration {}/{}), the source collects without them.",
                        collection.getName(), source.getUrl(), importGroup, GROUPS_CONFIG_NAME, groupsId);
                continue;
            }
            final XmlGroups groups;
            try {
                // converted for each import, so every source gets its own group objects
                groups = XmlDataCollectionConfigStorage.fromJson(stored, XmlGroups.class);
            } catch (ConfigConversionException e) {
                // e.g. stored before a schema change; don't let it break the other groups and collections
                LOG.error("Collection {}, source {}: imported groups '{}' (configuration {}/{}) can not be read and are ignored: {}",
                        collection.getName(), source.getUrl(), importGroup, GROUPS_CONFIG_NAME, groupsId, ConfigConvertUtil.rootCauseMessage(e));
                continue;
            }
            LOG.debug("Adding {} groups of {}/{} to source {} of collection {}.",
                    groups.getXmlGroups().size(), GROUPS_CONFIG_NAME, groupsId, source.getUrl(), collection.getName());
            source.getXmlGroups().addAll(groups.getXmlGroups());
        }
    }

    /**
     * Registers the handlers that drop the cached configuration whenever one of the two configurations changes.
     */
    @PostConstruct
    public void registerHandlers() {
        final ConfigurationManagerService cms = Objects.requireNonNull(configurationManagerService, "configurationManagerService");
        for (final String configName : new String[]{CONFIG_NAME, GROUPS_CONFIG_NAME}) {
            final ConfigUpdateInfo anyId = new ConfigUpdateInfo(configName, ConfigUpdateInfo.WILDCARD_ID);
            for (final EventType type : new EventType[]{EventType.CREATE, EventType.UPDATE, EventType.DELETE}) {
                cms.registerEventHandler(type, anyId, info -> reload());
            }
        }
    }
}
