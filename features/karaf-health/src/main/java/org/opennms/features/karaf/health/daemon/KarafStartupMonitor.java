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
package org.opennms.features.karaf.health.daemon;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.opennms.core.soa.lookup.ServiceLookup;
import org.opennms.core.soa.lookup.ServiceLookupBuilder;
import org.opennms.core.soa.lookup.ServiceRegistryLookup;
import org.opennms.core.soa.support.DefaultServiceRegistry;
import org.opennms.core.sysprops.SystemProperties;
import org.opennms.features.karaf.health.service.BootFeatureStatus;
import org.opennms.features.karaf.health.service.KarafHealthService;
import org.opennms.netmgt.daemon.SpringServiceDaemon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Used in startup script to detect if Karaf started properly.
 * <p>
 * It blocks the startup until Karaf has installed its {@code featuresBoot} features and the Karaf
 * extender has installed the boot features from {@code etc/featuresBoot.d} and the
 * {@code features.boot} files of the repositories. If either fails, it fails the startup, and
 * OpenNMS stops. The features that wait for a {@code .kar} file are not checked here: they can
 * install much later, and they report their errors only in the "Karaf extender" health check.
 */
public class KarafStartupMonitor implements SpringServiceDaemon {
    private static final Logger LOG = LoggerFactory.getLogger(KarafStartupMonitor.class);

    public static final String NAME = "KarafStartupMonitor";

    /**
     * Poll interval for the service lookup. The default lookup delay is 5 s, which
     * delays startup completion by up to 5 s after Karaf is ready. This daemon blocks
     * the Manager start thread, so it uses a short interval instead.
     */
    static final long LOOKUP_DELAY_MS = 500;

    @SuppressWarnings("unchecked")
    private static final ServiceLookup<Class<?>, String> SERVICE_LOOKUP = new ServiceLookupBuilder(new ServiceRegistryLookup(DefaultServiceRegistry.INSTANCE))
            .blocking(ServiceLookupBuilder.GRACE_PERIOD_MS, LOOKUP_DELAY_MS, ServiceLookupBuilder.BLOCKING_WAIT_PERIOD_MS)
            .build();

    /** How long to wait for the Karaf extender to install the boot features, in ms. */
    static final String BOOT_FEATURE_TIMEOUT_PROPERTY = "org.opennms.karaf.startupMonitor.bootFeatureTimeoutMs";

    static long bootFeatureTimeoutMs() {
        return SystemProperties.getLong(BOOT_FEATURE_TIMEOUT_PROPERTY, TimeUnit.MINUTES.toMillis(5));
    }

    private final ServiceLookup<Class<?>, String> serviceLookup;
    private final long bootFeatureWaitMs;
    private final long bootFeaturePollMs;

    public KarafStartupMonitor() {
        this(SERVICE_LOOKUP, bootFeatureTimeoutMs(), LOOKUP_DELAY_MS);
    }

    KarafStartupMonitor(ServiceLookup<Class<?>, String> serviceLookup, long bootFeatureWaitMs, long bootFeaturePollMs) {
        this.serviceLookup = Objects.requireNonNull(serviceLookup);
        this.bootFeatureWaitMs = bootFeatureWaitMs;
        this.bootFeaturePollMs = bootFeaturePollMs;
    }

    @Override
    public synchronized void start() {
        LOG.info("{} is starting.", NAME);

        if (!isKarafOk()) {
            String message = String.format(NAME + ": It seems Karaf can't be started properly. This is bad, will fail startup.%n" +
                    "What can you do about this?%n" +
                    "1.) check in logs/karaf.log for problems%n" +
                    "2.) clear the 'data' folder - it contains Karaf's cache%n" +
                    "3.) run the script bin/fix-karaf-setup.sh");
            throw new IllegalStateException(message);
        }
        checkBootFeatures();
        LOG.info("{} is started.", NAME);
    }

    /**
     * Waits until the Karaf extender has installed the boot features, and fails if it reported errors.
     */
    private void checkBootFeatures() {
        LOG.info("Waiting for the Karaf extender to install the boot features, will block startup until it is done.");
        // This keeps the first status it finds. The extender bundle is not refreshed during the startup in core:
        // the system bundle exports the package of the interface, so the bundle's optional import of it is wired
        // when the bundle resolves, and no later install changes that wiring.
        final BootFeatureStatus status = serviceLookup.lookup(BootFeatureStatus.class, null);
        if (status == null) {
            throw new IllegalStateException(String.format(NAME + ": The Karaf extender is not running, or it could not "
                    + "register its status, so the boot features in etc/featuresBoot.d may not be installed. "
                    + "This is bad, will fail startup.%n"
                    + "Check logs/karaf.log for problems with the 'karaf-extender' feature, and for the message "
                    + "'The boot feature status is not registered'."));
        }

        final long startNanos = System.nanoTime();
        while (!status.isDone()) {
            final long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            if (elapsedMs >= bootFeatureWaitMs) {
                throw new IllegalStateException(String.format(NAME + ": The Karaf extender did not finish installing "
                        + "the boot features within %d seconds. This is bad, will fail startup.%n"
                        + "Check logs/karaf.log for problems. If the install is only slow, increase the system property %s.",
                        bootFeatureWaitMs / 1000, BOOT_FEATURE_TIMEOUT_PROPERTY));
            }
            try {
                Thread.sleep(bootFeaturePollMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(NAME + ": Interrupted while waiting for the Karaf extender.", e);
            }
        }

        final List<String> errors = status.getErrors();
        if (!errors.isEmpty()) {
            final String nl = System.lineSeparator();
            throw new IllegalStateException(NAME + ": The Karaf extender could not install the boot features. "
                    + "This is bad, will fail startup." + nl
                    + errors.stream().map(e -> "  - " + e).collect(Collectors.joining(nl)) + nl
                    + "Fix these problems, then restart. The file names are relative to " + System.getProperty("opennms.home", "the OpenNMS home directory") + ". "
                    + "See logs/karaf.log, and 'Karaf Boot Features' in the deployment documentation.");
        }
        LOG.info("The Karaf extender installed the boot features.");
    }

    private boolean isKarafOk() {
        Class serviceClass = KarafHealthService.class;
        try {
            LOG.info("Waiting for loading of {}, will block startup until service is available.", serviceClass.getName());
            final long startNanos = System.nanoTime();
            final KarafHealthService service = serviceLookup.lookup(serviceClass, null);
            final long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            if (service != null) {
                LOG.info("Lookup of {} took {} ms (poll interval {} ms).", serviceClass.getName(), elapsedMs, LOOKUP_DELAY_MS);
            } else {
                LOG.warn("Lookup of {} timed out after {} ms.", serviceClass.getName(), elapsedMs);
            }
            return service != null;
        } catch (Exception e) {
            LOG.error("Could not lookup {}, will fail.", serviceClass.getName(), e);
            return false;
        }
    }

    @Override
    public synchronized void destroy() {
        LOG.info("{} is stopped.", NAME);
    }

    @Override
    public void afterPropertiesSet() {
        // pass
    }

}
