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

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.openconfig.proto.gnmi.gNMIGrpc;
import org.opennms.features.openconfig.telemetry.GrpcClientInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.base.Strings;

import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NegotiationType;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;

/**
 * One gNMI Subscribe call to a device, carried over the byte stream of a dial-out tunnel.
 * The tunnel is bridged to a loopback socket so that a regular gRPC channel can run over it.
 */
public class TunnelSession implements Closeable {
    private static final Logger LOG = LoggerFactory.getLogger(TunnelSession.class);
    private static final long CONNECT_TIMEOUT_SECONDS = 10;

    interface Sink {
        void accept(InetSocketAddress source, byte[] payload);
    }

    /** Settings of the gNMI channel that runs inside the tunnel. */
    static class Settings {
        boolean tlsEnabled;
        boolean tlsSkipVerify;
        String trustCertPath;
        String username;
        String password;
        int maxMessageSize;
    }

    private final String target;
    private final InetSocketAddress source;
    private volatile Gnmi.SubscribeRequest request;
    private final Settings settings;
    private final Consumer<byte[]> toDevice;
    private final Runnable onClosed;
    private final Sink sink;

    private final CompletableFuture<Socket> socket = new CompletableFuture<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object writeLock = new Object();
    private ServerSocket serverSocket;
    private ManagedChannel channel;
    // The Subscribe call in use, calls it replaced are ignored when they end
    private volatile ClientCallStreamObserver<Gnmi.SubscribeRequest> call;

    TunnelSession(final String target, final InetSocketAddress source, final Gnmi.SubscribeRequest request,
                  final Settings settings, final Consumer<byte[]> toDevice, final Runnable onClosed, final Sink sink) {
        this.target = Strings.nullToEmpty(target);
        this.source = Objects.requireNonNull(source);
        this.request = Objects.requireNonNull(request);
        this.settings = Objects.requireNonNull(settings);
        this.toDevice = Objects.requireNonNull(toDevice);
        this.onClosed = Objects.requireNonNull(onClosed);
        this.sink = Objects.requireNonNull(sink);
    }

    String getTarget() {
        return target;
    }

    InetSocketAddress getSource() {
        return source;
    }

    synchronized void start() throws IOException {
        serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        final Thread pump = new Thread(this::pump, "gnmi-dialout-" + source.getHostString());
        pump.setDaemon(true);
        pump.start();

        channel = buildChannel(serverSocket.getLocalPort());
        subscribe();
    }

    /** Replaces the subscription with the given one. The tunnel and the gRPC channel inside it stay open. */
    synchronized void resubscribe(final Gnmi.SubscribeRequest newRequest) {
        request = Objects.requireNonNull(newRequest);
        // A session that is not started yet subscribes with the new request
        if (closed.get() || channel == null) {
            return;
        }
        final ClientCallStreamObserver<Gnmi.SubscribeRequest> replaced = call;
        call = null;
        if (replaced != null) {
            replaced.cancel("The subscription changed", null);
        }
        subscribe();
        LOG.debug("gNMI subscription to {} ({}) was replaced", target, source);
    }

    private boolean isCurrent(final ClientCallStreamObserver<Gnmi.SubscribeRequest> stream) {
        return call == stream;
    }

    // The caller holds the lock of the session
    private void subscribe() {
        gNMIGrpc.newStub(channel).subscribe(new ClientResponseObserver<Gnmi.SubscribeRequest, Gnmi.SubscribeResponse>() {
            private ClientCallStreamObserver<Gnmi.SubscribeRequest> stream;

            @Override
            public void beforeStart(final ClientCallStreamObserver<Gnmi.SubscribeRequest> requestStream) {
                stream = requestStream;
                call = requestStream;
            }

            @Override
            public void onNext(final Gnmi.SubscribeResponse response) {
                if (!isCurrent(stream)) {
                    return;
                }
                sink.accept(source, stampTarget(response, target).toByteArray());
            }

            @Override
            public void onError(final Throwable t) {
                if (!isCurrent(stream)) {
                    return;
                }
                if (!closed.get()) {
                    LOG.warn("gNMI subscription to {} ({}) failed: {}", target, source, t.getMessage());
                }
                close();
            }

            @Override
            public void onCompleted() {
                if (!isCurrent(stream)) {
                    return;
                }
                LOG.info("gNMI subscription to {} ({}) was completed by the device", target, source);
                close();
            }
        }).onNext(request);
    }

    private ManagedChannel buildChannel(final int port) throws IOException {
        final NettyChannelBuilder builder = NettyChannelBuilder
                .forAddress(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        if (settings.maxMessageSize > 0) {
            builder.maxInboundMessageSize(settings.maxMessageSize);
        }
        if (settings.tlsEnabled) {
            final SslContextBuilder ssl = GrpcSslContexts.forClient();
            if (settings.tlsSkipVerify) {
                ssl.trustManager(InsecureTrustManagerFactory.INSTANCE);
            } else if (!Strings.isNullOrEmpty(settings.trustCertPath)) {
                ssl.trustManager(new File(settings.trustCertPath));
            }
            builder.negotiationType(NegotiationType.TLS).sslContext(ssl.build());
            // The channel connects to the loopback bridge, so the device name is the authority to verify
            if (!target.isEmpty()) {
                builder.overrideAuthority(target);
            }
        } else {
            builder.usePlaintext();
        }
        if (!Strings.isNullOrEmpty(settings.username) && !Strings.isNullOrEmpty(settings.password)) {
            final Metadata metadata = new Metadata();
            metadata.put(Metadata.Key.of("username", Metadata.ASCII_STRING_MARSHALLER), settings.username);
            metadata.put(Metadata.Key.of("password", Metadata.ASCII_STRING_MARSHALLER), settings.password);
            builder.intercept(new GrpcClientInterceptor(metadata));
        }
        return builder.build();
    }

    /** Copies bytes written by the gRPC channel into the tunnel. */
    private void pump() {
        try (Socket accepted = serverSocket.accept()) {
            // Only the channel of this session may use the bridge
            serverSocket.close();
            accepted.setTcpNoDelay(true);
            socket.complete(accepted);
            final InputStream in = accepted.getInputStream();
            final byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) {
                    toDevice.accept(Arrays.copyOf(buffer, read));
                }
            }
        } catch (final IOException | RuntimeException e) {
            if (!closed.get()) {
                LOG.debug("Tunnel bridge for {} ({}) failed: {}", target, source, e.getMessage());
            }
        } finally {
            socket.completeExceptionally(new IOException("Tunnel bridge closed"));
            close();
        }
    }

    /** Hands bytes received from the tunnel to the gRPC channel. */
    public void fromDevice(final byte[] data) {
        if (closed.get() || data.length == 0) {
            return;
        }
        try {
            final OutputStream out = socket.get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS).getOutputStream();
            synchronized (writeLock) {
                out.write(data);
                out.flush();
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            close();
        } catch (final Exception e) {
            if (!closed.get()) {
                LOG.debug("Cannot pass tunnel data of {} ({}) on: {}", target, source, e.getMessage());
            }
            close();
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (this) {
            if (channel != null) {
                channel.shutdownNow();
            }
            closeQuietly(serverSocket);
        }
        if (socket.isDone() && !socket.isCompletedExceptionally()) {
            closeQuietly(socket.getNow(null));
        }
        onClosed.run();
    }

    private static void closeQuietly(final Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (final IOException e) {
                // ignore
            }
        }
    }

    /**
     * Sets the tunnel's target name as the prefix target when the device left it empty,
     * so that the adapter can resolve devices that are not reachable by their source address.
     */
    static Gnmi.SubscribeResponse stampTarget(final Gnmi.SubscribeResponse response, final String target) {
        if (Strings.isNullOrEmpty(target) || !response.hasUpdate()
                || !response.getUpdate().getPrefix().getTarget().isEmpty()) {
            return response;
        }
        final Gnmi.Notification update = response.getUpdate();
        return response.toBuilder()
                .setUpdate(update.toBuilder().setPrefix(update.getPrefix().toBuilder().setTarget(target)))
                .build();
    }
}
