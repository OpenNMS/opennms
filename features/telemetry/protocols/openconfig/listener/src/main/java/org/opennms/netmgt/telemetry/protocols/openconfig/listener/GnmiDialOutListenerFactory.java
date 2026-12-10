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
package org.opennms.netmgt.telemetry.protocols.openconfig.listener;

import java.util.Objects;

import org.opennms.netmgt.telemetry.api.receiver.Listener;
import org.opennms.netmgt.telemetry.api.receiver.ListenerFactory;
import org.opennms.netmgt.telemetry.api.receiver.Parser;
import org.opennms.netmgt.telemetry.api.registry.TelemetryRegistry;
import org.opennms.netmgt.telemetry.config.api.ListenerDefinition;
import org.opennms.netmgt.telemetry.listeners.UdpParser;

public class GnmiDialOutListenerFactory implements ListenerFactory {

    private final TelemetryRegistry telemetryRegistry;

    public GnmiDialOutListenerFactory(final TelemetryRegistry telemetryRegistry) {
        this.telemetryRegistry = Objects.requireNonNull(telemetryRegistry);
    }

    @Override
    public Class<? extends Listener> getBeanClass() {
        return GnmiDialOutListener.class;
    }

    @Override
    public Listener createBean(final ListenerDefinition listenerDefinition) {
        if (listenerDefinition.getParsers().size() != 1) {
            throw new IllegalArgumentException("The gNMI dial-out listener supports exactly one parser");
        }
        final Parser parser = telemetryRegistry.getParser(listenerDefinition.getParsers().get(0));
        if (!(parser instanceof UdpParser)) {
            throw new IllegalArgumentException("The parser of the gNMI dial-out listener must be of type UdpParser");
        }
        return new GnmiDialOutListener(listenerDefinition.getName(), (UdpParser) parser, telemetryRegistry.getMetricRegistry());
    }
}
