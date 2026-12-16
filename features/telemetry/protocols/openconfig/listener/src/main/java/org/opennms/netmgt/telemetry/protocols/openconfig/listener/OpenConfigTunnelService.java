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
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.opennms.features.openconfig.proto.gnmi.Gnmi;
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

import io.grpc.BindableService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

/**
 * Tunnel server of the OpenConfig grpctunnel protocol. Devices register their targets, and for
 * every gNMI target the server asks the device for a tunnel session and subscribes through it.
 */
class OpenConfigTunnelService extends TunnelGrpc.TunnelImplBase {
    private static final Logger LOG = LoggerFactory.getLogger(OpenConfigTunnelService.class);
    static final String GNMI_TARGET_TYPE = TargetType.GNMI_GNOI.name();

    static final String NAME = "grpctunnel";

    static final TunnelProtocol PROTOCOL = new TunnelProtocol() {
        @Override
        public String getName() {
            return NAME;
        }

        @Override
        public BindableService createService(final Environment environment) {
            return new OpenConfigTunnelService(environment);
        }
    };

    private final SessionFactory sessions;
    private final ScheduledExecutorService scheduler;
    private final Optional<Gnmi.SubscribeRequest> subscription;
    private final long retrySeconds;
    private final int maxTargets;

    private final AtomicInteger nextTag = new AtomicInteger(1);
    private final Map<Integer, Pending> pending = new ConcurrentHashMap<>();

    /** A session the device was asked to open. */
    private record Pending(Registration registration, String target, TargetState state) {
    }

    /** A registered gNMI target. A target that is removed and registered again gets a new state. */
    private static class TargetState {
        // Tag of the outstanding session request, 0 if there is none
        private int tag;
        // Set from the moment a tunnel is accepted for the target until its session ended
        private boolean active;
        private TunnelSession session;
    }

    OpenConfigTunnelService(final TunnelProtocol.Environment environment) {
        this.sessions = Objects.requireNonNull(environment.sessions());
        this.scheduler = Objects.requireNonNull(environment.scheduler());
        this.subscription = environment.pathSubscription();
        this.retrySeconds = environment.retrySeconds();
        this.maxTargets = environment.maxSessions();
    }

    @Override
    public StreamObserver<RegisterOp> register(final StreamObserver<RegisterOp> responseObserver) {
        final Registration registration = new Registration(TunnelProtocol.PEER.get(), new SafeObserver<>(responseObserver));
        if (registration.peer == null) {
            registration.closed = true;
            registration.out.fail(Status.UNAVAILABLE.withDescription("no peer address"));
        }
        return registration;
    }

    @Override
    public StreamObserver<Data> tunnel(final StreamObserver<Data> responseObserver) {
        final InetSocketAddress peer = TunnelProtocol.PEER.get();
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
                    // The first message only carries the tag of the session request. Like the reference
                    // server, accept it only on the connection that carries the register stream.
                    final Pending request = pending.get(data.getTag());
                    if (request == null || !request.registration().peer.equals(peer) || !pending.remove(data.getTag(), request)) {
                        failed = true;
                        out.fail(Status.NOT_FOUND.withDescription("no session was requested with tag " + data.getTag()));
                        return;
                    }
                    final Optional<TunnelSession> opened = request.registration().openSession(request, out);
                    if (opened.isEmpty()) {
                        failed = true;
                        out.fail(Status.UNAVAILABLE.withDescription("no session available"));
                        return;
                    }
                    session = opened.get();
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
        private final InetSocketAddress peer;
        private final SafeObserver<RegisterOp> out;
        private final Map<String, TargetState> targets = new HashMap<>();
        private volatile boolean closed;

        Registration(final InetSocketAddress peer, final SafeObserver<RegisterOp> out) {
            this.peer = peer;
            this.out = out;
        }

        @Override
        public synchronized void onNext(final RegisterOp op) {
            if (closed) {
                return;
            }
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
            final boolean gnmi = GNMI_TARGET_TYPE.equals(target.getTargetType());
            switch (target.getOp()) {
                case ADD:
                    if (gnmi && !targets.containsKey(name)) {
                        if (targets.size() >= maxTargets) {
                            LOG.warn("Device {} registered more than {} targets, refusing target '{}'", peer, maxTargets, name);
                            reply(target, "too many targets");
                            return;
                        }
                        LOG.info("Device {} registered target '{}'", peer, name);
                        reply(target, null);
                        final TargetState state = new TargetState();
                        targets.put(name, state);
                        if (subscription.isPresent()) {
                            requestSession(name, state);
                        } else {
                            LOG.warn("Not subscribing to target '{}' of device {}: no paths are configured", name, peer);
                        }
                    } else {
                        reply(target, null);
                    }
                    break;
                case REMOVE:
                    reply(target, null);
                    // Other target types can share the name
                    if (gnmi) {
                        LOG.info("Device {} removed target '{}'", peer, name);
                        final TargetState state = targets.remove(name);
                        if (state != null) {
                            release(state);
                        }
                    }
                    break;
                default:
                    break;
            }
        }

        // The reply leaves the operation unset: a client reads a target with an operation as the announcement of a peer target
        private void reply(final Target target, final String error) {
            final Target.Builder reply = Target.newBuilder()
                    .setAccept(error == null)
                    .setTarget(target.getTarget())
                    .setTargetType(target.getTargetType());
            if (error != null) {
                reply.setError(error);
            }
            out.send(RegisterOp.newBuilder().setTarget(reply).build());
        }

        // The device answers on the register stream only when it cannot open the session
        private void handleSession(final Session session) {
            final Pending request = pending.get(session.getTag());
            if (request == null || request.registration() != this || !pending.remove(session.getTag(), request)) {
                return;
            }
            LOG.warn("Device {} did not open a session for target '{}': {}", peer, request.target(), session.getError());
            request.state().tag = 0;
            scheduleRetry(request.target(), request.state());
        }

        private synchronized void requestSession(final String target, final TargetState state) {
            if (closed || targets.get(target) != state || state.tag != 0 || state.active) {
                return;
            }
            final int tag = nextTag.getAndIncrement();
            state.tag = tag;
            pending.put(tag, new Pending(this, target, state));
            out.send(RegisterOp.newBuilder().setSession(Session.newBuilder()
                    .setTag(tag)
                    .setAccept(true)
                    .setTarget(target)
                    .setTargetType(GNMI_TARGET_TYPE)).build());
            schedule(() -> expire(tag));
        }

        /** Requests the session again when the device neither opened nor declined it. */
        private synchronized void expire(final int tag) {
            final Pending request = pending.remove(tag);
            if (request != null) {
                LOG.warn("Device {} did not open a session for target '{}' within {} seconds", peer, request.target(), retrySeconds);
                request.state().tag = 0;
                requestSession(request.target(), request.state());
            }
        }

        /** Starts the session of a request the device opened a tunnel for. */
        synchronized Optional<TunnelSession> openSession(final Pending request, final SafeObserver<Data> tunnel) {
            final String target = request.target();
            final TargetState state = request.state();
            state.tag = 0;
            if (closed || targets.get(target) != state || subscription.isEmpty()) {
                return Optional.empty();
            }
            state.active = true;
            final Optional<TunnelSession> opened = sessions.open(target, peer, subscription.get(),
                    bytes -> tunnel.send(Data.newBuilder().setData(ByteString.copyFrom(bytes)).build()),
                    () -> {
                        tunnel.send(Data.newBuilder().setClose(true).build());
                        tunnel.complete();
                        sessionEnded(target, state);
                    });
            if (state.active) {
                if (opened.isPresent()) {
                    state.session = opened.get();
                } else {
                    sessionEnded(target, state);
                }
            }
            return opened;
        }

        private synchronized void sessionEnded(final String target, final TargetState state) {
            if (!state.active) {
                return;
            }
            state.active = false;
            state.session = null;
            scheduleRetry(target, state);
        }

        private void scheduleRetry(final String target, final TargetState state) {
            if (!closed && targets.get(target) == state) {
                schedule(() -> requestSession(target, state));
            }
        }

        private void schedule(final Runnable task) {
            try {
                scheduler.schedule(task, retrySeconds, TimeUnit.SECONDS);
            } catch (final RejectedExecutionException e) {
                // the listener is stopping
            }
        }

        /** Drops the session and the session request of a target that is no longer registered. */
        private void release(final TargetState state) {
            if (state.tag != 0) {
                pending.remove(state.tag);
                state.tag = 0;
            }
            final TunnelSession session = state.session;
            state.active = false;
            state.session = null;
            if (session != null) {
                session.close();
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

        private synchronized void close() {
            closed = true;
            targets.values().forEach(this::release);
            targets.clear();
            out.complete();
        }
    }
}
