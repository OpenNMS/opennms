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
package org.opennms.netmgt.graph.provider.topology.apilayer;

import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.opennms.integration.api.v1.graph.status.LegacyStatusProvider;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;

/**
 * Registers a topology map service of type {@code T} for each bound
 * {@link LegacyStatusProvider}, and removes it again on unbind.
 */
public abstract class StatusProviderMapper<T> {

    private final Class<T> clazz;
    private final BundleContext bundleContext;
    private final Map<LegacyStatusProvider, ServiceRegistration<T>> registrations = new LinkedHashMap<>();

    protected StatusProviderMapper(final Class<T> clazz, final BundleContext bundleContext) {
        this.clazz = Objects.requireNonNull(clazz);
        this.bundleContext = Objects.requireNonNull(bundleContext);
    }

    @SuppressWarnings("rawtypes")
    public synchronized void onBind(final LegacyStatusProvider extension, final Map properties) {
        if (extension != null) {
            registrations.computeIfAbsent(extension, ext -> {
                final Hashtable<String, Object> props = new Hashtable<>();
                // Make the service available to any Spring-based listeners
                props.put("registration.export", Boolean.TRUE.toString());
                return bundleContext.registerService(clazz, map(ext), props);
            });
        }
    }

    @SuppressWarnings("rawtypes")
    public synchronized void onUnbind(final LegacyStatusProvider extension, final Map properties) {
        if (extension != null) {
            final ServiceRegistration<T> registration = registrations.remove(extension);
            if (registration != null) {
                registration.unregister();
            }
        }
    }

    public abstract T map(LegacyStatusProvider extension);
}
