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
import static org.hamcrest.Matchers.notNullValue;

import java.io.File;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Test;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.telemetry.protocols.openconfig.DialOutTargetSimulator.Mode;
import org.opennms.netmgt.telemetry.listeners.UdpParser;
import org.opennms.netmgt.telemetry.protocols.openconfig.listener.GnmiDialOutListener;

import com.codahale.metrics.MetricRegistry;

import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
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
        assertThat(router.getRegisterReplies().get(1).getSession().getTargetType(), equalTo("GNMI_GNOI"));
    }

    @Test
    public void grpcTunnelTargetIsNotSubscribedWithoutPaths() throws Exception {
        startListener();
        final DialOutTargetSimulator router = simulator(Mode.GRPCTUNNEL, "router-1", null);
        router.connect("127.0.0.1", listener.getBoundPort(), null);

        await().atMost(15, TimeUnit.SECONDS).until(() -> router.getRegisterReplies().size() >= 2);
        Thread.sleep(1000);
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
        final GnmiDialOutListener created = new GnmiDialOutListener(LISTENER, parser, metrics);
        created.setHost("127.0.0.1");
        created.setPort(0);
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

    private long sessionsActive() {
        return metrics.counter(MetricRegistry.name("listeners", LISTENER, "sessionsActive")).getCount();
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
