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

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Test;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Session;
import org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Target;
import org.opennms.features.openconfig.proto.tunnel.TunnelGrpc;
import org.opennms.features.telemetry.protocols.openconfig.DialOutTargetSimulator.Mode;
import org.opennms.netmgt.telemetry.listeners.UdpParser;
import org.opennms.netmgt.telemetry.protocols.openconfig.calix.CalixTunnelProtocol;
import org.opennms.netmgt.telemetry.protocols.openconfig.listener.GnmiDialOutListener;

import com.codahale.metrics.MetricRegistry;

import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.grpc.stub.StreamObserver;
import io.netty.buffer.ByteBuf;

public class GnmiDialOutListenerTest {

    private static final String LISTENER = "gnmi-dialout";

    private final MetricRegistry metrics = new MetricRegistry();
    private final CapturingParser parser = new CapturingParser();
    private final List<DialOutTargetSimulator> simulators = new ArrayList<>();
    private GnmiDialOutListener listener;

    @After
    public void tearDown() throws Exception {
        simulators.forEach(DialOutTargetSimulator::close);
        if (listener != null) {
            listener.stop();
            listener.getShutdownFuture().get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void calixDeviceIsSubscribedThroughItsTunnel() throws Exception {
        startListener();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
        final Message message = parser.messages.get(0);
        // The address the device declares wins over the address the connection comes from
        assertThat(message.source.getHostString(), equalTo("192.0.2.10"));
        final Gnmi.SubscribeResponse response = Gnmi.SubscribeResponse.parseFrom(message.payload);
        assertThat(response.getUpdate().getPrefix().getTarget(), equalTo("olt-1"));
        assertThat(response.getUpdate().getUpdate(0).getVal().getUintVal(), equalTo(4000L));

        // AXOS expects a subscription without paths
        assertThat(olt.getRequests(), hasSize(1));
        assertThat(olt.getRequests().get(0).getSubscribe().getSubscriptionCount(), equalTo(0));
        assertThat(sessionsActive(), equalTo(1L));
    }

    @Test
    public void calixDeviceWithoutUsableSourceAddressIsIdentifiedByItsPeerAddress() throws Exception {
        startListener();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "not-an-address");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
        assertThat(parser.messages.get(0).source.getHostString(), equalTo("127.0.0.1"));
    }

    @Test
    public void prefixTargetSetByTheDeviceIsKept() throws Exception {
        startListener();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        final Gnmi.SubscribeResponse response = DialOutTargetSimulator.interfaceCounter("eth1", "ifInOctets", 1);
        olt.setResponses(List.of(response.toBuilder().setUpdate(response.getUpdate().toBuilder()
                .setPrefix(response.getUpdate().getPrefix().toBuilder().setTarget("configured-name"))).build()));
        olt.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
        assertThat(Gnmi.SubscribeResponse.parseFrom(parser.messages.get(0).payload).getUpdate().getPrefix().getTarget(),
                equalTo("configured-name"));
    }

    @Test
    public void grpcTunnelTargetIsSubscribedWithTheConfiguredPaths() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces/interface[name=eth1]/state/counters, /components");
        listener.setFrequency(60);
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
        final Message message = parser.messages.get(0);
        assertThat(message.source.getHostString(), equalTo("127.0.0.1"));
        assertThat(Gnmi.SubscribeResponse.parseFrom(message.payload).getUpdate().getPrefix().getTarget(), equalTo("router-1"));

        final Gnmi.SubscriptionList subscribed = router.getRequests().get(0).getSubscribe();
        assertThat(subscribed.getMode(), is(Gnmi.SubscriptionList.Mode.STREAM));
        assertThat(subscribed.getSubscriptionCount(), equalTo(2));
        assertThat(subscribed.getSubscription(0).getSampleInterval(), equalTo(TimeUnit.SECONDS.toNanos(60)));
        assertThat(subscribed.getSubscription(0).getPath().getElem(1).getKeyOrThrow("name"), equalTo("eth1"));

        // The registration is acknowledged before a session is requested
        assertThat(router.getRegisterReplies().get(0).getTarget().getAccept(), is(true));
        // An operation in the reply would announce a peer target to the device
        assertThat(router.getRegisterReplies().get(0).getTarget().getOp(), is(Target.TargetOp.UNKNOWN));
        assertThat(router.getRegisterReplies().get(1).getSession().getTargetType(), equalTo("GNMI_GNOI"));
    }

    @Test
    public void grpcTunnelTargetIsNotSubscribedWithoutPaths() throws Exception {
        startListener();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !router.getRegisterReplies().isEmpty());
        Thread.sleep(1000);
        // No session is requested
        assertThat(router.getRegisterReplies(), hasSize(1));
        assertThat(router.getRequests(), hasSize(0));
        assertThat(parser.messages, hasSize(0));
        assertThat(sessionsActive(), equalTo(0L));
    }

    @Test
    public void grpcTunnelSessionIsRequestedAgainAfterItEnds() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.setRetryInterval(1);
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 1);

        router.completeSubscriptions();

        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 2);
        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionsActive() == 1L);
    }

    @Test
    public void changedPathsAreSubscribedInTheOpenTunnel() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.setFrequency(300);
        listener.setRetryInterval(1);
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 1);

        assertThat(listener.reconfigure(
                Map.of("port", "0", "paths", "/interfaces", "frequency", "300"),
                Map.of("port", "0", "paths", "/interfaces,/components", "frequency", "30")), is(true));

        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 2);
        final Gnmi.SubscriptionList subscribed = router.getRequests().get(1).getSubscribe();
        assertThat(subscribed.getSubscriptionCount(), equalTo(2));
        assertThat(subscribed.getSubscription(1).getSampleInterval(), equalTo(TimeUnit.SECONDS.toNanos(30)));
        assertThat(listener.getFrequency(), equalTo(30));

        // The replaced subscription does not end the session, so the device is not asked for another tunnel
        Thread.sleep(2500);
        assertThat(sessionRequests(router), hasSize(1));
        assertThat(router.getRequests(), hasSize(2));
        assertThat(router.getTunnelError(), nullValue());
        assertThat(sessionsActive(), equalTo(1L));

        // Telemetry of the new subscription is received
        final int received = parser.messages.size();
        router.emit(DialOutTargetSimulator.interfaceCounter("eth1", "ifInOctets", 5000));
        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() > received);
    }

    @Test
    public void calixSessionIsNotTouchedWhenThePathsChange() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.start();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> olt.getRequests().size() == 1);

        assertThat(listener.reconfigure(Map.of("paths", "/interfaces"), Map.of("paths", "/components")), is(true));

        Thread.sleep(1000);
        assertThat(olt.getRequests(), hasSize(1));
        assertThat(olt.getTunnelError(), nullValue());
        assertThat(sessionsActive(), equalTo(1L));
    }

    @Test
    public void otherParametersNeedARestart() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.start();

        // The server socket and the tunnels depend on these
        assertThat(listener.reconfigure(Map.of("paths", "/interfaces"), Map.of("paths", "/interfaces", "keepAliveTime", "30")), is(false));
        assertThat(listener.reconfigure(Map.of("paths", "/interfaces", "port", "1"), Map.of("paths", "/components", "port", "2")), is(false));
        // Targets are only asked for a session while paths are set
        assertThat(listener.reconfigure(Map.of("paths", "/interfaces"), Map.of()), is(false));
        assertThat(listener.reconfigure(Map.of("paths", "/interfaces"), Map.of("paths", "/interfaces", "frequency", "often")), is(false));
        assertThat(listener.getPaths(), equalTo("/interfaces"));
    }

    @Test
    public void grpcTunnelSessionIsRequestedAgainWhenTheDeviceDoesNotOpenIt() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.setRetryInterval(1);
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.setOpenRequestedSessions(false);
        router.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionRequests(router).size() >= 2);
        final List<Session> requested = sessionRequests(router);
        assertThat(requested.get(1).getTag(), not(equalTo(requested.get(0).getTag())));

        // The request that timed out is no longer valid, the current one is
        router.openTunnel(requested.get(requested.size() - 1));
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 1);
    }

    @Test
    public void sessionRequestCanOnlyBeUsedOnTheConnectionItWasSentTo() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.setOpenRequestedSessions(false);
        router.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionRequests(router).size() == 1);
        final Session requested = sessionRequests(router).get(0);

        // Another host that shares the address of the device declines the session and tries to open its tunnel
        final ManagedChannel other = NettyChannelBuilder.forAddress("127.0.0.1", listener.getBoundPort()).usePlaintext().build();
        try {
            final TunnelGrpc.TunnelStub stub = TunnelGrpc.newStub(other);
            final Result<RegisterOp> registered = new Result<>();
            stub.register(registered).onNext(RegisterOp.newBuilder()
                    .setSession(Session.newBuilder().setTag(requested.getTag()).setError("declined")).build());
            final Result<Data> tunnel = new Result<>();
            stub.tunnel(tunnel).onNext(Data.newBuilder().setTag(requested.getTag()).build());
            await().atMost(15, TimeUnit.SECONDS).until(() -> tunnel.error != null);
            assertThat(Status.fromThrowable(tunnel.error).getCode(), is(Status.Code.NOT_FOUND));
            assertThat(sessionsActive(), equalTo(0L));

            router.openTunnel(requested);
            await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
            assertThat(sessionsActive(), equalTo(1L));
        } finally {
            other.shutdownNow();
        }
    }

    @Test
    public void grpcTunnelTargetCanBeRemovedAndRegisteredAgain() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.start();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 1);

        // Another service of the device with the same name does not affect the gNMI target
        router.sendTarget(Target.TargetOp.ADD, "SSH");
        router.sendTarget(Target.TargetOp.REMOVE, "SSH");
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRegisterReplies().size() == 4);
        assertThat(sessionsActive(), equalTo(1L));

        router.sendTarget(Target.TargetOp.REMOVE, "GNMI_GNOI");
        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionsActive() == 0L);

        router.sendTarget(Target.TargetOp.ADD, "GNMI_GNOI");
        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRequests().size() == 2);
        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionsActive() == 1L);
        assertThat(sessionRequests(router), hasSize(2));
    }

    @Test
    public void calixTunnelIsNotServedUnlessEnabled() throws Exception {
        listener = new GnmiDialOutListener(LISTENER, parser, metrics);
        listener.setHost("127.0.0.1");
        listener.setPort(0);
        listener.start();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> olt.getTunnelError() != null);
        assertThat(Status.fromThrowable(olt.getTunnelError()).getCode(), is(Status.Code.UNIMPLEMENTED));
        assertThat(olt.getRequests(), hasSize(0));
    }

    @Test
    public void protocolThatIsNotAvailableIsRejected() {
        listener = newListener();
        listener.setProtocols("grpctunnel, other");
        assertThrows(IllegalStateException.class, listener::start);

        // The Calix tunnel comes from its own bundle
        listener = new GnmiDialOutListener(LISTENER, parser, metrics);
        listener.setProtocols("grpctunnel, calix");
        assertThrows(IllegalStateException.class, listener::start);
    }

    @Test
    public void sessionsAreLimited() throws Exception {
        listener = newListener();
        listener.setMaxSessions(1);
        listener.start();
        final DialOutTargetSimulator olt1 = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt1.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() == 1);

        final DialOutTargetSimulator olt2 = simulator(Mode.CALIX, "olt-2", "192.0.2.11");
        olt2.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> olt2.getTunnelError() != null);
        assertThat(olt2.getRequests(), hasSize(0));
        assertThat(sessionsActive(), equalTo(1L));
    }

    @Test
    public void credentialsAreOnlySentToAuthenticatedDevices() throws Exception {
        listener = newListener();
        listener.setUsername("admin");
        listener.setPassword("secret");
        assertThrows(IllegalStateException.class, listener::start);

        // TLS alone does not identify the device
        listener.setTlsEnabled(true);
        listener.setServerCertPath(resource("server.crt"));
        listener.setServerKeyPath(resource("server.key"));
        assertThrows(IllegalStateException.class, listener::start);

        listener.setTrustCertPath(resource("client.crt"));
        listener.start();
    }

    @Test
    public void credentialsCanBeSentToUnauthenticatedDevicesWhenAllowed() throws Exception {
        listener = newListener();
        listener.setUsername("admin");
        listener.setPassword("secret");
        listener.setAllowInsecureCredentials(true);
        listener.start();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
    }

    @Test
    public void deviceCanReconnect() throws Exception {
        startListener();
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() == 1);

        olt.disconnect();
        await().atMost(15, TimeUnit.SECONDS).until(() -> sessionsActive() == 0L);

        olt.connect("127.0.0.1", listener.getBoundPort(), null);
        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() == 2);
        assertThat(sessionsActive(), equalTo(1L));
    }

    @Test
    public void devicesAreServedConcurrently() throws Exception {
        listener = newListener();
        listener.setPaths("/interfaces");
        listener.start();
        final DialOutTargetSimulator olt1 = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        final DialOutTargetSimulator olt2 = simulator(Mode.CALIX, "olt-2", "192.0.2.11");
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        olt1.connect("127.0.0.1", listener.getBoundPort(), null);
        olt2.connect("127.0.0.1", listener.getBoundPort(), null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() == 3);
        assertThat(sessionsActive(), equalTo(3L));

        olt1.emit(DialOutTargetSimulator.interfaceCounter("eth1", "ifInOctets", 5000));
        await().atMost(15, TimeUnit.SECONDS).until(() -> parser.messages.size() == 4);
        assertThat(parser.messages.get(3).source.getHostString(), equalTo("192.0.2.10"));
        assertThat(metrics.meter(MetricRegistry.name("listeners", LISTENER, "messagesReceived")).getCount(), equalTo(4L));
    }

    @Test
    public void tlsWithClientCertificate() throws Exception {
        startTlsListener(true);
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("localhost", listener.getBoundPort(), clientContext(true));

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
    }

    @Test
    public void deviceWithoutClientCertificateIsRejected() throws Exception {
        startTlsListener(true);
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("localhost", listener.getBoundPort(), clientContext(false));

        await().atMost(15, TimeUnit.SECONDS).until(() -> olt.getTunnelError() != null);
        assertThat(olt.getTunnelError(), notNullValue());
        assertThat(parser.messages, hasSize(0));
        assertThat(olt.getRequests(), hasSize(0));
    }

    @Test
    public void tlsWithoutClientAuthentication() throws Exception {
        startTlsListener(false);
        final DialOutTargetSimulator olt = simulator(Mode.CALIX, "olt-1", "192.0.2.10");
        olt.connect("localhost", listener.getBoundPort(), clientContext(false));

        await().atMost(15, TimeUnit.SECONDS).until(() -> !parser.messages.isEmpty());
        assertThat(parser.messages.size(), greaterThan(0));
    }

    private GnmiDialOutListener newListener() {
        final GnmiDialOutListener created = new GnmiDialOutListener(LISTENER, parser, metrics, List.of(new CalixTunnelProtocol()));
        created.setHost("127.0.0.1");
        created.setPort(0);
        created.setProtocols("grpctunnel,calix");
        return created;
    }

    private void startListener() throws Exception {
        listener = newListener();
        listener.start();
    }

    private void startTlsListener(final boolean requireClientCertificate) throws Exception {
        listener = newListener();
        listener.setTlsEnabled(true);
        listener.setServerCertPath(resource("server.crt"));
        listener.setServerKeyPath(resource("server.key"));
        if (requireClientCertificate) {
            listener.setTrustCertPath(resource("client.crt"));
        }
        listener.start();
    }

    private static SslContext clientContext(final boolean withCertificate) throws Exception {
        final SslContextBuilder builder = GrpcSslContexts.forClient().trustManager(new File(resource("server.crt")));
        if (withCertificate) {
            builder.keyManager(new File(resource("client.crt")), new File(resource("client.key")));
        }
        return builder.build();
    }

    private static String resource(final String name) throws Exception {
        return new File(GnmiDialOutListenerTest.class.getResource("/tls-dialout/" + name).toURI()).getAbsolutePath();
    }

    private DialOutTargetSimulator simulator(final Mode mode, final String target, final String sourceAddress) throws Exception {
        final DialOutTargetSimulator simulator = new DialOutTargetSimulator(mode, target, sourceAddress);
        simulator.setResponses(List.of(DialOutTargetSimulator.interfaceCounter("eth1", "ifInOctets", 4000)));
        simulator.start();
        simulators.add(simulator);
        return simulator;
    }

    private static List<Session> sessionRequests(final DialOutTargetSimulator simulator) {
        return simulator.getRegisterReplies().stream().filter(RegisterOp::hasSession).map(RegisterOp::getSession).toList();
    }

    private long sessionsActive() {
        return metrics.counter(MetricRegistry.name("listeners", LISTENER, "sessionsActive")).getCount();
    }

    private static class Result<T> implements StreamObserver<T> {
        private volatile Throwable error;

        @Override
        public void onNext(final T value) {
        }

        @Override
        public void onError(final Throwable t) {
            error = t;
        }

        @Override
        public void onCompleted() {
        }
    }

    private static class Message {
        private final InetSocketAddress source;
        private final byte[] payload;

        private Message(final InetSocketAddress source, final byte[] payload) {
            this.source = source;
            this.payload = payload;
        }
    }

    private static class CapturingParser implements UdpParser {
        private final List<Message> messages = new CopyOnWriteArrayList<>();

        @Override
        public CompletableFuture<?> parse(final ByteBuf buffer, final InetSocketAddress remoteAddress,
                                          final InetSocketAddress localAddress) {
            final byte[] payload = new byte[buffer.readableBytes()];
            buffer.getBytes(buffer.readerIndex(), payload);
            messages.add(new Message(remoteAddress, payload));
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public String getName() {
            return "capture";
        }

        @Override
        public String getDescription() {
            return "capture";
        }

        @Override
        public Object dumpInternalState() {
            return null;
        }

        @Override
        public void start(final ScheduledExecutorService executorService) {
        }

        @Override
        public void stop() {
        }
    }
}
