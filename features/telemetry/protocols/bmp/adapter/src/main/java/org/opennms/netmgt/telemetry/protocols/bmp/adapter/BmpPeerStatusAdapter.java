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
package org.opennms.netmgt.telemetry.protocols.bmp.adapter;

import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.address;

import java.net.InetAddress;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.opennms.netmgt.telemetry.protocols.collection.AbstractAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.InvalidProtocolBufferException;

/**
 * Turns the state of BGP peers, and of the BMP session itself, into events.
 */
public class BmpPeerStatusAdapter extends AbstractAdapter {
    private static final Logger LOG = LoggerFactory.getLogger(BmpPeerStatusAdapter.class);

    private final EventForwarder eventForwarder;
    private final BmpRouterResolver routerResolver;

    /** What is known of the BMP session of a router, by its location and source address. */
    private static final class Session {
        private BmpRouterResolver.Router router;
        private String sysName = "";
        private boolean known;
        private boolean connected;
        private boolean upPending;
    }

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    private String metaDataNodeLookup;

    public BmpPeerStatusAdapter(final AdapterDefinition adapterConfig,
                                final InterfaceToNodeCache interfaceToNodeCache,
                                final EventForwarder eventForwarder,
                                final MetricRegistry metricRegistry,
                                final NodeDao nodeDao,
                                final TransactionOperations transactionOperations) {
        super(adapterConfig, metricRegistry);
        this.eventForwarder = Objects.requireNonNull(eventForwarder);
        this.routerResolver = new BmpRouterResolver(interfaceToNodeCache, nodeDao, transactionOperations);
    }

    @Override
    public void handleMessage(final TelemetryMessageLogEntry messageLogEntry,
                              final TelemetryMessageLog messageLog) {
        LOG.trace("Parsing packet: {}", messageLogEntry);

        final Transport.Message message;
        try {
            message = Transport.Message.parseFrom(messageLogEntry.getByteArray());
        } catch (final InvalidProtocolBufferException e) {
            LOG.error("Invalid message", e);
            return;
        }

        final Instant received = Instant.ofEpochMilli(messageLogEntry.getTimestamp());
        final InetAddress sourceAddress = InetAddressUtils.getInetAddress(messageLog.getSourceAddress());

        switch (message.getPacketCase()) {
            case PEER_UP:
                this.router(message, messageLog, sourceAddress, received).ifPresent(router -> {
                    final Transport.PeerUpPacket peerUp = message.getPeerUp();
                    final EventBuilder event = this.peerEvent(EventConstants.BMP_PEER_UP, router, peerUp.getPeer());
                    event.addParam("tableName", peerUp.getTableName());
                    this.eventForwarder.sendNow(event.getEvent());
                });
                break;

            case PEER_DOWN:
                this.router(message, messageLog, sourceAddress, received).ifPresent(router -> {
                    final Transport.PeerDownPacket peerDown = message.getPeerDown();
                    final EventBuilder event = this.peerEvent(EventConstants.BMP_PEER_DOWN, router, peerDown.getPeer());
                    event.addParam("error", error(peerDown));
                    this.eventForwarder.sendNow(event.getEvent());
                });
                break;

            case INITIATION: {
                final Session session = this.session(messageLog, sourceAddress);
                synchronized (session) {
                    this.router(message, messageLog, sourceAddress, received).ifPresent(router -> session.router = router);
                    session.sysName = message.getInitiation().getSysName();
                    session.known = true;
                    session.connected = true;
                    // Sent once the node of the router is known, which may take its first Peer Up
                    session.upPending = true;
                    this.sendRouterUp(session, received, sourceAddress);
                }
                break;
            }
            case TERMINATION:
                this.routerDown(message, messageLog, sourceAddress, received,
                        "Session terminated by the router: " + terminationReason(message.getTermination().getReason()));
                break;

            case HEARTBEAT:
                // The listener reports its connected routers whenever a session opens or closes. A router
                // missing from that list has lost its session, with or without a termination message.
                final Transport.Heartbeat heartbeat = message.getHeartbeat();
                if (heartbeat.getMode() == Transport.Heartbeat.Mode.CHANGE
                        && heartbeat.getRoutersList().stream().map(BmpAdapterTools::address).noneMatch(sourceAddress::equals)) {
                    this.routerDown(message, messageLog, sourceAddress, received, "Connection closed");
                }
                break;

            default:
                break;
        }
    }

    /**
     * The node of the router that sent the message. A router that is only found by its BGP
     * identifier is not found by the messages that carry none: the start and the loss of its
     * session. Those go by the node its other messages resolved to.
     */
    private Optional<BmpRouterResolver.Router> router(final Transport.Message message, final TelemetryMessageLog messageLog, final InetAddress sourceAddress, final Instant received) {
        final Optional<BmpRouterResolver.Router> router = this.routerResolver.resolve(messageLog.getLocation(), sourceAddress, message.hasBgpId() ? address(message.getBgpId()) : null);
        if (router.isPresent() && message.getPacketCase() != Transport.Message.PacketCase.INITIATION) {
            final Session session = this.session(messageLog, sourceAddress);
            synchronized (session) {
                session.router = router.get();
                this.sendRouterUp(session, received, sourceAddress);
            }
        }
        return router;
    }

    private Session session(final TelemetryMessageLog messageLog, final InetAddress sourceAddress) {
        return this.sessions.computeIfAbsent(messageLog.getLocation() + "|" + InetAddressUtils.str(sourceAddress), key -> new Session());
    }

    private void sendRouterUp(final Session session, final Instant received, final InetAddress sourceAddress) {
        if (session.upPending && session.router != null) {
            session.upPending = false;
            final EventBuilder event = this.routerEvent(EventConstants.BMP_ROUTER_UP, session.router, received, sourceAddress);
            event.addParam("sysName", session.sysName);
            this.eventForwarder.sendNow(event.getEvent());
        }
    }

    private void routerDown(final Transport.Message message, final TelemetryMessageLog messageLog, final InetAddress sourceAddress, final Instant received, final String reason) {
        final Session session = this.session(messageLog, sourceAddress);
        synchronized (session) {
            this.routerResolver.resolve(messageLog.getLocation(), sourceAddress, message.hasBgpId() ? address(message.getBgpId()) : null)
                    .ifPresent(router -> session.router = router);
            // The end of a session is reported twice when the router announces it: by the router, and
            // by the listener when the connection closes
            final boolean reported = session.known && !session.connected;
            session.known = true;
            session.connected = false;
            session.upPending = false;
            if (!reported && session.router != null) {
                final EventBuilder event = this.routerEvent(EventConstants.BMP_ROUTER_DOWN, session.router, received, sourceAddress);
                event.addParam("reason", reason);
                this.eventForwarder.sendNow(event.getEvent());
            }
        }
    }

    private EventBuilder routerEvent(final String uei, final BmpRouterResolver.Router router, final Instant timestamp, final InetAddress sourceAddress) {
        final EventBuilder event = new EventBuilder(uei, "telemetryd:" + this.adapterConfig.getFullName(), Date.from(timestamp));
        event.setNodeid(router.nodeId);
        event.setInterface(router.address);
        event.addParam("sourceAddress", InetAddressUtils.str(sourceAddress));
        return event;
    }

    private EventBuilder peerEvent(final String uei, final BmpRouterResolver.Router router, final Transport.Peer peer) {
        final Instant timestamp = Instant.ofEpochSecond(peer.getTimestamp().getSeconds(), peer.getTimestamp().getNanos());

        final EventBuilder event = new EventBuilder(uei, "telemetryd:" + this.adapterConfig.getFullName(), Date.from(timestamp));
        event.setNodeid(router.nodeId);
        event.setInterface(router.address);

        // The instance tells apart sessions to the same neighbor in different VRFs
        event.addParam("instance", BmpTelemetryAdapter.instance(peer));
        event.addParam("type", peer.getType().name());
        // Empty for a peer that is in no VRF
        event.addParam("distinguisher", peer.getDistinguisher() == 0 ? "" : BmpAdapterCommon.distinguisher(peer.getDistinguisher()));
        event.addParam("address", InetAddressUtils.str(BmpAdapterCommon.peerAddress(peer)));
        event.addParam("as", Integer.toUnsignedString(peer.getAs()));
        event.addParam("id", InetAddressUtils.str(address(peer.getId())));
        event.addParam("hostname", peer.getHostname());
        return event;
    }

    static String error(final Transport.PeerDownPacket peerDown) {
        switch (peerDown.getReasonCase()) {
            case LOCAL_BGP_NOTIFICATION:
                return "Closed by the router with a notification: " + notification(peerDown.getLocalBgpNotification());
            case LOCAL_NO_NOTIFICATION:
                return "Closed by the router without a notification, state machine event " + peerDown.getLocalNoNotification();
            case REMOTE_BGP_NOTIFICATION:
                return "Closed by the peer with a notification: " + notification(peerDown.getRemoteBgpNotification());
            case REMOTE_NO_NOTIFICATION:
                return "Closed by the peer without a notification";
            case PEER_DECONFIGURED:
                return "The router no longer monitors the peer";
            case LOCAL_SYSTEM_CLOSED:
                return "The routing instance was removed";
            default:
                return "Unknown reason";
        }
    }

    private static String notification(final Transport.PeerDownPacket.Code code) {
        return String.format("%s (%d/%d)", BmpAdapterCommon.Error.from(code.getCode(), code.getSubcode()).getErrorText(), code.getCode(), code.getSubcode());
    }

    static String terminationReason(final int reason) {
        switch (reason) {
            case 0: return "administratively closed";
            case 1: return "unspecified reason";
            case 2: return "out of resources";
            case 3: return "redundant connection";
            case 4: return "permanently administratively closed";
            default: return "unknown reason " + reason;
        }
    }

    public String getMetaDataNodeLookup() {
        return metaDataNodeLookup;
    }

    public void setMetaDataNodeLookup(String metaDataNodeLookup) {
        this.metaDataNodeLookup = metaDataNodeLookup;
        this.routerResolver.setMetaDataNodeLookup(metaDataNodeLookup);
    }
}
