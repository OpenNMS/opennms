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

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.json.JSONObject;
import org.opennms.features.config.exception.ConfigConversionException;
import org.opennms.features.config.exception.ConfigNotFoundException;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.features.config.service.api.ConfigUpdateInfo;
import org.opennms.features.config.service.api.JsonAsString;
import org.opennms.features.config.service.impl.AbstractCmJaxbConfigDao;
import org.opennms.features.config.service.util.ConfigConvertUtil;
import org.opennms.netmgt.config.httpdatacollection.HttpDatacollectionConfig;
import org.opennms.netmgt.dao.api.HttpCollectionConfigDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads and writes the HTTP collector configuration through Config Management.
 *
 * <p>Updates only refresh the cached config (the default update callback). No daemon reload is
 * needed: the HttpCollector resolves its collection from this DAO on every collection attempt.</p>
 *
 * <p>The upgrade stores the user's or the shipped configuration, so none is stored only if the upgrade could not
 * import etc/http-datacollection-config.xml. Then {@link #getConfig()} returns an empty configuration with the default
 * RRD repository: the HTTP collector collects nothing and the REST API shows no collections. The first write stores
 * a configuration.</p>
 *
 * <p>The HTTP collector writes its RRD files to {@code ${rrd.base.dir}/snmp/}, as SNMP data collection does: graphs
 * find RRD files only below {@code rrd.base.dir}. The schema keeps the {@code rrdRepository} attribute, so that old
 * files still import, but a stored value is replaced by that directory when the configuration is read.</p>
 */
public class DefaultHttpCollectionConfigDao extends AbstractCmJaxbConfigDao<HttpDatacollectionConfig> implements HttpCollectionConfigDao {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultHttpCollectionConfigDao.class);

    /** true while no configuration is stored and that has been logged, so that it is logged once and not on every collection */
    private final AtomicBoolean missingLogged = new AtomicBoolean(false);

    /** the last stored rrdRepository that differed from {@link HttpCollectionConfigDao#rrdRepository()} and was logged, so that it is logged once */
    private final AtomicReference<String> loggedRrdRepository = new AtomicReference<>();

    public DefaultHttpCollectionConfigDao() {
        super(HttpDatacollectionConfig.class, "HTTP Data Collection Config");
    }

    @Override
    public String getConfigName() {
        return HttpDatacollectionConfig.CM_CONFIG_NAME;
    }

    /**
     * Also registers the update callback when no configuration is stored yet: the base class registers it only for the
     * stored ones, so the cache would never see the updates after the first write.
     */
    @Override
    public void postConstruct() {
        super.postConstruct();
        if (!configurationManagerService.getConfigIds(getConfigName()).contains(getDefaultConfigId())) {
            addOnReloadedCallback(getDefaultConfigId(), getUpdateCallback());
        }
    }

    /**
     * Rejects configs that pass the schema but can't be read back, e.g. attribute types such as
     * {@code timeticks} that the schema allows but the collector doesn't support.
     */
    @Override
    public Consumer<ConfigUpdateInfo> getValidationCallback() {
        return configUpdateInfo -> {
            final JSONObject json = configUpdateInfo.getConfigJson();
            if (json == null) {
                throw new ValidationException(String.format("%s config is empty.", configUpdateInfo.getConfigName()));
            }
            try {
                ConfigConvertUtil.jsonToObject(json.toString(), HttpDatacollectionConfig.class);
            } catch (final ConfigConversionException e) {
                throw new ValidationException(ConfigConvertUtil.rootCauseMessage(e));
            }
        };
    }

    @Override
    public HttpDatacollectionConfig getConfig() {
        final HttpDatacollectionConfig config;
        try {
            config = this.getConfig(this.getDefaultConfigId());
        } catch (final ConfigNotFoundException e) {
            if (missingLogged.compareAndSet(false, true)) {
                LOG.error("No configuration {}/{} is stored, the HTTP collector collects nothing. If the upgrade could not import "
                                + "etc/http-datacollection-config.xml, its log names the error: fix the file and import it with \"Upload file\" "
                                + "on the Upload / download tab of Admin > Configure HTTP Data Collection.",
                        getConfigName(), getDefaultConfigId());
            }
            // not cached: the next call reads the configuration as soon as one is stored
            return emptyConfig();
        }
        missingLogged.set(false);
        return config;
    }

    /**
     * Replaces the stored RRD repository with {@link HttpCollectionConfigDao#rrdRepository()}, and logs a warning once if they differ.
     */
    @Override
    public HttpDatacollectionConfig loadConfig(final String configId) {
        final HttpDatacollectionConfig config = super.loadConfig(configId);
        final String stored = config.getRrdRepository();
        final String rrdRepository = HttpCollectionConfigDao.rrdRepository();
        if (isCustomRrdRepository(stored, rrdRepository)) {
            if (!Objects.equals(loggedRrdRepository.getAndSet(stored), stored)) {
                LOG.warn("The HTTP collector configuration sets rrdRepository=\"{}\". This value is ignored: the HTTP collector writes to {}, "
                                + "which comes from rrd.base.dir in opennms.properties. Move the existing RRD files to {}, "
                                + "or set rrd.base.dir so that the two paths are the same.",
                        stored, rrdRepository, rrdRepository);
            }
        } else {
            loggedRrdRepository.set(null);
        }
        config.setRrdRepository(rrdRepository);
        return config;
    }

    @Override
    public void replaceConfig(final HttpDatacollectionConfig config) {
        if (config == null) {
            return;
        }
        final String json = ConfigConvertUtil.objectToJson(config);
        if (configurationManagerService.getJSONStrConfiguration(getConfigName(), getDefaultConfigId()).isPresent()) {
            this.updateConfig(this.getDefaultConfigId(), json, true);
        } else {
            configurationManagerService.registerConfiguration(getConfigName(), getDefaultConfigId(), new JsonAsString(json));
        }
    }

    /**
     * @return the configuration used while none is stored: no collections, and the RRD repository the shipped
     *         configuration uses
     */
    static HttpDatacollectionConfig emptyConfig() {
        final HttpDatacollectionConfig config = new HttpDatacollectionConfig();
        config.setRrdRepository(HttpCollectionConfigDao.rrdRepository());
        return config;
    }

    static boolean isCustomRrdRepository(final String rrdRepository, final String expected) {
        if (rrdRepository == null || rrdRepository.isBlank()) {
            return false;
        }
        try {
            return !Paths.get(rrdRepository.trim()).normalize().equals(Paths.get(expected).normalize());
        } catch (final InvalidPathException e) {
            return true;
        }
    }
}
