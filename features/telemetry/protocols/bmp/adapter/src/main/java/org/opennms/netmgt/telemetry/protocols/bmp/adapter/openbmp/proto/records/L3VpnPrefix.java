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
package org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.records;

import java.util.Arrays;

import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.Type;

/**
 * A route of a VPN address family: a unicast prefix qualified by its route distinguisher.
 */
public class L3VpnPrefix extends UnicastPrefix {
    public String vpnRd;
    public Integer vpnRdType;

    public L3VpnPrefix() {
        super(Type.L3VPN);
    }

    @Override
    protected String[] fields() {
        // The fields of a unicast prefix, with the route distinguisher and its type ahead of the
        // large community list, which was appended to both record types later
        final String[] unicast = super.fields();
        final String[] fields = Arrays.copyOf(unicast, unicast.length + 2);
        fields[unicast.length - 1] = this.vpnRd;
        fields[unicast.length] = nullSafeStr(this.vpnRdType);
        fields[unicast.length + 1] = unicast[unicast.length - 1];
        return fields;
    }
}
