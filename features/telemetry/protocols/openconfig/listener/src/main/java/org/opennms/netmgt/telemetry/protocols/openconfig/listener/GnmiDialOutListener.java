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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.opennms.core.grpc.common.GrpcIpcUtils;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.openconfig.telemetry.OpenConfigClientImpl;
import org.opennms.netmgt.telemetry.api.receiver.GracefulShutdownListener;
import org.opennms.netmgt.telemetry.api.receiver.Parser;
import org.opennms.netmgt.telemetry.listeners.UdpParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.codahale.metrics.Counter;
import com.codahale.metrics.Meter;
import com.codahale.metrics.MetricRegistry;
import com.google.common.base.Splitter;
import com.google.common.base.Strings;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.netty.buffer.Unpooled;

/**
 * Accepts gNMI dial-out connections: devices connect to this listener and telemetry is
 * subscribed to through a tunnel the device opens. Calix AXOS tunnels and OpenConfig
 * grpctunnel are served on the same port.
 */
public class GnmiDialOutListener implements GracefulShutdownListener, SessionFactory, TunnelSession.Sink {
    private static final Logger LOG = LoggerFactory.getLogger(GnmiDialOutListener.class);

    static final Context.Key<InetSocketAddress> PEER = Context.key("gnmi-dialout-peer");

    private final String name;
    private final UdpParser parser;
    private final Meter messagesReceived;
    private final Counter sessionsActive;

    private String host;
    private int port = 9339;
    private int maxMessageSize = GrpcIpcUtils.DEFAULT_MESSAGE_SIZE;
    private boolean tlsEnabled;
    private String serverCertPath;
    private String serverKeyPath;
    private String trustCertPath;

    private String paths;
    private int frequency = 300;
    private String origin;
    private int retryInterval = 30;
    private final TunnelSession.Settings targetSettings = new TunnelSession.Settings();

    private final Set<TunnelSession> sessions = ConcurrentHashMap.newKeySet();
    private ScheduledExecutorService scheduler;
    private Server server;
    private InetSocketAddress localAddress;
    private CompletableFuture<String> stopFuture = CompletableFuture.completedFuture(null);

    public GnmiDialOutListener(final String name, final UdpParser parser, final MetricRegistry metrics) {
        this.name = Objects.requireNonNull(name);
        this.parser = Objects.requireNonNull(parser);
        Objects.requireNonNull(metrics);
        this.messagesReceived = metrics.meter(MetricRegistry.name("listeners", name, "messagesReceived"));
        this.sessionsActive = metrics.counter(MetricRegistry.name("listeners", name, "sessionsActive"));
    }

    @Override
    public void start() throws InterruptedException {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            final Thread thread = new Thread(r, "telemetryd-gnmi-dialout-" + name);
            thread.setDaemon(true);
            return thread;
        });
        parser.start(scheduler);

        final InetSocketAddress address = Strings.isNullOrEmpty(host)
                ? new InetSocketAddress(port)
                : new InetSocketAddress(host, port);
        final NettyServerBuilder builder = NettyServerBuilder.forAddress(address)
                .maxInboundMessageSize(maxMessageSize)
                // Devices keep idle tunnels alive with pings
                .permitKeepAliveTime(10, TimeUnit.SECONDS)
                .permitKeepAliveWithoutCalls(true);
        if (tlsEnabled) {
            final Properties tls = new Properties();
            setIfPresent(tls, GrpcIpcUtils.SERVER_CERTIFICATE_FILE_PATH, serverCertPath);
            setIfPresent(tls, GrpcIpcUtils.PRIVATE_KEY_FILE_PATH, serverKeyPath);
            setIfPresent(tls, GrpcIpcUtils.TRUST_CERTIFICATE_FILE_PATH, trustCertPath);
            final SslContextBuilder ssl = GrpcIpcUtils.getSslContextBuilder(tls);
            if (ssl == null) {
                throw new IllegalStateException("TLS is enabled for gNMI dial-out listener " + name
                        + " but serverCertPath or serverKeyPath is not set");
            }
            try {
                builder.sslContext(ssl.build());
            } catch (final IOException e) {
                throw new IllegalStateException("Cannot set up TLS for gNMI dial-out listener " + name, e);
            }
        }
        final ServerInterceptor peerInterceptor = new PeerInterceptor();
        builder.addService(ServerInterceptors.intercept(new CalixTunnelService(this), peerInterceptor));
        builder.addService(ServerInterceptors.intercept(
                new OpenConfigTunnelService(this, scheduler, retryInterval), peerInterceptor));
        try {
            server = builder.build().start();
        } catch (final IOException e) {
            scheduler.shutdownNow();
            throw new IllegalStateException("Cannot start gNMI dial-out listener " + name + " on " + address, e);
        }
        localAddress = new InetSocketAddress(address.getAddress(), server.getPort());
        LOG.info("gNMI dial-out listener {} started on {} (TLS {})", name, localAddress, tlsEnabled ? "enabled" : "disabled");
    }

    @Override
    public void stop() throws InterruptedException {
        final Server stopping = server;
        if (stopping == null) {
            return;
        }
        server = null;
        sessions.forEach(TunnelSession::close);
        stopping.shutdownNow();
        final ScheduledExecutorService stoppingScheduler = scheduler;
        stopFuture = CompletableFuture.supplyAsync(() -> {
            try {
                stopping.awaitTermination(30, TimeUnit.SECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            parser.stop();
            stoppingScheduler.shutdownNow();
            return name;
        });
    }

    @Override
    public Future getShutdownFuture() {
        return stopFuture;
    }

    @Override
    public Optional<TunnelSession> open(final Variant variant, final String target, final InetSocketAddress source,
                                        final Consumer<byte[]> toDevice, final Runnable onClosed) {
        final Gnmi.SubscribeRequest request = variant == Variant.CALIX ? calixRequest() : pathRequest();
        if (request == null) {
            LOG.warn("Not subscribing to target '{}' at {}: the listener {} has no paths configured", target, source, name);
            return Optional.empty();
        }
        final TunnelSession[] holder = new TunnelSession[1];
        final TunnelSession session = new TunnelSession(target, source, request, targetSettings, toDevice, () -> {
            if (sessions.remove(holder[0])) {
                sessionsActive.dec();
            }
            onClosed.run();
        }, this);
        holder[0] = session;
        sessions.add(session);
        sessionsActive.inc();
        try {
            session.start();
        } catch (final IOException | RuntimeException e) {
            LOG.warn("Cannot open a gNMI session to target '{}' at {}: {}", target, source, e.getMessage());
            session.close();
            return Optional.empty();
        }
        return Optional.of(session);
    }

    @Override
    public void accept(final InetSocketAddress source, final byte[] payload) {
        messagesReceived.mark();
        try {
            parser.parse(Unpooled.wrappedBuffer(payload), source, localAddress);
        } catch (final Exception e) {
            LOG.warn("Cannot dispatch a telemetry message from {}: {}", source, e.getMessage());
        }
    }

    // AXOS streams the sensor groups configured on the device and expects an empty subscription list
    private static Gnmi.SubscribeRequest calixRequest() {
        return Gnmi.SubscribeRequest.newBuilder().setSubscribe(Gnmi.SubscriptionList.getDefaultInstance()).build();
    }

    private Gnmi.SubscribeRequest pathRequest() {
        if (Strings.isNullOrEmpty(paths)) {
            return null;
        }
        final Gnmi.SubscriptionList.Builder list = Gnmi.SubscriptionList.newBuilder().setMode(Gnmi.SubscriptionList.Mode.STREAM);
        for (final String path : Splitter.on(',').trimResults().omitEmptyStrings().split(paths)) {
            list.addSubscription(Gnmi.Subscription.newBuilder()
                    .setPath(OpenConfigClientImpl.buildGnmiPath(path, origin))
                    .setSampleInterval(TimeUnit.SECONDS.toNanos(frequency))
                    .setMode(Gnmi.SubscriptionMode.SAMPLE));
        }
        return Gnmi.SubscribeRequest.newBuilder().setSubscribe(list).build();
    }

    private static void setIfPresent(final Properties properties, final String key, final String value) {
        if (!Strings.isNullOrEmpty(value)) {
            properties.setProperty(key, value);
        }
    }

    private static class PeerInterceptor implements ServerInterceptor {
        @Override
        public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(final ServerCall<ReqT, RespT> call, final Metadata headers,
                                                                     final ServerCallHandler<ReqT, RespT> next) {
            final SocketAddress remote = call.getAttributes().get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR);
            final InetSocketAddress peer = remote instanceof InetSocketAddress ? (InetSocketAddress) remote : null;
            return Contexts.interceptCall(Context.current().withValue(PEER, peer), call, headers, next);
        }
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDescription() {
        return String.format("gNMI dial-out %s:%s", host != null ? host : "*", port);
    }

    @Override
    public Collection<? extends Parser> getParsers() {
        return Collections.singleton(parser);
    }

    /** The port the listener is bound to, which differs from the configured port when that is 0. */
    public int getBoundPort() {
        return server != null ? server.getPort() : port;
    }

    public String getHost() {
        return host;
    }

    public void setHost(final String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(final int port) {
        this.port = port;
    }

    public int getMaxMessageSize() {
        return maxMessageSize;
    }

    public void setMaxMessageSize(final int maxMessageSize) {
        this.maxMessageSize = maxMessageSize;
        this.targetSettings.maxMessageSize = maxMessageSize;
    }

    public boolean isTlsEnabled() {
        return tlsEnabled;
    }

    public void setTlsEnabled(final boolean tlsEnabled) {
        this.tlsEnabled = tlsEnabled;
    }

    public String getServerCertPath() {
        return serverCertPath;
    }

    public void setServerCertPath(final String serverCertPath) {
        this.serverCertPath = serverCertPath;
    }

    public String getServerKeyPath() {
        return serverKeyPath;
    }

    public void setServerKeyPath(final String serverKeyPath) {
        this.serverKeyPath = serverKeyPath;
    }

    public String getTrustCertPath() {
        return trustCertPath;
    }

    public void setTrustCertPath(final String trustCertPath) {
        this.trustCertPath = trustCertPath;
    }

    public String getPaths() {
        return paths;
    }

    public void setPaths(final String paths) {
        this.paths = paths;
    }

    public int getFrequency() {
        return frequency;
    }

    public void setFrequency(final int frequency) {
        this.frequency = frequency;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(final String origin) {
        this.origin = origin;
    }

    public int getRetryInterval() {
        return retryInterval;
    }

    public void setRetryInterval(final int retryInterval) {
        this.retryInterval = retryInterval;
    }

    public boolean isTargetTlsEnabled() {
        return targetSettings.tlsEnabled;
    }

    public void setTargetTlsEnabled(final boolean targetTlsEnabled) {
        this.targetSettings.tlsEnabled = targetTlsEnabled;
    }

    public boolean isTargetTlsSkipVerify() {
        return targetSettings.tlsSkipVerify;
    }

    public void setTargetTlsSkipVerify(final boolean targetTlsSkipVerify) {
        this.targetSettings.tlsSkipVerify = targetTlsSkipVerify;
    }

    public String getTargetTrustCertPath() {
        return targetSettings.trustCertPath;
    }

    public void setTargetTrustCertPath(final String targetTrustCertPath) {
        this.targetSettings.trustCertPath = targetTrustCertPath;
    }

    public String getUsername() {
        return targetSettings.username;
    }

    public void setUsername(final String username) {
        this.targetSettings.username = username;
    }

    public String getPassword() {
        return targetSettings.password;
    }

    public void setPassword(final String password) {
        this.targetSettings.password = password;
    }
}
