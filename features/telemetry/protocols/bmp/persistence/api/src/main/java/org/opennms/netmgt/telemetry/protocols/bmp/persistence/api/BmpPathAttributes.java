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
package org.opennms.netmgt.telemetry.protocols.bmp.persistence.api;

import java.net.InetAddress;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The attributes shared by the routes of one UPDATE. Stored once per distinct set, identified by a hash of its content.
 */
public final class BmpPathAttributes {
    public final UUID hash;
    public final String origin;
    public final String asPath;
    public final List<Long> asPathAsns;
    public final int asPathLength;
    public final Long originAs;
    public final InetAddress nextHop;
    public final Long med;
    public final Long localPref;
    public final String aggregator;
    public final String communities;
    public final String extCommunities;
    public final String largeCommunities;
    public final String clusterList;
    public final InetAddress originatorId;
    public final boolean atomicAggregate;

    public BmpPathAttributes(final UUID hash, final String origin, final String asPath, final List<Long> asPathAsns,
                             final int asPathLength, final Long originAs, final InetAddress nextHop, final Long med,
                             final Long localPref, final String aggregator, final String communities,
                             final String extCommunities, final String largeCommunities, final String clusterList,
                             final InetAddress originatorId, final boolean atomicAggregate) {
        this.hash = Objects.requireNonNull(hash);
        this.origin = origin;
        this.asPath = asPath;
        this.asPathAsns = Objects.requireNonNull(asPathAsns);
        this.asPathLength = asPathLength;
        this.originAs = originAs;
        this.nextHop = nextHop;
        this.med = med;
        this.localPref = localPref;
        this.aggregator = aggregator;
        this.communities = communities;
        this.extCommunities = extCommunities;
        this.largeCommunities = largeCommunities;
        this.clusterList = clusterList;
        this.originatorId = originatorId;
        this.atomicAggregate = atomicAggregate;
    }
}
