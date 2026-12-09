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
package org.opennms.netmgt.threshd.config;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.slf4j.Logger;

/** Helpers shared by the services for the two threshold configuration documents. */
abstract class ThresholdConfigSupport {

    private ThresholdConfigSupport() {
    }

    /** Refuses a change that does not say where it came from, before anything is stored under no name. */
    static String requireOrigin(final String origin) {
        if (origin == null || origin.trim().isEmpty()) {
            throw new IllegalArgumentException("The origin of a threshold configuration change is required.");
        }
        return origin;
    }

    static ThresholdConfigException invalid(final String message) {
        return new ThresholdConfigException(Reason.INVALID, message);
    }

    static ThresholdConfigException notFound(final String message) {
        return new ThresholdConfigException(Reason.NOT_FOUND, message);
    }

    static ThresholdConfigException readOnly(final String message) {
        return new ThresholdConfigException(Reason.READ_ONLY, message);
    }

    static ThresholdConfigException conflict(final String message) {
        return new ThresholdConfigException(Reason.CONFLICT, message);
    }

    static ThresholdConfigException stale(final String message) {
        return new ThresholdConfigException(Reason.STALE, message);
    }

    /**
     * Runs a change inside the write lock of a DAO. A refusal that the change throws is held until the DAO has
     * released the lock, and is thrown then.
     *
     * <p>The change must not leave the DAO through an exception when it is only refused: the DAO does the
     * reload that a configuration manager update asked for while the lock was held only when the change
     * returns. A refusal that escaped would leave that reload undone, and the DAO would serve the old
     * configuration until the next write.</p>
     *
     * @param withWriteLock the {@code withWriteLock} method of the DAO
     * @param change the change; it receives the configuration that the DAO hands out for the write
     */
    static <T> void inWriteLock(final Consumer<Consumer<T>> withWriteLock, final Consumer<T> change) {
        final AtomicReference<ThresholdConfigException> refusal = new AtomicReference<>();
        withWriteLock.accept(config -> {
            try {
                change.accept(config);
            } catch (final ThresholdConfigException e) {
                refusal.set(e);
            }
        });
        if (refusal.get() != null) {
            throw refusal.get();
        }
    }

    /**
     * Tells the thresholding service that its configuration changed, so it rebuilds its thresholding sets.
     *
     * <p>Not {@code reloadDaemonConfig}: the save already reloaded the DAOs, which are shared with the
     * daemons, through the update notification of the configuration manager. A daemon reload would read both
     * documents from the database a second time, outside the lock the write held, before doing the one thing
     * that is still necessary here.</p>
     *
     * <p>A failure is logged and not thrown: the configuration is stored at this point, so to fail the
     * change would be misleading.</p>
     */
    static void sendConfigChanged(final EventForwarder eventForwarder, final Logger log, final String document,
                                  final String origin) {
        try {
            final EventBuilder builder = new EventBuilder(EventConstants.THRESHOLDCONFIG_CHANGED_EVENT_UEI, origin);
            builder.setHost(InetAddressUtils.getLocalHostName());
            eventForwarder.sendNow(builder.getEvent());
        } catch (final Exception e) {
            log.warn("Saved the {} configuration but could not tell the thresholding service it changed.", document, e);
        }
    }
}
