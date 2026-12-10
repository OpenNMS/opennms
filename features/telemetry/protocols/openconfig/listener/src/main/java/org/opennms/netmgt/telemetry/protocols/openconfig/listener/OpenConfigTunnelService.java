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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Session;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Subscription;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Target;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.TargetType;
import org.opennms.features.openconfig.proto.tunnel.TunnelGrpc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.protobuf.ByteString;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

/**
 * Tunnel server of the OpenConfig grpctunnel protocol. Devices register their targets, and for
 * every gNMI target the server asks the device for a tunnel session and subscribes through it.
 */
class OpenConfigTunnelService extends TunnelGrpc.TunnelImplBase {
    private static final Logger LOG = LoggerFactory.getLogger(OpenConfigTunnelService.class);
    static final String GNMI_TARGET_TYPE = TargetType.GNMI_GNOI.name();

    private final SessionFactory sessions;
    private final ScheduledExecutorService scheduler;
    private final long retrySeconds;

    private final AtomicInteger nextTag = new AtomicInteger(1);
    private final Map<Integer, Registration.Pending> pending = new ConcurrentHashMap<>();

    OpenConfigTunnelService(final SessionFactory sessions, final ScheduledExecutorService scheduler, final long retrySeconds) {
        this.sessions = Objects.requireNonNull(sessions);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.retrySeconds = retrySeconds;
    }

    @Override
    public StreamObserver<RegisterOp> register(final StreamObserver<RegisterOp> responseObserver) {
        final Registration registration = new Registration(GnmiDialOutListener.PEER.get(), new SafeObserver<>(responseObserver));
        if (registration.peer == null) {
            responseObserver.onError(Status.UNAVAILABLE.withDescription("no peer address").asRuntimeException());
        }
        return registration;
    }

    @Override
    public StreamObserver<Data> tunnel(final StreamObserver<Data> responseObserver) {
        final InetSocketAddress peer = GnmiDialOutListener.PEER.get();
        final SafeObserver<Data> out = new SafeObserver<>(responseObserver);

        return new StreamObserver<>() {
            private TunnelSession session;
            private boolean failed;

            @Override
            public void onNext(final Data data) {
                if (failed) {
                    return;
                }
                if (session == null) {
                    // The first message only carries the tag of the session request
                    final Registration.Pending request = pending.remove(data.getTag());
                    if (request == null || peer == null || !request.registration().peer.getAddress().equals(peer.getAddress())) {
                        failed = true;
                        responseObserver.onError(Status.NOT_FOUND
                                .withDescription("no session was requested with tag " + data.getTag()).asRuntimeException());
                        return;
                    }
                    final Registration registration = request.registration();
                    final Optional<TunnelSession> opened = sessions.open(SessionFactory.Variant.OPENCONFIG, request.target(), peer,
                            bytes -> out.send(Data.newBuilder().setData(ByteString.copyFrom(bytes)).build()),
                            () -> {
                                out.send(Data.newBuilder().setClose(true).build());
                                out.complete();
                                registration.sessionClosed(request.target());
                            });
                    if (opened.isEmpty()) {
                        failed = true;
                        responseObserver.onError(Status.UNAVAILABLE.withDescription("no session available").asRuntimeException());
                        return;
                    }
                    session = opened.get();
                    registration.sessionOpened(request.target(), session);
                    return;
                }
                if (!data.getData().isEmpty()) {
                    session.fromDevice(data.getData().toByteArray());
                }
                if (data.getClose()) {
                    session.close();
                }
            }

            @Override
            public void onError(final Throwable t) {
                closeSession();
            }

            @Override
            public void onCompleted() {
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

    /** The register stream of one device and the gNMI targets it announced. */
    private class Registration implements StreamObserver<RegisterOp> {
        record Pending(Registration registration, String target) {
        }

        private final InetSocketAddress peer;
        private final SafeObserver<RegisterOp> out;
        // Target name to its session; a registered target without a session maps to an empty optional
        private final Map<String, Optional<TunnelSession>> targets = new ConcurrentHashMap<>();
        private volatile boolean closed;

        Registration(final InetSocketAddress peer, final SafeObserver<RegisterOp> out) {
            this.peer = peer;
            this.out = out;
        }

        @Override
        public void onNext(final RegisterOp op) {
            switch (op.getRegistrationCase()) {
                case TARGET:
                    handleTarget(op.getTarget());
                    break;
                case SESSION:
                    handleSession(op.getSession());
                    break;
                case SUBSCRIPTION:
                    out.send(RegisterOp.newBuilder().setSubscription(Subscription.newBuilder()
                            .setOp(op.getSubscription().getOp())
                            .setTargetType(op.getSubscription().getTargetType())
                            .setError("target subscriptions are not supported")).build());
                    break;
                default:
                    break;
            }
        }

        private void handleTarget(final Target target) {
            final String name = target.getTarget();
            switch (target.getOp()) {
                case ADD:
                    LOG.info("Device {} registered target '{}' of type {}", peer, name, target.getTargetType());
                    ack(target);
                    if (GNMI_TARGET_TYPE.equals(target.getTargetType()) && targets.putIfAbsent(name, Optional.empty()) == null) {
                        requestSession(name);
                    }
                    break;
                case REMOVE:
                    LOG.info("Device {} removed target '{}'", peer, name);
                    ack(target);
                    final Optional<TunnelSession> session = targets.remove(name);
                    if (session != null) {
                        session.ifPresent(TunnelSession::close);
                    }
                    break;
                default:
                    break;
            }
        }

        private void ack(final Target target) {
            out.send(RegisterOp.newBuilder().setTarget(Target.newBuilder()
                    .setOp(target.getOp())
                    .setAccept(true)
                    .setTarget(target.getTarget())
                    .setTargetType(target.getTargetType())).build());
        }

        // The device answers on the register stream only when it cannot open the session
        private void handleSession(final Session session) {
            final Pending request = pending.remove(session.getTag());
            if (request != null) {
                LOG.warn("Device {} did not open a session for target '{}': {}", peer, request.target(), session.getError());
                scheduleRetry(request.target());
            }
        }

        private void requestSession(final String target) {
            if (closed || !targets.containsKey(target)) {
                return;
            }
            final int tag = nextTag.getAndIncrement();
            pending.put(tag, new Pending(this, target));
            out.send(RegisterOp.newBuilder().setSession(Session.newBuilder()
                    .setTag(tag)
                    .setAccept(true)
                    .setTarget(target)
                    .setTargetType(GNMI_TARGET_TYPE)).build());
        }

        void sessionOpened(final String target, final TunnelSession session) {
            if (closed || targets.replace(target, Optional.of(session)) == null) {
                session.close();
            }
        }

        void sessionClosed(final String target) {
            if (!closed && targets.replace(target, Optional.empty()) != null) {
                scheduleRetry(target);
            }
        }

        private void scheduleRetry(final String target) {
            if (!closed && !scheduler.isShutdown()) {
                scheduler.schedule(() -> requestSession(target), retrySeconds, TimeUnit.SECONDS);
            }
        }

        @Override
        public void onError(final Throwable t) {
            LOG.info("Register stream of device {} ended: {}", peer, t.getMessage());
            close();
        }

        @Override
        public void onCompleted() {
            LOG.info("Register stream of device {} was closed by the device", peer);
            close();
        }

        private void close() {
            closed = true;
            pending.values().removeIf(request -> request.registration() == this);
            targets.values().forEach(session -> session.ifPresent(TunnelSession::close));
            targets.clear();
            out.complete();
        }
    }
}
