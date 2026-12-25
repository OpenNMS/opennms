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

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

/**
 * Turns the routes of an address family that is not made of prefixes into entries to store.
 *
 * To support another address family: have the parser decode it into the transport message, write
 * an implementation of this for it and add it to {@link #ALL}. The store, the REST API and the
 * web UI take entries of any family.
 */
interface BmpAddressFamily {

    /** Receives the entries of an UPDATE. */
    interface Entries {
        /**
         * @param family the name the entries are stored and queried by
         * @param key    what identifies the entry within its family, the same in its withdrawal
         * @param data   the fields of the entry by name: strings, numbers or booleans
         */
        void announced(String family, byte[] key, long pathId, Map<String, Object> data);

        void withdrawn(String family, byte[] key, long pathId);
    }

    List<BmpAddressFamily> ALL = Arrays.asList(new BmpEvpnFamily(), new BmpLinkStateFamily());

    /**
     * @param update the whole UPDATE, for what the entries take from its other attributes
     */
    void announced(Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli reach, Transport.RouteMonitoringPacket update, Entries entries);

    void withdrawn(Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolUnreachableNrli unreach, Entries entries);
}
