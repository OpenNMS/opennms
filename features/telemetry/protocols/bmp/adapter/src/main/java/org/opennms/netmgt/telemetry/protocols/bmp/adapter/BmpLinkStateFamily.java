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

import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.addressAsStr;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.google.common.base.Strings;
import com.google.protobuf.ByteString;

/**
 * The nodes, links and prefixes of link-state databases, see RFC 9552. Stored as the families
 * "ls-node", "ls-link" and "ls-prefix".
 */
class BmpLinkStateFamily implements BmpAddressFamily {
    static final String NODE = "ls-node";
    static final String LINK = "ls-link";
    static final String PREFIX = "ls-prefix";

    private static final String[] PROTOCOLS = {null, "isis-l1", "isis-l2", "ospfv2", "direct", "static", "ospfv3", "bgp"};

    private static String family(final int type) {
        switch (type) {
            case 1: return NODE;
            case 2: return LINK;
            case 3:
            case 4: return PREFIX;
            default: return "ls-" + type;
        }
    }

    @Override
    public void announced(final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli reach, final Transport.RouteMonitoringPacket update, final Entries entries) {
        if (reach.getLinkStateAdvertisedCount() == 0) {
            return;
        }
        Transport.RouteMonitoringPacket.PathAttribute.LinkState attributes = Transport.RouteMonitoringPacket.PathAttribute.LinkState.getDefaultInstance();
        for (final Transport.RouteMonitoringPacket.PathAttribute attribute : update.getAttributesList()) {
            if (attribute.hasLinkState()) {
                attributes = attribute.getLinkState();
            }
        }
        for (final Transport.RouteMonitoringPacket.LinkStateNlri nlri : reach.getLinkStateAdvertisedList()) {
            entries.announced(family(nlri.getType()), nlri.getKey().toByteArray(), nlri.getPathId(), data(nlri, attributes));
        }
    }

    @Override
    public void withdrawn(final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolUnreachableNrli unreach, final Entries entries) {
        for (final Transport.RouteMonitoringPacket.LinkStateNlri nlri : unreach.getLinkStateWithdrawnList()) {
            entries.withdrawn(family(nlri.getType()), nlri.getKey().toByteArray(), nlri.getPathId());
        }
    }

    static Map<String, Object> data(final Transport.RouteMonitoringPacket.LinkStateNlri nlri, final Transport.RouteMonitoringPacket.PathAttribute.LinkState attributes) {
        final int protocol = nlri.getProtocol();
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("protocol", protocol > 0 && protocol < PROTOCOLS.length ? PROTOCOLS[protocol] : Integer.toString(protocol));
        data.put("identifier", Long.toUnsignedString(nlri.getIdentifier()));
        if (nlri.getDistinguisher() != 0) {
            data.put("rd", BmpAdapterCommon.distinguisher(nlri.getDistinguisher()));
        }
        if (nlri.hasMultiTopologyId()) {
            data.put("multiTopologyId", nlri.getMultiTopologyId());
        }

        switch (nlri.getType()) {
            case 1:
                node(data, "", nlri.getLocalNode());
                data.put("name", Strings.emptyToNull(attributes.getNodeName()));
                data.put("routerId", attributes.hasLocalRouterId() ? addressAsStr(attributes.getLocalRouterId()) : null);
                data.put("routerIdV6", attributes.hasLocalRouterIdV6() ? addressAsStr(attributes.getLocalRouterIdV6()) : null);
                if (!attributes.getIsisAreaId().isEmpty()) {
                    data.put("isisAreaId", BmpEvpnFamily.hex(attributes.getIsisAreaId(), "."));
                }
                if (attributes.hasNodeFlags()) {
                    data.put("flags", attributes.getNodeFlags());
                }
                if (attributes.hasSrgbBase()) {
                    data.put("srgbBase", Integer.toUnsignedLong(attributes.getSrgbBase()));
                    data.put("srgbRange", Integer.toUnsignedLong(attributes.getSrgbRange()));
                }
                break;

            case 2:
                node(data, "local", nlri.getLocalNode());
                node(data, "remote", nlri.getRemoteNode());
                data.put("interfaceAddress", nlri.hasInterfaceAddress() ? addressAsStr(nlri.getInterfaceAddress()) : null);
                data.put("neighborAddress", nlri.hasNeighborAddress() ? addressAsStr(nlri.getNeighborAddress()) : null);
                data.put("interfaceAddressV6", nlri.hasInterfaceAddressV6() ? addressAsStr(nlri.getInterfaceAddressV6()) : null);
                data.put("neighborAddressV6", nlri.hasNeighborAddressV6() ? addressAsStr(nlri.getNeighborAddressV6()) : null);
                if (nlri.hasLocalLinkId()) {
                    data.put("localLinkId", Integer.toUnsignedLong(nlri.getLocalLinkId()));
                    data.put("remoteLinkId", Integer.toUnsignedLong(nlri.getRemoteLinkId()));
                }
                data.put("name", Strings.emptyToNull(attributes.getLinkName()));
                data.put("localRouterId", attributes.hasLocalRouterId() ? addressAsStr(attributes.getLocalRouterId()) : null);
                data.put("remoteRouterId", attributes.hasRemoteRouterId() ? addressAsStr(attributes.getRemoteRouterId()) : null);
                if (attributes.hasIgpMetric()) {
                    data.put("igpMetric", Integer.toUnsignedLong(attributes.getIgpMetric()));
                }
                if (attributes.hasTeMetric()) {
                    data.put("teMetric", Integer.toUnsignedLong(attributes.getTeMetric()));
                }
                // Sent in bytes per second, kept in bits per second as interface speeds are
                if (attributes.hasMaxLinkBandwidth()) {
                    data.put("maxBandwidth", (long) (attributes.getMaxLinkBandwidth() * 8d));
                }
                if (attributes.hasMaxReservableBandwidth()) {
                    data.put("maxReservableBandwidth", (long) (attributes.getMaxReservableBandwidth() * 8d));
                }
                if (attributes.hasAdminGroup()) {
                    data.put("adminGroup", String.format("0x%08x", attributes.getAdminGroup()));
                }
                data.put("srlg", list(attributes.getSrlgList()));
                data.put("adjacencySids", list(attributes.getAdjacencySidList()));
                break;

            case 3:
            case 4:
                node(data, "", nlri.getLocalNode());
                if (nlri.hasPrefix()) {
                    data.put("prefix", addressAsStr(nlri.getPrefix()) + "/" + nlri.getLength());
                }
                if (nlri.hasOspfRouteType()) {
                    data.put("ospfRouteType", nlri.getOspfRouteType());
                }
                if (attributes.hasPrefixMetric()) {
                    data.put("metric", Integer.toUnsignedLong(attributes.getPrefixMetric()));
                }
                if (attributes.hasIgpFlags()) {
                    data.put("flags", attributes.getIgpFlags());
                }
                data.put("prefixSids", list(attributes.getPrefixSidList()));
                data.put("routeTags", list(attributes.getRouteTagList()));
                break;

            default:
                break;
        }
        return data;
    }

    private static void node(final Map<String, Object> data, final String prefix, final Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor node) {
        if (node.hasAsn()) {
            data.put(name(prefix, "asn"), Integer.toUnsignedLong(node.getAsn()));
        }
        if (node.hasBgpLsId()) {
            data.put(name(prefix, "bgpLsId"), Integer.toUnsignedLong(node.getBgpLsId()));
        }
        if (node.hasOspfAreaId()) {
            data.put(name(prefix, "ospfAreaId"), InetAddressUtils.toIpAddrString(com.google.common.primitives.Ints.toByteArray(node.getOspfAreaId())));
        }
        if (!node.getIgpRouterId().isEmpty()) {
            data.put(name(prefix, "igpRouterId"), igpRouterId(node.getIgpRouterId()));
        }
    }

    private static String name(final String prefix, final String field) {
        return prefix.isEmpty() ? field : prefix + Character.toUpperCase(field.charAt(0)) + field.substring(1);
    }

    /**
     * As the protocols write it: an IS-IS system identifier in three groups, with the pseudonode
     * number after it if there is one, and an OSPF router identifier as an address, followed by
     * the address of the designated router for the pseudonode of a network.
     */
    static String igpRouterId(final ByteString id) {
        final byte[] bytes = id.toByteArray();
        switch (bytes.length) {
            case 4:
                return InetAddressUtils.toIpAddrString(bytes);
            case 8:
                return InetAddressUtils.toIpAddrString(java.util.Arrays.copyOfRange(bytes, 0, 4)) + ":" + InetAddressUtils.toIpAddrString(java.util.Arrays.copyOfRange(bytes, 4, 8));
            case 6:
            case 7: {
                final String system = String.format("%02x%02x.%02x%02x.%02x%02x", bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5]);
                return bytes.length == 6 ? system : system + String.format(".%02x", bytes[6]);
            }
            default:
                return BmpEvpnFamily.hex(id, "");
        }
    }

    private static String list(final List<Integer> values) {
        return values.isEmpty() ? null : values.stream().map(Integer::toUnsignedString).collect(Collectors.joining(" "));
    }
}
