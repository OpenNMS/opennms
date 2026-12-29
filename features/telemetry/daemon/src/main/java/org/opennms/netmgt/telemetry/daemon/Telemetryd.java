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
package org.opennms.netmgt.telemetry.daemon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.opennms.core.ipc.sink.api.AsyncDispatcher;
import org.opennms.core.ipc.sink.api.MessageConsumerManager;
import org.opennms.core.ipc.sink.api.MessageDispatcherFactory;
import org.opennms.core.sysprops.SystemProperties;
import org.opennms.netmgt.events.api.model.IEvent;
import org.opennms.netmgt.telemetry.api.TelemetryManager;
import org.opennms.netmgt.telemetry.api.receiver.GracefulShutdownListener;
import org.opennms.netmgt.telemetry.api.registry.TelemetryRegistry;
import org.opennms.netmgt.daemon.DaemonTools;
import org.opennms.netmgt.daemon.SpringServiceDaemon;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.annotations.EventHandler;
import org.opennms.netmgt.events.api.annotations.EventListener;
import org.opennms.netmgt.telemetry.api.adapter.Adapter;
import org.opennms.netmgt.telemetry.api.receiver.Listener;
import org.opennms.netmgt.telemetry.api.receiver.ReconfigurableListener;
import org.opennms.netmgt.telemetry.api.receiver.TelemetryMessage;
import org.opennms.netmgt.telemetry.common.ipc.TelemetrySinkModule;
import org.opennms.netmgt.telemetry.config.dao.TelemetrydConfigDao;
import org.opennms.netmgt.telemetry.config.model.AdapterConfig;
import org.opennms.netmgt.telemetry.config.model.ListenerConfig;
import org.opennms.netmgt.telemetry.config.model.QueueConfig;
import org.opennms.netmgt.telemetry.config.model.TelemetrydConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;

/**
 * telemetryd is responsible for managing the life cycle of
 * {@link Listener}s, {@link org.opennms.netmgt.telemetry.api.receiver.Connector}s and {@link Adapter}s
 * as well as connecting these to the Sink API.
 *
 * @author jwhite
 */
@EventListener(name=Telemetryd.NAME, logPrefix=Telemetryd.LOG_PREFIX)
public class Telemetryd implements SpringServiceDaemon, TelemetryManager {
    private static final Logger LOG = LoggerFactory.getLogger(Telemetryd.class);

    private static final long SHUTDOWN_POLL_MS = 100;

    public static final String NAME = "Telemetryd";

    public static final String LOG_PREFIX = "telemetryd";

    @Autowired
    private TelemetrydConfigDao telemetrydConfigDao;

    @Autowired
    private MessageDispatcherFactory messageDispatcherFactory;

    @Autowired
    private MessageConsumerManager messageConsumerManager;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private TelemetryRegistry telemetryRegistry;

    @Autowired
    private ConnectorManager connectorManager;

    private List<TelemetryMessageConsumer> consumers = new ArrayList<>();
    private List<Listener> listeners = new ArrayList<>();
    private TelemetrydConfig activeConfig;

    /** Completes when the connectors have started. */
    private CompletableFuture<Void> connectorStart;

    @Override
    public synchronized void start() throws Exception {
        if (consumers.size() > 0) {
            throw new IllegalStateException(NAME + " is already started.");
        }
        LOG.info("{} is starting.", NAME);
        final TelemetrydConfig config = telemetrydConfigDao.getContainer().getObject();
        final AutowireCapableBeanFactory beanFactory = applicationContext.getAutowireCapableBeanFactory();

        // First we create the queues as parsers may reference them
        for (final QueueConfig queueConfig : config.getQueues()) {
            // Create a Sink module using the queue definition.
            // This allows for queue to have their respective queues and thread
            // related settings to help limit the impact of one adapter on another.
            final TelemetrySinkModule sinkModule = new TelemetrySinkModule(queueConfig);
            beanFactory.autowireBean(sinkModule);
            beanFactory.initializeBean(sinkModule, "sinkModule");

            // Create the consumer of there are any adapters, but don't start it yet
            final List<AdapterConfig> enabledAdapters = queueConfig.getAdapters().stream().filter(AdapterConfig::isEnabled).collect(Collectors.toList());
            if (!enabledAdapters.isEmpty()) {
                final TelemetryMessageConsumer consumer = new TelemetryMessageConsumer(queueConfig, enabledAdapters, sinkModule);
                beanFactory.autowireBean(consumer);
                beanFactory.initializeBean(consumer, "consumer");
                consumers.add(consumer);
            } else {
                LOG.debug("Skipping consumer for queue: {} (no adapters enabled/defined)", queueConfig.getName());
            }

            // Build the dispatcher
            final AsyncDispatcher<TelemetryMessage> dispatcher = messageDispatcherFactory.createAsyncDispatcher(sinkModule);
            telemetryRegistry.registerDispatcher(queueConfig.getName(), dispatcher);
        }

        // Create listeners AND parsers
        for (final ListenerConfig listenerConfig : config.getListeners()) {
            if (!listenerConfig.isEnabled()) {
                LOG.debug("Skipping disabled listener: {}", listenerConfig.getName());
                continue;
            }
            if (listenerConfig.getParsers().isEmpty()) {
                LOG.debug("Skipping listener with no parsers: {}", listenerConfig.getName());
                continue;
            }
            final Listener listener = telemetryRegistry.getListener(listenerConfig);
            if (listener == null) {
                throw new IllegalStateException("Failed to create listener from registry for listener named: " + listenerConfig.getName());
            }
            listeners.add(listener);
        }

        // Start the consumers
        for (TelemetryMessageConsumer consumer : consumers) {
            LOG.info("Starting consumer for {} adapter.", consumer.getQueue().getName());
            messageConsumerManager.registerConsumer(consumer);
        }

        // Start the listeners
        for (Listener listener : listeners) {
            LOG.info("Starting {} listener.", listener.getName());
            listener.start();
        }

        // Start the connectors
        // The connectors run a filter query for each package. With many nodes, this takes a long time.
        // Thus start them on a separate thread, so that the start of OpenNMS does not wait for them.
        if (!config.getConnectors().isEmpty()) {
            LOG.info("Starting connectors.");
            connectorStart = CompletableFuture.runAsync(() -> connectorManager.start(config),
                    r -> new Thread(r, "telemetryd-connector-start").start())
                    .whenComplete((v, ex) -> {
                        if (ex != null) {
                            LOG.error("Failed to start the connectors.", ex);
                        } else {
                            LOG.info("Connectors are started.");
                        }
                    });
        }

        activeConfig = config;
        LOG.info("{} is started.", NAME);
    }

    @Override
    public synchronized void destroy() {
        LOG.info("{} is stopping.", NAME);

        List<Future<?>> stopFutures = new ArrayList<>();

        // Stop the listeners
        for (Listener listener : listeners) {
            try {
                LOG.info("Stopping {} listener.", listener.getName());
                listener.stop();
                if (listener instanceof GracefulShutdownListener) {
                    Future<?> future = ((GracefulShutdownListener) listener).getShutdownFuture();
                    if (future == null) {
                        LOG.warn("Shutdown future is missing for {}.", listener.getName());
                    } else {
                        stopFutures.add(future);
                    }
                }
            } catch (InterruptedException e) {
                LOG.warn("Error while stopping listener.", e);
            }
        }
        listeners.clear();
        activeConfig = null;

        // wait for 60s (overridable by property)
        try {
            this.waitForStop(stopFutures, SystemProperties.getInteger("org.opennms.features.telemetry.shutdownTimeout", 60));
        } catch (ExecutionException | InterruptedException e) {
            LOG.warn("Error while waiting stop future.", e);
        }

        // Stop the connectors. Wait until they have started, so that stop closes all the service trackers.
        LOG.info("Stopping connectors.");
        if (connectorStart != null) {
            try {
                connectorStart.get();
            } catch (ExecutionException e) {
                // The failure is already logged.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOG.warn("Interrupted while waiting for the connectors to start.", e);
            }
            connectorStart = null;
        }
        connectorManager.stop();

        // Stop the dispatchers
        for (AsyncDispatcher<?> dispatcher : telemetryRegistry.getDispatchers()) {
            try {
                LOG.info("Closing dispatcher: {}", dispatcher);
                dispatcher.close();
            } catch (Exception e) {
                LOG.warn("Error while closing dispatcher.", e);
            }
        }
        telemetryRegistry.clearDispatchers();

        final AutowireCapableBeanFactory beanFactory = applicationContext.getAutowireCapableBeanFactory();
        // Stop the consumers
        for (TelemetryMessageConsumer consumer : consumers) {
            try {
                LOG.info("Stopping consumer for {} protocol.", consumer.getQueue().getName());
                messageConsumerManager.unregisterConsumer(consumer);
            } catch (Exception e) {
                LOG.error("Error while stopping consumer.", e);
            }
            beanFactory.destroyBean(consumer);
        }
        consumers.clear();

        LOG.info("{} is stopped.", NAME);
    }

    /**
     * It will wait for the futures by maxTime (second)
     * @param futures shutdown future
     * @param maxTime
     */
    private void waitForStop(List<Future<?>> futures, int maxTime) throws ExecutionException, InterruptedException {
        Objects.requireNonNull(futures);
        final long startNanos = System.nanoTime();
        final long deadlineNanos = startNanos + TimeUnit.SECONDS.toNanos(maxTime);
        Object lock = new Object();
        synchronized (lock) {
            while (System.nanoTime() < deadlineNanos) {
                boolean allDone = true;
                for (Future<?> future : futures) {
                    if (!future.isDone()) {
                        allDone = false;
                        break;
                    }
                }
                if (allDone) {
                    if (LOG.isInfoEnabled()) {
                        StringBuilder builder = new StringBuilder();
                        for (Future<?> future : futures) {
                            builder.append(future.get());
                            builder.append(" ");
                        }
                        LOG.info("Future done time: {} ms output: {}", (System.nanoTime() - startNanos) / 1_000_000, builder);
                    }
                    return;
                }
                lock.wait(SHUTDOWN_POLL_MS);
            }
            LOG.warn("Fail to wait for stop future. Futures: {} maxTime: {}", futures, maxTime);
        }
    }

    @Override
    public void afterPropertiesSet() {
        // pass
    }

    private synchronized void handleConfigurationChanged() {
        final TelemetrydConfig config = telemetrydConfigDao.getContainer().getObject();
        if (reconfigureListeners(activeConfig, config)) {
            activeConfig = config;
            return;
        }
        destroy();
        try {
            start();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Applies the new configuration to the running listeners when it only differs in the parameters
     * of listeners that can take them while running.
     *
     * @return false if telemetryd has to restart for the new configuration
     */
    private boolean reconfigureListeners(final TelemetrydConfig current, final TelemetrydConfig updated) {
        if (current == null
                || !Objects.equals(current.getQueues(), updated.getQueues())
                || !Objects.equals(current.getConnectors(), updated.getConnectors())
                || current.getListeners().size() != updated.getListeners().size()) {
            return false;
        }
        final Map<ReconfigurableListener, ListenerConfig[]> changed = new LinkedHashMap<>();
        for (int i = 0; i < current.getListeners().size(); i++) {
            final ListenerConfig before = current.getListeners().get(i);
            final ListenerConfig after = updated.getListeners().get(i);
            if (!Objects.equals(before.getName(), after.getName())
                    || !Objects.equals(before.getClassName(), after.getClassName())
                    || before.isEnabled() != after.isEnabled()
                    || !Objects.equals(before.getParsers(), after.getParsers())) {
                return false;
            }
            if (Objects.equals(before.getParameters(), after.getParameters())) {
                continue;
            }
            final Listener listener = listeners.stream()
                    .filter(candidate -> Objects.equals(candidate.getName(), before.getName()))
                    .findFirst().orElse(null);
            if (!(listener instanceof ReconfigurableListener)) {
                // Covers disabled listeners as well, which are picked up by the restart
                return false;
            }
            changed.put((ReconfigurableListener) listener, new ListenerConfig[]{before, after});
        }
        if (changed.isEmpty()) {
            // A reload without such a change restarts telemetryd as it always did
            return false;
        }
        for (final Map.Entry<ReconfigurableListener, ListenerConfig[]> entry : changed.entrySet()) {
            final ReconfigurableListener listener = entry.getKey();
            boolean applied = false;
            try {
                applied = listener.reconfigure(entry.getValue()[0].getParameterMap(), entry.getValue()[1].getParameterMap());
            } catch (final RuntimeException e) {
                LOG.warn("Listener {} failed to apply its changed parameters.", listener.getName(), e);
            }
            if (!applied) {
                LOG.info("Listener {} cannot apply its changed parameters while running.", listener.getName());
                return false;
            }
            LOG.info("Listener {} applied its changed parameters without a restart.", listener.getName());
        }
        return true;
    }

    @EventHandler(uei = EventConstants.RELOAD_DAEMON_CONFIG_UEI)
    public void handleReloadEvent(IEvent e) {
        DaemonTools.handleReloadEvent(e, Telemetryd.NAME, (event) -> handleConfigurationChanged());
    }

    @Override
    public List<Listener> getListeners() {
        return this.listeners;
    }

    @Override
    public List<Adapter> getAdapters() {
        return this.consumers.stream()
                .flatMap(consumer -> consumer.getAdapters().stream())
                .collect(Collectors.toList());
    }
}
