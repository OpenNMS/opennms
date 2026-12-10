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
package org.opennms.karaf.extender;

import java.util.Dictionary;
import java.util.Hashtable;
import java.util.List;
import java.util.Objects;

import org.opennms.features.karaf.health.service.BootFeatureStatus;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;

/**
 * Publishes the result of the boot feature install that does not wait for {@code .kar} files,
 * so that {@code KarafStartupMonitor} in OpenNMS core can fail the startup when it has errors.
 * <p>
 * Only OpenNMS core exports the package of {@link BootFeatureStatus} into OSGi; the bundle imports it
 * as optional. On Minion and Sentinel this class cannot load, so {@link KarafExtender} uses it only
 * through {@link #register(BundleContext, KarafExtender.ExtenderStatus)} and catches the
 * {@link NoClassDefFoundError}.
 */
public class BootFeatureStatusService implements BootFeatureStatus {
    /** Makes the OSGi service visible in the OpenNMS service registry, where KarafStartupMonitor looks. */
    static final String REGISTRATION_EXPORT = "registration.export";

    private final KarafExtender.ExtenderStatus extenderStatus;

    public BootFeatureStatusService(KarafExtender.ExtenderStatus extenderStatus) {
        this.extenderStatus = Objects.requireNonNull(extenderStatus);
    }

    @Override
    public boolean isDone() {
        return extenderStatus.isStartupDone();
    }

    @Override
    public List<String> getErrors() {
        return extenderStatus.getStartupErrors();
    }

    static ServiceRegistration<BootFeatureStatus> register(BundleContext bundleContext, KarafExtender.ExtenderStatus extenderStatus) {
        final Dictionary<String, Object> properties = new Hashtable<>();
        properties.put(REGISTRATION_EXPORT, "true");
        return bundleContext.registerService(BootFeatureStatus.class, new BootFeatureStatusService(extenderStatus), properties);
    }
}
