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
package org.opennms.netmgt.graph.provider.vmware;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.opennms.netmgt.dao.api.IpInterfaceDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.api.SessionUtils;
import org.opennms.netmgt.graph.api.ImmutableGraph;
import org.opennms.netmgt.graph.api.VertexRef;
import org.opennms.netmgt.graph.api.focus.Focus;
import org.opennms.netmgt.graph.api.focus.FocusStrategy;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.graph.api.info.DefaultGraphInfo;
import org.opennms.netmgt.graph.api.info.GraphInfo;
import org.opennms.netmgt.graph.api.service.GraphProvider;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the VMware infrastructure graph (datacenters, host systems, virtual
 * machines, networks and datastores) from the {@code VMware} metadata that
 * VMware provisioning stores on host system and virtual machine nodes.
 *
 * <p>Registered as a bare {@link GraphProvider}, so it is served at
 * {@code /api/v2/graphs/vmware/vmware}. Namespace, ids and properties match
 * what the topology map bridge used to produce. An entity id repeated within
 * one node's {@code topologyInfo} keeps its first entry.</p>
 */
public class VmwareGraphProvider implements GraphProvider {

    public static final String NAMESPACE = "vmware";

    static final String METADATA_CONTEXT = "VMware";
    static final String METADATA_MANAGEMENT_SERVER = "managementServer";
    static final String METADATA_MANAGED_ENTITY_TYPE = "managedEntityType";
    static final String METADATA_MANAGED_OBJECT_ID = "managedObjectId";
    static final String METADATA_TOPOLOGY_INFO = "topologyInfo";
    static final String METADATA_STATE = "state";

    interface Icons {
        String DATACENTER = "vmware.DATACENTER_ICON";
        String DATASTORE = "vmware.DATASTORE_ICON";
        String NETWORK = "vmware.NETWORK_ICON";
        String VIRTUAL_MACHINE_UNKNOWN = "vmware.VIRTUALMACHINE_ICON_UNKNOWN";
        String VIRTUAL_MACHINE_ON = "vmware.VIRTUALMACHINE_ICON_ON";
        String VIRTUAL_MACHINE_OFF = "vmware.VIRTUALMACHINE_ICON_OFF";
        String VIRTUAL_MACHINE_SUSPENDED = "vmware.VIRTUALMACHINE_ICON_SUSPENDED";
        String HOSTSYSTEM_UNKNOWN = "vmware.HOSTSYSTEM_ICON_UNKNOWN";
        String HOSTSYSTEM_ON = "vmware.HOSTSYSTEM_ICON_ON";
        String HOSTSYSTEM_OFF = "vmware.HOSTSYSTEM_ICON_OFF";
        String HOSTSYSTEM_STANDBY = "vmware.HOSTSYSTEM_ICON_STANDBY";
    }

    private static final Logger LOG = LoggerFactory.getLogger(VmwareGraphProvider.class);

    private static final String LABEL = "VMware Topology Provider";
    private static final String DESCRIPTION =
            "The VMware Topology Provider displays the infrastructure information gathered by the VMware Provisioning process.";
    private static final String SPLIT_REGEXP = " *, *";

    /** An entry of the {@code topologyInfo} metadata: {@code <type>-<n>/<url-encoded name>}. */
    private static final class ParsedEntity {
        final String id;
        final String type;
        final String name;

        ParsedEntity(final String value) {
            final String[] parts = value.split("/");
            id = parts[0];
            type = id.split("-")[0];
            name = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "unknown";
        }
    }

    private static final class VertexData {
        final String id;
        final String label;
        final String iconKey;
        String ipAddress;
        Integer nodeId;

        VertexData(final String id, final String label, final String iconKey) {
            this.id = id;
            this.label = label;
            this.iconKey = iconKey;
        }
    }

    /** Collects one load. A vertex id seen again keeps its first label and icon. */
    private static final class Collector {
        final Map<String, VertexData> vertices = new LinkedHashMap<>();
        final Map<String, String[]> edges = new LinkedHashMap<>();

        VertexData vertex(final String id, final String label, final String iconKey) {
            return vertices.computeIfAbsent(id, key -> new VertexData(key, label, iconKey));
        }

        void connect(final String edgeId, final VertexData source, final VertexData target) {
            edges.put(edgeId, new String[] { source.id, target.id });
        }
    }

    private final NodeDao nodeDao;
    private final IpInterfaceDao ipInterfaceDao;
    private final SessionUtils sessionUtils;

    public VmwareGraphProvider(final NodeDao nodeDao, final IpInterfaceDao ipInterfaceDao, final SessionUtils sessionUtils) {
        this.nodeDao = Objects.requireNonNull(nodeDao);
        this.ipInterfaceDao = Objects.requireNonNull(ipInterfaceDao);
        this.sessionUtils = Objects.requireNonNull(sessionUtils);
    }

    @Override
    public ImmutableGraph<?, ?> loadGraph() {
        // Node metadata is a lazy association, so read it inside one transaction.
        return sessionUtils.withReadOnlyTransaction(() -> {
            final Collector collector = new Collector();
            // Host systems first: a virtual machine links to its host's vertex.
            getEntities("HostSystem").forEach(node -> addHostSystem(collector, node));
            getEntities("VirtualMachine").forEach(node -> addVirtualMachine(collector, node));
            return build(collector);
        });
    }

    @Override
    public GraphInfo getGraphInfo() {
        final DefaultGraphInfo graphInfo = new DefaultGraphInfo(NAMESPACE);
        graphInfo.setLabel(LABEL);
        graphInfo.setDescription(DESCRIPTION);
        return graphInfo;
    }

    private GenericGraph build(final Collector collector) {
        final GenericGraph.GenericGraphBuilder builder = GenericGraph.builder()
                .graphInfo(getGraphInfo())
                .id(NAMESPACE)
                .property(GenericProperties.Enrichment.RESOLVE_NODES, true)
                .property(GenericProperties.Enrichment.DEFAULT_STATUS, true);
        final List<VertexRef> focus = new ArrayList<>();
        for (final VertexData vertex : collector.vertices.values()) {
            // The builder drops null values, so entities without a node carry no nodeID or address.
            builder.addVertex(GenericVertex.builder()
                    .id(vertex.id)
                    .label(vertex.label)
                    .namespace(NAMESPACE)
                    .property(GenericProperties.NODE_ID, vertex.nodeId)
                    .property("iconKey", vertex.iconKey)
                    .property("ipAddress", vertex.ipAddress)
                    .property("tooltipText", vertex.label)
                    .build());
            if (Icons.DATACENTER.equals(vertex.iconKey)) {
                focus.add(new VertexRef(NAMESPACE, vertex.id));
            }
        }
        for (final Map.Entry<String, String[]> edge : collector.edges.entrySet()) {
            builder.addEdge(GenericEdge.builder()
                    .id(edge.getKey())
                    // Edges have no label of their own; this is the one they have always been served with.
                    .label(NAMESPACE + ":" + edge.getKey())
                    .namespace(NAMESPACE)
                    .source(new VertexRef(NAMESPACE, edge.getValue()[0]))
                    .target(new VertexRef(NAMESPACE, edge.getValue()[1]))
                    .build());
        }
        builder.focus(new Focus(FocusStrategy.SELECTION, focus));
        return builder.build();
    }

    private List<OnmsNode> getEntities(final String entityType) {
        final List<OnmsNode> entities = nodeDao.findNodeWithMetaData(METADATA_CONTEXT, METADATA_MANAGED_ENTITY_TYPE, entityType);
        if (entities.isEmpty()) {
            LOG.info("No entities of type '{}' with defined VMware metadata fields found!", entityType);
        }
        return entities;
    }

    private void addHostSystem(final Collector collector, final OnmsNode hostSystem) {
        final String managementServer = getMetaData(hostSystem, METADATA_MANAGEMENT_SERVER);
        final String managedObjectId = getMetaData(hostSystem, METADATA_MANAGED_OBJECT_ID);
        final String hostSystemId = managementServer + "/" + managedObjectId;

        final VertexData hostSystemVertex = collector.vertex(hostSystemId, hostSystem.getLabel(),
                hostSystemIcon(getMetaData(hostSystem, METADATA_STATE)));
        hostSystemVertex.ipAddress = getPrimaryInterface(hostSystem);
        hostSystemVertex.nodeId = hostSystem.getId();

        final Map<String, ParsedEntity> entities = parseTopologyInfo(hostSystem);

        final String datacenterName = entities.values().stream()
                .filter(e -> "datacenter".equals(e.type))
                .findFirst()
                .map(e -> e.name + " (" + managementServer + ")")
                .orElse("Datacenter (" + managementServer + ")");
        final VertexData datacenterVertex = collector.vertex(managementServer, datacenterName, Icons.DATACENTER);
        if (!hostSystemVertex.id.equals(datacenterVertex.id)) {
            collector.connect(datacenterName + "/" + hostSystemId, hostSystemVertex, datacenterVertex);
        }

        for (final ParsedEntity entity : entities.values()) {
            final String iconKey;
            if ("network".equals(entity.type)) {
                iconKey = Icons.NETWORK;
            } else if ("datastore".equals(entity.type)) {
                iconKey = Icons.DATASTORE;
            } else {
                continue;
            }
            final VertexData vertex = collector.vertex(managementServer + "/" + entity.id, entity.name, iconKey);
            collector.connect(hostSystemId + "->" + entity.id, hostSystemVertex, vertex);
        }
    }

    private void addVirtualMachine(final Collector collector, final OnmsNode virtualMachine) {
        final String managementServer = getMetaData(virtualMachine, METADATA_MANAGEMENT_SERVER);
        final String managedObjectId = getMetaData(virtualMachine, METADATA_MANAGED_OBJECT_ID);
        final String virtualMachineId = managementServer + "/" + managedObjectId;

        final String hostSystemId = managementServer + "/" + parseTopologyInfo(virtualMachine).values().stream()
                .filter(e -> "host".equals(e.type))
                .findFirst()
                .map(e -> e.id)
                .orElse(null);

        final VertexData virtualMachineVertex = collector.vertex(virtualMachineId, virtualMachine.getLabel(),
                virtualMachineIcon(getMetaData(virtualMachine, METADATA_STATE)));
        virtualMachineVertex.ipAddress = getPrimaryInterface(virtualMachine);
        virtualMachineVertex.nodeId = virtualMachine.getId();

        final VertexData hostSystemVertex = collector.vertices.get(hostSystemId);
        if (hostSystemVertex == null) {
            LOG.warn("Cannot find associated vertex for host system {} of virtual machine {}", hostSystemId, virtualMachineId);
            return;
        }
        collector.connect(virtualMachineId + "->" + hostSystemId, virtualMachineVertex, hostSystemVertex);
    }

    private String getPrimaryInterface(final OnmsNode node) {
        final OnmsIpInterface ipInterface = ipInterfaceDao.findPrimaryInterfaceByNodeId(node.getId());
        return ipInterface != null ? ipInterface.getIpHostName() : "unknown";
    }

    private static Map<String, ParsedEntity> parseTopologyInfo(final OnmsNode node) {
        final Map<String, ParsedEntity> entities = new LinkedHashMap<>();
        for (final String value : getMetaData(node, METADATA_TOPOLOGY_INFO).split(SPLIT_REGEXP)) {
            final String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                final ParsedEntity entity = new ParsedEntity(trimmed);
                entities.putIfAbsent(entity.id, entity);
            }
        }
        return entities;
    }

    private static String getMetaData(final OnmsNode node, final String key) {
        return node.findMetaDataForContextAndKey(METADATA_CONTEXT, key)
                .map(metaData -> metaData.getValue().trim())
                .orElse("");
    }

    private static String hostSystemIcon(final String powerState) {
        if ("poweredOn".equals(powerState)) {
            return Icons.HOSTSYSTEM_ON;
        } else if ("poweredOff".equals(powerState)) {
            return Icons.HOSTSYSTEM_OFF;
        } else if ("standBy".equals(powerState)) {
            return Icons.HOSTSYSTEM_STANDBY;
        }
        return Icons.HOSTSYSTEM_UNKNOWN;
    }

    private static String virtualMachineIcon(final String powerState) {
        if ("poweredOn".equals(powerState)) {
            return Icons.VIRTUAL_MACHINE_ON;
        } else if ("poweredOff".equals(powerState)) {
            return Icons.VIRTUAL_MACHINE_OFF;
        } else if ("suspended".equals(powerState)) {
            return Icons.VIRTUAL_MACHINE_SUSPENDED;
        }
        return Icons.VIRTUAL_MACHINE_UNKNOWN;
    }
}
