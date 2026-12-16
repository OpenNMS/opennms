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
package org.opennms.features.telemetry.protocols.openconfig;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket;
import org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.TargetDiscovery;
import org.opennms.features.openconfig.proto.calix.gNMITunnelGrpc;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.openconfig.proto.gnmi.gNMIGrpc;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Session;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Target;
import org.opennms.features.openconfig.proto.tunnel.TunnelGrpc;

import com.google.protobuf.ByteString;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NegotiationType;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.stub.StreamObserver;

/**
 * A device that dials out to a gNMI collector. It runs a gNMI server on a loopback port and
 * exposes it to the collector through a Calix gNMITunnel or an OpenConfig grpctunnel.
 */
public class DialOutTargetSimulator implements Closeable {

    public enum Mode {
        CALIX,
        GRPCTUNNEL
    }

    private final Mode mode;
    private final String target;
    private final String sourceAddress;

    private final List<Gnmi.SubscribeRequest> requests = new CopyOnWriteArrayList<>();
    private final List<RegisterOp> registerReplies = new CopyOnWriteArrayList<>();
    private final List<StreamObserver<Gnmi.SubscribeResponse>> subscribers = new CopyOnWriteArrayList<>();
    private volatile List<Gnmi.SubscribeResponse> responses = List.of();

    private Server gnmiServer;
    private ManagedChannel channel;
    private TunnelGrpc.TunnelStub tunnelStub;
    private StreamObserver<RegisterOp> register;
    private volatile boolean openRequestedSessions = true;
    private volatile Throwable tunnelError;

    public DialOutTargetSimulator(final Mode mode, final String target, final String sourceAddress) {
        this.mode = mode;
        this.target = target;
        this.sourceAddress = sourceAddress;
    }

    /** Responses that are sent as soon as the collector subscribes. */
    public void setResponses(final List<Gnmi.SubscribeResponse> responses) {
        this.responses = List.copyOf(responses);
    }

    public List<Gnmi.SubscribeRequest> getRequests() {
        return requests;
    }

    public List<RegisterOp> getRegisterReplies() {
        return registerReplies;
    }

    public Throwable getTunnelError() {
        return tunnelError;
    }

    /** Set to false for a device that ignores the session requests of the collector. */
    public void setOpenRequestedSessions(final boolean openRequestedSessions) {
        this.openRequestedSessions = openRequestedSessions;
    }

    /** Sends a target registration of the grpctunnel protocol. */
    public void sendTarget(final Target.TargetOp op, final String targetType) {
        synchronized (register) {
            register.onNext(RegisterOp.newBuilder().setTarget(Target.newBuilder()
                    .setOp(op)
                    .setTarget(target)
                    .setTargetType(targetType)).build());
        }
    }

    /** Opens the tunnel of a session the collector requested. */
    public void openTunnel(final Session session) {
        openTunnel(tunnelStub, session);
    }

    public void start() throws IOException {
        gnmiServer = NettyServerBuilder.forAddress(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                .addService(new GnmiService())
                .build()
                .start();
    }

    /** Sends a response on every active subscription. */
    public void emit(final Gnmi.SubscribeResponse response) {
        subscribers.forEach(subscriber -> {
            synchronized (subscriber) {
                subscriber.onNext(response);
            }
        });
    }

    /** Ends every active subscription, as a device does when its gNMI server restarts. */
    public void completeSubscriptions() {
        final List<StreamObserver<Gnmi.SubscribeResponse>> active = new ArrayList<>(subscribers);
        subscribers.clear();
        active.forEach(subscriber -> {
            synchronized (subscriber) {
                subscriber.onCompleted();
            }
        });
    }

    public void connect(final String host, final int port, final SslContext sslContext) {
        final NettyChannelBuilder builder = NettyChannelBuilder.forAddress(host, port);
        if (sslContext != null) {
            builder.negotiationType(NegotiationType.TLS).sslContext(sslContext);
        } else {
            builder.usePlaintext();
        }
        channel = builder.build();
        tunnelError = null;
        if (mode == Mode.CALIX) {
            connectCalix();
        } else {
            connectGrpcTunnel();
        }
    }

    public void disconnect() {
        if (channel != null) {
            channel.shutdownNow();
            channel = null;
        }
    }

    private void connectCalix() {
        // The bridge is connected before the tunnel is announced, so that no byte of the collector is lost
        final Bridge bridge = new Bridge();
        final StreamObserver<IPPacket> out = gNMITunnelGrpc.newStub(channel).tunnel(new StreamObserver<>() {
            @Override
            public void onNext(final IPPacket packet) {
                bridge.write(packet.getPacket().toByteArray());
            }

            @Override
            public void onError(final Throwable t) {
                tunnelError = t;
                bridge.close();
            }

            @Override
            public void onCompleted() {
                bridge.close();
            }
        });
        out.onNext(IPPacket.newBuilder().setTd(TargetDiscovery.newBuilder()
                .setModelName("E9-2")
                .setMfgName("Calix")
                .setTarget(target)
                .setSourceAddress(sourceAddress == null ? "" : sourceAddress)).build());
        bridge.pump(bytes -> {
            synchronized (out) {
                out.onNext(IPPacket.newBuilder().setPacket(ByteString.copyFrom(bytes)).build());
            }
        });
    }

    private void connectGrpcTunnel() {
        final TunnelGrpc.TunnelStub stub = TunnelGrpc.newStub(channel);
        tunnelStub = stub;
        register = stub.register(new StreamObserver<>() {
            @Override
            public void onNext(final RegisterOp op) {
                registerReplies.add(op);
                if (op.hasSession() && openRequestedSessions) {
                    openTunnel(stub, op.getSession());
                }
            }

            @Override
            public void onError(final Throwable t) {
                tunnelError = t;
            }

            @Override
            public void onCompleted() {
            }
        });
        sendTarget(Target.TargetOp.ADD, "GNMI_GNOI");
    }

    private void openTunnel(final TunnelGrpc.TunnelStub stub, final Session session) {
        final Bridge bridge = new Bridge();
        final StreamObserver<Data> out = stub.tunnel(new StreamObserver<>() {
            @Override
            public void onNext(final Data data) {
                bridge.write(data.getData().toByteArray());
                if (data.getClose()) {
                    bridge.close();
                }
            }

            @Override
            public void onError(final Throwable t) {
                bridge.close();
            }

            @Override
            public void onCompleted() {
                bridge.close();
            }
        });
        out.onNext(Data.newBuilder().setTag(session.getTag()).build());
        bridge.pump(bytes -> {
            synchronized (out) {
                out.onNext(Data.newBuilder().setData(ByteString.copyFrom(bytes)).build());
            }
        });
    }

    @Override
    public void close() {
        disconnect();
        if (gnmiServer != null) {
            gnmiServer.shutdownNow();
        }
    }

    /** Connects a tunnel to the local gNMI server. */
    private class Bridge {
        private final Socket socket;

        Bridge() {
            try {
                socket = new Socket(InetAddress.getLoopbackAddress(), gnmiServer.getPort());
                socket.setTcpNoDelay(true);
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        /** Starts to copy the bytes of the gNMI server into the tunnel. */
        void pump(final Consumer<byte[]> toCollector) {
            final Socket connected = socket;
            final Thread pump = new Thread(() -> {
                try {
                    final InputStream in = connected.getInputStream();
                    final byte[] buffer = new byte[16 * 1024];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read > 0) {
                            toCollector.accept(Arrays.copyOf(buffer, read));
                        }
                    }
                } catch (final IOException | RuntimeException e) {
                    // the tunnel or the socket was closed
                }
            }, "dialout-simulator-" + target);
            pump.setDaemon(true);
            pump.start();
        }

        synchronized void write(final byte[] data) {
            if (data.length == 0) {
                return;
            }
            try {
                final OutputStream out = socket.getOutputStream();
                out.write(data);
                out.flush();
            } catch (final IOException e) {
                close();
            }
        }

        synchronized void close() {
            try {
                socket.close();
            } catch (final IOException e) {
                // ignore
            }
        }
    }

    private class GnmiService extends gNMIGrpc.gNMIImplBase {
        @Override
        public StreamObserver<Gnmi.SubscribeRequest> subscribe(final StreamObserver<Gnmi.SubscribeResponse> responseObserver) {
            return new StreamObserver<>() {
                @Override
                public void onNext(final Gnmi.SubscribeRequest request) {
                    requests.add(request);
                    synchronized (responseObserver) {
                        responses.forEach(responseObserver::onNext);
                    }
                    subscribers.add(responseObserver);
                }

                @Override
                public void onError(final Throwable t) {
                    subscribers.remove(responseObserver);
                }

                @Override
                public void onCompleted() {
                    subscribers.remove(responseObserver);
                }
            };
        }
    }

    /** An interface counter update like the ones {@link OpenConfigTestServer} sends. */
    public static Gnmi.SubscribeResponse interfaceCounter(final String ifName, final String counter, final long value) {
        return Gnmi.SubscribeResponse.newBuilder().setUpdate(Gnmi.Notification.newBuilder()
                .setTimestamp(TimeUnit.MILLISECONDS.toNanos(System.currentTimeMillis()))
                .setPrefix(Gnmi.Path.newBuilder()
                        .addElem(Gnmi.PathElem.newBuilder().setName("interfaces"))
                        .addElem(Gnmi.PathElem.newBuilder().setName("interface").putKey("name", ifName)))
                .addUpdate(Gnmi.Update.newBuilder()
                        .setPath(Gnmi.Path.newBuilder().addElem(Gnmi.PathElem.newBuilder().setName(counter)))
                        .setVal(Gnmi.TypedValue.newBuilder().setUintVal(value)))).build();
    }

    /**
     * Runs a simulated device against a collector:
     * {@code DialOutTargetSimulator <calix|grpctunnel> <host> <port> <target> [source-address]}
     */
    public static void main(final String[] args) throws Exception {
        if (args.length < 4) {
            System.err.println("usage: <calix|grpctunnel> <host> <port> <target> [source-address]");
            System.exit(1);
        }
        final Mode mode = "calix".equalsIgnoreCase(args[0]) ? Mode.CALIX : Mode.GRPCTUNNEL;
        try (DialOutTargetSimulator simulator = new DialOutTargetSimulator(mode, args[3], args.length > 4 ? args[4] : null)) {
            simulator.start();
            simulator.connect(args[1], Integer.parseInt(args[2]), null);
            long octets = 0;
            while (true) {
                octets += 1000;
                simulator.emit(interfaceCounter("eth1", "ifInOctets", octets));
                Thread.sleep(10_000);
            }
        }
    }
}
