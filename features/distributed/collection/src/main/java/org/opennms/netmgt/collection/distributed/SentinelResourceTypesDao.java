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
package org.opennms.netmgt.collection.distributed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.opennms.features.distributed.kvstore.api.JsonStore;
import org.opennms.netmgt.config.AbstractResourceTypesDao;
import org.opennms.netmgt.config.dao.common.api.ConfigDaoConstants;
import org.opennms.netmgt.config.dao.common.impl.PollingJsonStoreReloadableConfigContainer;
import org.opennms.netmgt.config.datacollection.ResourceType;
import org.opennms.netmgt.config.datacollection.ResourceTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;

/**
 * The resource types of Sentinel: the ones of its own data collection configuration and the ones core stores in the
 * configuration manager and publishes to the {@link JsonStore}.
 *
 * <p>The JSON store is optional (it is only there if a feature such as {@code sentinel-jsonstore-postgres} is
 * installed), so it is bound and unbound at runtime, see {@link #bindJsonStore(JsonStore)}. Without one, only the
 * resource types of the data collection configuration are known, and the lookup never waits for a store.</p>
 *
 * <p>The JSON store is read by a {@link PollingJsonStoreReloadableConfigContainer}, lazily and at most once per polling
 * interval. Resource types are looked up while telemetry is processed, so unlike the container's default, a read is
 * tried only once and never blocks: if the document is missing or can't be read, the last resource types read are
 * kept (none before the first successful read) and the next attempt is made after the interval.</p>
 */
public class SentinelResourceTypesDao extends AbstractResourceTypesDao {
    private static final Logger LOG = LoggerFactory.getLogger(SentinelResourceTypesDao.class);

    public static final long DEFAULT_POLLING_INTERVAL_MS = TimeUnit.SECONDS.toMillis(30);

    private final long pollingIntervalMs;
    /** the bound JSON store and its container, null while no JSON store is bound */
    private volatile JsonStore jsonStore;
    private volatile PollingJsonStoreReloadableConfigContainer<ResourceTypes> container;
    private volatile boolean noJsonStoreLogged = false;

    private volatile List<ResourceType> resourceTypes = Collections.emptyList();
    private volatile long lastUpdate = 0;
    /** the document last read from the container, null before the first successful read */
    private volatile ResourceTypes lastRead;
    /** until a document was read, the container would try on every call: throttle it */
    private volatile long nextCheckWithoutDocument = 0;
    private volatile boolean failureLogged = false;

    public SentinelResourceTypesDao() {
        this(DEFAULT_POLLING_INTERVAL_MS);
    }

    /**
     * @param pollingIntervalMs a negative value polls on every lookup (for tests)
     */
    public SentinelResourceTypesDao(final long pollingIntervalMs) {
        this.pollingIntervalMs = pollingIntervalMs;
    }

    public SentinelResourceTypesDao(final JsonStore jsonStore, final long pollingIntervalMs) {
        this(pollingIntervalMs);
        bindJsonStore(Objects.requireNonNull(jsonStore));
    }

    /**
     * Reads the resource types from this JSON store from now on. The resource types known so far are kept until the
     * store has a document.
     */
    public synchronized void bindJsonStore(final JsonStore jsonStore) {
        if (jsonStore == null) {
            return;
        }
        this.jsonStore = jsonStore;
        this.container = new PollingJsonStoreReloadableConfigContainer<>(jsonStore, JSON_STORE_KEY,
                ConfigDaoConstants.JSON_KEY_STORE_CONTEXT, ResourceTypes.class, pollingIntervalMs,
                Retry.of("sentinelResourceTypes", RetryConfig.custom().maxAttempts(1).build()));
        this.lastRead = null;
        this.nextCheckWithoutDocument = 0;
        this.failureLogged = false;
        this.noJsonStoreLogged = false;
        LOG.info("JSON store bound, reading the resource types published by OpenNMS from it.");
    }

    /**
     * Stops reading from the JSON store. The resource types read last are kept.
     */
    public synchronized void unbindJsonStore(final JsonStore jsonStore) {
        if (jsonStore == null || jsonStore != this.jsonStore) {
            return;
        }
        this.jsonStore = null;
        this.container = null;
        LOG.info("JSON store unbound, keeping the {} resource types read last.", resourceTypes.size());
    }

    @Override
    protected List<ResourceType> getStoredResourceTypes() {
        poll();
        return resourceTypes;
    }

    @Override
    protected long getStoredLastUpdate() {
        poll();
        return lastUpdate;
    }

    private void poll() {
        final PollingJsonStoreReloadableConfigContainer<ResourceTypes> container = this.container;
        if (container == null) {
            if (!noJsonStoreLogged) {
                noJsonStoreLogged = true;
                LOG.warn("No JSON store is available, so the resource types stored on OpenNMS are unknown: only the resource types "
                        + "of the data collection configuration are used. Install the feature sentinel-jsonstore-postgres to read them.");
            }
            return;
        }
        final long now = System.currentTimeMillis();
        if (lastRead == null) {
            if (now < nextCheckWithoutDocument) {
                return;
            }
            nextCheckWithoutDocument = now + pollingIntervalMs;
        }
        final ResourceTypes read;
        try {
            read = container.getConfig();
        } catch (final RuntimeException e) {
            if (!failureLogged) {
                failureLogged = true;
                LOG.warn("Failed to read the resource types published by OpenNMS from the JSON store, keeping the {} known ones "
                                + "(none before the first successful read: then only the resource types of the data collection configuration are known). "
                                + "Retrying every {} ms: {}", resourceTypes.size(), pollingIntervalMs, e.getMessage());
            }
            return;
        }
        failureLogged = false;
        if (read == null || read == lastRead) {
            return;
        }
        synchronized (this) {
            if (read == lastRead || container != this.container) {
                return;
            }
            resourceTypes = Collections.unmodifiableList(new ArrayList<>(read.getResourceTypes()));
            lastUpdate = Math.max(lastUpdate + 1, now);
            lastRead = read;
        }
        LOG.info("Loaded {} resource types from the JSON store.", read.getResourceTypes().size());
    }
}
