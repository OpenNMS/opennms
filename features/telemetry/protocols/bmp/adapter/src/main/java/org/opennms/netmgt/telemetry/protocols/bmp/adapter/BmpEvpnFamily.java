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
import java.util.Map;

import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.google.protobuf.ByteString;

/**
 * EVPN routes, see RFC 7432 and RFC 9136. Stored as the family "evpn".
 */
class BmpEvpnFamily implements BmpAddressFamily {
    static final String FAMILY = "evpn";

    // VXLAN, NVGRE, VXLAN GPE and Geneve: the tunnels that carry a virtual network identifier
    private static final java.util.Set<String> VNI_TUNNEL_TYPES = new java.util.HashSet<>(java.util.Arrays.asList("8", "9", "12", "19"));

    private static final String[] TYPES = {null, "ethernet-ad", "mac-ip", "inclusive-multicast", "ethernet-segment", "ip-prefix"};

    @Override
    public void announced(final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli reach, final Transport.RouteMonitoringPacket update, final Entries entries) {
        if (reach.getEvpnAdvertisedCount() == 0) {
            return;
        }
        final String encapsulation = encapsulation(update);
        for (final Transport.RouteMonitoringPacket.EvpnRoute route : reach.getEvpnAdvertisedList()) {
            entries.announced(FAMILY, route.getKey().toByteArray(), route.getPathId(), data(route, encapsulation));
        }
    }

    @Override
    public void withdrawn(final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolUnreachableNrli unreach, final Entries entries) {
        for (final Transport.RouteMonitoringPacket.EvpnRoute route : unreach.getEvpnWithdrawnList()) {
            entries.withdrawn(FAMILY, route.getKey().toByteArray(), route.getPathId());
        }
    }

    /** The tunnel type of the encapsulation extended community, see RFC 9012: 8 is VXLAN. */
    private static String encapsulation(final Transport.RouteMonitoringPacket update) {
        for (final Transport.RouteMonitoringPacket.PathAttribute attribute : update.getAttributesList()) {
            if (attribute.hasExtendedCommunities()) {
                for (final Transport.RouteMonitoringPacket.PathAttribute.ExtendedCommunity community : attribute.getExtendedCommunities().getExtendedCommunitiesList()) {
                    if ("encap".equals(community.getType())) {
                        return community.getValue();
                    }
                }
            }
        }
        return null;
    }

    static Map<String, Object> data(final Transport.RouteMonitoringPacket.EvpnRoute route, final String encapsulation) {
        final int type = route.getRouteType();
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", type);
        data.put("typeName", type > 0 && type < TYPES.length ? TYPES[type] : null);
        if (type <= 0 || type >= TYPES.length) {
            return data;
        }
        data.put("rd", BmpAdapterCommon.distinguisher(route.getDistinguisher()));
        data.put("esi", esi(route.getEsi()));
        if (type != 4) {
            data.put("ethernetTag", Integer.toUnsignedLong(route.getEthernetTag()));
        }
        if (!route.getMac().isEmpty()) {
            data.put("mac", hex(route.getMac(), ":"));
        }
        if (route.hasAddress()) {
            switch (type) {
                case 2:
                    data.put("ip", addressAsStr(route.getAddress()));
                    break;
                case 5:
                    data.put("prefix", addressAsStr(route.getAddress()) + "/" + route.getLength());
                    break;
                default:
                    data.put("originator", addressAsStr(route.getAddress()));
                    break;
            }
        }
        if (route.hasGateway()) {
            data.put("gateway", addressAsStr(route.getGateway()));
        }

        // The label fields hold a virtual network identifier for the tunnels that have one, and an
        // MPLS label in their upper 20 bits otherwise
        final boolean vni = encapsulation != null && VNI_TUNNEL_TYPES.contains(encapsulation);
        data.put("encapsulation", encapsulation(encapsulation));
        for (int i = 0; i < route.getLabelsCount() && i < 2; i++) {
            final int label = route.getLabels(i);
            // The second label of a MAC route and the label of a prefix route are those of the IP VRF
            final boolean l3 = i == 1 || type == 5;
            data.put(vni ? (l3 ? "l3vni" : "vni") : (l3 ? "l3label" : "label"), vni ? label : label >>> 4);
        }
        return data;
    }

    private static String encapsulation(final String tunnelType) {
        if (tunnelType == null) {
            return null;
        }
        switch (tunnelType) {
            case "8": return "vxlan";
            case "9": return "nvgre";
            case "10": return "mpls";
            case "11": return "mpls-gre";
            case "12": return "vxlan-gpe";
            case "19": return "geneve";
            default: return tunnelType;
        }
    }

    /** The segment a multihomed host is attached through, or null if it is attached to one router only. */
    private static String esi(final ByteString esi) {
        for (int i = 0; i < esi.size(); i++) {
            if (esi.byteAt(i) != 0) {
                return hex(esi, ":");
            }
        }
        return null;
    }

    static String hex(final ByteString bytes, final String separator) {
        final StringBuilder hex = new StringBuilder();
        for (int i = 0; i < bytes.size(); i++) {
            if (i > 0) {
                hex.append(separator);
            }
            hex.append(String.format("%02x", bytes.byteAt(i) & 0xff));
        }
        return hex.toString();
    }
}
