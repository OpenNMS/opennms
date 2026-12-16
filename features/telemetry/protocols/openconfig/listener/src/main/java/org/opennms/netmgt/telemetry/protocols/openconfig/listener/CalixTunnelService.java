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

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Objects;
import java.util.Optional;

import org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket;
import org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.TargetDiscovery;
import org.opennms.features.openconfig.proto.calix.gNMITunnelGrpc;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.net.InetAddresses;
import com.google.protobuf.ByteString;

import io.grpc.BindableService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

/**
 * Calix AXOS dial-out. The device opens the tunnel, announces itself with a target discovery
 * message and serves gNMI Subscribe through the tunnel.
 *
 * The packets are treated as the byte stream of the tunnelled gRPC connection. Calix does not
 * document the framing, and this has not been verified against a device.
 */
class CalixTunnelService extends gNMITunnelGrpc.gNMITunnelImplBase {
    private static final Logger LOG = LoggerFactory.getLogger(CalixTunnelService.class);

    static final TunnelProtocol PROTOCOL = new TunnelProtocol() {
        @Override
        public String getName() {
            return "calix";
        }

        @Override
        public BindableService createService(final Environment environment) {
            return new CalixTunnelService(environment.sessions());
        }
    };

    // AXOS streams the sensor groups configured on the device and expects an empty subscription list
    private static final Gnmi.SubscribeRequest REQUEST = Gnmi.SubscribeRequest.newBuilder()
            .setSubscribe(Gnmi.SubscriptionList.getDefaultInstance()).build();

    private final SessionFactory sessions;

    CalixTunnelService(final SessionFactory sessions) {
        this.sessions = Objects.requireNonNull(sessions);
    }

    @Override
    public StreamObserver<IPPacket> tunnel(final StreamObserver<IPPacket> responseObserver) {
        final InetSocketAddress peer = GnmiDialOutListener.PEER.get();
        final SafeObserver<IPPacket> out = new SafeObserver<>(responseObserver);

        return new StreamObserver<>() {
            private TunnelSession session;
            private boolean failed;

            @Override
            public void onNext(final IPPacket packet) {
                if (failed) {
                    return;
                }
                if (session == null) {
                    final TargetDiscovery td = packet.hasTd() ? packet.getTd() : TargetDiscovery.getDefaultInstance();
                    if (peer == null) {
                        fail("no peer address");
                        return;
                    }
                    LOG.info("Calix gNMI dial-out from {}: target '{}', model '{}', source address '{}'",
                            peer, td.getTarget(), td.getModelName(), td.getSourceAddress());
                    final Optional<TunnelSession> opened = sessions.open(td.getTarget(), sourceOf(td, peer), REQUEST,
                            data -> out.send(IPPacket.newBuilder().setPacket(ByteString.copyFrom(data)).build()),
                            out::complete);
                    if (opened.isEmpty()) {
                        fail("no session available");
                        return;
                    }
                    session = opened.get();
                }
                if (!packet.getPacket().isEmpty()) {
                    session.fromDevice(packet.getPacket().toByteArray());
                }
            }

            private void fail(final String reason) {
                failed = true;
                out.fail(Status.UNAVAILABLE.withDescription(reason));
            }

            @Override
            public void onError(final Throwable t) {
                LOG.info("Calix gNMI dial-out from {} ended: {}", peer, t.getMessage());
                closeSession();
            }

            @Override
            public void onCompleted() {
                LOG.info("Calix gNMI dial-out from {} was closed by the device", peer);
                closeSession();
            }

            private void closeSession() {
                if (session != null) {
                    session.close();
                }
                out.complete();
            }
        };
    }

    /** The address the device reports for itself identifies it even when it dials out through NAT. */
    static InetSocketAddress sourceOf(final TargetDiscovery td, final InetSocketAddress peer) {
        final String declared = td.getSourceAddress().trim();
        if (InetAddresses.isInetAddress(declared)) {
            final InetAddress address = InetAddresses.forString(declared);
            return new InetSocketAddress(address, peer.getPort());
        }
        return peer;
    }
}
