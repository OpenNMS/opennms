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
import java.util.function.Consumer;

import org.opennms.features.openconfig.proto.gnmi.Gnmi;

public interface SessionFactory {
    /**
     * Creates and starts a session that sends the given request through the tunnel.
     *
     * @return empty if the session cannot be opened
     */
    Optional<TunnelSession> open(String target, InetSocketAddress source, Gnmi.SubscribeRequest request,
                                 Consumer<byte[]> toDevice, Runnable onClosed);

    /**
     * Creates and starts a session that subscribes to the paths of the listener. The session is
     * subscribed again when the paths or their frequency change.
     *
     * @return empty if the session cannot be opened or no path is set
     */
    Optional<TunnelSession> openForPaths(String target, InetSocketAddress source,
                                         Consumer<byte[]> toDevice, Runnable onClosed);
}
