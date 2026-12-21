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
package org.opennms.netmgt.telemetry.protocols.openconfig.adapter;

import com.codahale.metrics.MetricRegistry;
import com.google.common.base.Strings;
import com.google.common.collect.Iterables;
import com.google.protobuf.InvalidProtocolBufferException;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.features.openconfig.proto.jti.Telemetry;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionAgentFactory;
import org.opennms.netmgt.collection.api.CollectionSet;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.collection.AbstractScriptedCollectionAdapter;
import org.opennms.netmgt.telemetry.protocols.collection.CollectionSetWithAgent;
import org.opennms.netmgt.telemetry.protocols.collection.ScriptedCollectionSetBuilder;
import org.springframework.transaction.support.TransactionOperations;

import javax.script.ScriptException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class OpenConfigAdapter extends AbstractScriptedCollectionAdapter {

    private final String DEFAULT_MODE = "gnmi";
    private final String JTI_MODE = "jti";

    /** Agent protocol in gNMI mode, published as {@code agent_protocol} on Kafka. */
    public static final String GNMI_AGENT_PROTOCOL = "GNMI";

    /** Agent protocol in JTI mode, published as {@code agent_protocol} on Kafka. */
    public static final String JTI_AGENT_PROTOCOL = "JTI";

    private CollectionAgentFactory collectionAgentFactory;

    private InterfaceToNodeCache interfaceToNodeCache;

    private NodeDao nodeDao;

    private TransactionOperations transactionTemplate;

    private String mode;

    /** Targets already reported as unmatched, so a device sending every few seconds logs one WARN. */
    private final Set<String> unmatchedTargets = ConcurrentHashMap.newKeySet();

    public OpenConfigAdapter(AdapterDefinition adapterConfig, MetricRegistry metricRegistry) {
        super(adapterConfig, metricRegistry);
    }

    @Override
    public Stream<CollectionSetWithAgent> handleCollectionMessage(TelemetryMessageLogEntry message, TelemetryMessageLog messageLog) {

        try {
            // Default mode is gnmi
            if (JTI_MODE.equalsIgnoreCase(mode)) {
                Telemetry.OpenConfigData openConfigData = Telemetry.OpenConfigData.parseFrom(message.getByteArray());
                String systemId = openConfigData.getSystemId();
                CollectionAgent agent = getCollectionAgent(messageLog, systemId, false);
                return buildCollectionSet(agent, messageLog, openConfigData, openConfigData.getTimestamp());
            } else {
                Gnmi.SubscribeResponse subscribeResponse = Gnmi.SubscribeResponse.parseFrom(message.getByteArray());
                Gnmi.Notification notification = subscribeResponse.getUpdate();
                // gNMI timestamps are nanoseconds since the epoch
                long timeStamp = TimeUnit.NANOSECONDS.toMillis(notification.getTimestamp());
                // Devices that dial out share the source address of their NAT gateway, so the prefix target is matched first
                CollectionAgent agent = getCollectionAgent(messageLog, notification.getPrefix().getTarget(), true);
                return buildCollectionSet(agent, messageLog, subscribeResponse, timeStamp);

            }
        } catch (InvalidProtocolBufferException e) {
            LOG.warn("Invalid packet: ", e);
            return Stream.empty();
        }

    }

    public void setCollectionAgentFactory(CollectionAgentFactory collectionAgentFactory) {
        this.collectionAgentFactory = collectionAgentFactory;
    }

    public void setInterfaceToNodeCache(InterfaceToNodeCache interfaceToNodeCache) {
        this.interfaceToNodeCache = interfaceToNodeCache;
    }

    public void setNodeDao(NodeDao nodeDao) {
        this.nodeDao = nodeDao;
    }

    public void setTransactionTemplate(TransactionOperations transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public String getAgentProtocol() {
        // Same rule as handleCollectionMessage: JTI only when configured, gNMI otherwise.
        return JTI_MODE.equalsIgnoreCase(mode) ? JTI_AGENT_PROTOCOL : GNMI_AGENT_PROTOCOL;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }


    private CollectionAgent getCollectionAgent(TelemetryMessageLog messageLog, String systemId, boolean targetFirst) {
        final boolean hasSystemId = !Strings.isNullOrEmpty(systemId);
        CollectionAgent agent = null;
        if (targetFirst && hasSystemId) {
            agent = findAgentByTarget(systemId, messageLog.getLocation());
        }
        if (agent == null) {
            agent = findAgentBySourceAddress(messageLog);
            if (targetFirst && hasSystemId) {
                warnUnmatchedTarget(systemId, messageLog, agent);
            }
        } else if (targetFirst) {
            unmatchedTargets.remove(messageLog.getLocation() + "/" + systemId);
        }
        if (agent == null && !targetFirst && hasSystemId) {
            // We were unable to build the agent from source address,
            // try finding a node with a matching label
            agent = transactionTemplate.execute(status ->
                    createAgent(Iterables.getFirst(nodeDao.findByLabel(systemId), null)));
        }
        return agent;
    }

    private CollectionAgent findAgentBySourceAddress(TelemetryMessageLog messageLog) {
        try {
            // Match source address to the interface.
            final InetAddress inetAddress = InetAddress.getByName(messageLog.getSourceAddress());
            final Optional<Integer> nodeId = interfaceToNodeCache.getFirstNodeId(messageLog.getLocation(), inetAddress);
            if (nodeId.isPresent()) {
                // NOTE: This will throw a IllegalArgumentException if the
                // nodeId/inetAddress pair does not exist in the database
                return collectionAgentFactory.createCollectionAgent(Integer.toString(nodeId.get()), inetAddress);
            }
        } catch (UnknownHostException e) {
            LOG.debug("Could not convert resolve from source address: {}", messageLog.getSourceAddress());
        }
        return null;
    }

    /** Matches the target to a node label, then to a foreign ID, at the location of the listener. */
    private CollectionAgent findAgentByTarget(String target, String location) {
        return transactionTemplate.execute(status -> {
            OnmsNode node = Iterables.getFirst(nodeDao.findByLabelForLocation(target, location), null);
            if (node == null) {
                node = Iterables.getFirst(nodeDao.findByForeignIdForLocation(target, location), null);
            }
            return createAgent(node);
        });
    }

    private void warnUnmatchedTarget(String target, TelemetryMessageLog messageLog, CollectionAgent fallback) {
        final String location = messageLog.getLocation();
        if (!unmatchedTargets.add(location + "/" + target)) {
            return;
        }
        if (fallback != null) {
            LOG.warn("No node at location {} with an IP interface has label or foreign ID '{}'. Storing its data on node {}, which owns the source address {}.",
                    location, target, fallback.getNodeId(), messageLog.getSourceAddress());
        } else {
            LOG.warn("No node at location {} with an IP interface has label or foreign ID '{}', and no node owns the source address {}. Dropping its data.",
                    location, target, messageLog.getSourceAddress());
        }
    }

    /** Uses the SNMP primary interface, else a managed one, so nodes without SNMP still match. */
    private CollectionAgent createAgent(OnmsNode node) {
        if (node == null) {
            return null;
        }
        OnmsIpInterface ipInterface = node.getPrimaryInterface();
        if (ipInterface == null) {
            ipInterface = node.getIpInterfaces().stream()
                    .filter(Objects::nonNull)
                    .min(Comparator.comparing(OnmsIpInterface::isManaged).reversed()
                            .thenComparing(OnmsIpInterface::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .orElse(null);
        }
        return ipInterface != null ? collectionAgentFactory.createCollectionAgent(ipInterface) : null;
    }

    private Stream<CollectionSetWithAgent> buildCollectionSet(CollectionAgent collectionAgent, TelemetryMessageLog messageLog,
                                                              Object response, long timeStamp) {
        if (collectionAgent == null) {
            LOG.debug("No node found for source address {} at location {}, dropping the message",
                    messageLog.getSourceAddress(), messageLog.getLocation());
            return Stream.empty();
        }
        final ScriptedCollectionSetBuilder builder = getCollectionBuilder();
        if (builder == null) {
            LOG.error("Error compiling script '{}'. See logs for details.", this.getScript());
            return Stream.empty();
        }
        try {
            final CollectionSet collectionSet = builder.build(collectionAgent, response, timeStamp);
            return Stream.of(new CollectionSetWithAgent(collectionAgent, collectionSet));
        } catch (final ScriptException e) {
            LOG.warn("Error while running script: {}: {}", getScript(), e);
            return Stream.empty();
        }
    }
}
