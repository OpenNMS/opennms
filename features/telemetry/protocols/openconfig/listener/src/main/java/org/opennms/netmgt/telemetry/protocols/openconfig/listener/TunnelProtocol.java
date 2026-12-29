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

import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

import org.opennms.features.openconfig.proto.gnmi.Gnmi;

import io.grpc.BindableService;
import io.grpc.Context;

/**
 * A tunnel protocol that devices use to dial out, served by the {@link GnmiDialOutListener}.
 * Bundles add a protocol by registering an implementation as an OSGi service.
 */
public interface TunnelProtocol {

    /** The address of the device that made the current call. */
    Context.Key<InetSocketAddress> PEER = Context.key("gnmi-dialout-peer");

    /** The name that selects the protocol in the {@code protocols} listener parameter. */
    String getName();

    BindableService createService(Environment environment);

    /** What the listener provides to the service of a protocol. */
    interface Environment {
        SessionFactory sessions();

        ScheduledExecutorService scheduler();

        /** The subscription built from the configured paths, empty if no path is set. */
        Optional<Gnmi.SubscribeRequest> pathSubscription();

        long retrySeconds();

        int maxSessions();
    }
}
