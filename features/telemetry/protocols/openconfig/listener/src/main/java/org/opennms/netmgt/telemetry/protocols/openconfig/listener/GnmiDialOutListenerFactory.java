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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.opennms.core.soa.lookup.ServiceLookup;
import org.opennms.core.soa.lookup.ServiceLookupBuilder;

import org.opennms.netmgt.telemetry.api.receiver.Listener;
import org.opennms.netmgt.telemetry.api.receiver.ListenerFactory;
import org.opennms.netmgt.telemetry.api.receiver.Parser;
import org.opennms.netmgt.telemetry.api.registry.TelemetryRegistry;
import org.opennms.netmgt.telemetry.config.api.ListenerDefinition;
import org.opennms.netmgt.telemetry.listeners.UdpParser;

public class GnmiDialOutListenerFactory implements ListenerFactory {

    private final TelemetryRegistry telemetryRegistry;
    // Protocol name in lower case to the protocol
    private final Map<String, TunnelProtocol> protocols = new ConcurrentHashMap<>();
    private final ServiceLookup<String, Void> protocolLookup;

    public GnmiDialOutListenerFactory(final TelemetryRegistry telemetryRegistry) {
        this(telemetryRegistry, List.of());
    }

    public GnmiDialOutListenerFactory(final TelemetryRegistry telemetryRegistry, final List<TunnelProtocol> additionalProtocols) {
        this.telemetryRegistry = Objects.requireNonNull(telemetryRegistry);
        onBind(OpenConfigTunnelService.PROTOCOL);
        additionalProtocols.forEach(this::onBind);
        // While the system starts, a listener waits for the bundle of its protocol like telemetryd waits for a factory
        this.protocolLookup = new ServiceLookupBuilder<>(new ServiceLookup<String, Void>() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T lookup(final String name, final Void filter) {
                return (T) protocols.get(name);
            }
        }).blocking().build();
    }

    /** Called when a bundle registers a tunnel protocol. */
    public void onBind(final TunnelProtocol protocol) {
        if (protocol != null) {
            protocols.put(key(protocol), protocol);
        }
    }

    public void onUnbind(final TunnelProtocol protocol) {
        if (protocol != null) {
            protocols.remove(key(protocol), protocol);
        }
    }

    private static String key(final TunnelProtocol protocol) {
        return protocol.getName().toLowerCase(Locale.ROOT);
    }

    static Function<String, TunnelProtocol> lookupIn(final List<TunnelProtocol> additionalProtocols) {
        final Map<String, TunnelProtocol> byName = new ConcurrentHashMap<>();
        byName.put(key(OpenConfigTunnelService.PROTOCOL), OpenConfigTunnelService.PROTOCOL);
        additionalProtocols.forEach(protocol -> byName.put(key(protocol), protocol));
        return byName::get;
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
        return new GnmiDialOutListener(listenerDefinition.getName(), (UdpParser) parser, telemetryRegistry.getMetricRegistry(),
                (Function<String, TunnelProtocol>) name -> protocolLookup.lookup(name, null));
    }
}
