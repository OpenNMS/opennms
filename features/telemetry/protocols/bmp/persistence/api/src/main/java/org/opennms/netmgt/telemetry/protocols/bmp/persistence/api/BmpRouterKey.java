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
import java.util.Objects;

/**
 * Identifies a monitored router by where its BMP session comes from. Addresses are only unique within a location.
 */
public final class BmpRouterKey {
    public final String location;
    public final InetAddress sourceAddress;

    public BmpRouterKey(final String location, final InetAddress sourceAddress) {
        this.location = Objects.requireNonNull(location);
        this.sourceAddress = Objects.requireNonNull(sourceAddress);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) return true;
        if (!(o instanceof BmpRouterKey)) return false;
        final BmpRouterKey that = (BmpRouterKey) o;
        return this.location.equals(that.location) && this.sourceAddress.equals(that.sourceAddress);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.location, this.sourceAddress);
    }

    @Override
    public String toString() {
        return this.location + "/" + this.sourceAddress.getHostAddress();
    }
}
