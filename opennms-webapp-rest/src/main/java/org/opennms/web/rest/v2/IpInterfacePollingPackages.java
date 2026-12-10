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
package org.opennms.web.rest.v2;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.opennms.netmgt.config.PollerConfig;
import org.opennms.netmgt.config.poller.Package;
import org.opennms.web.rest.v2.model.IpInterfacePollingPackageDto;

/**
 * The poller packages that include an IP interface, each with the interface's services it polls: what
 * the legacy {@code element/interface.jsp} listed as "Polling Package" rows.
 */
final class IpInterfacePollingPackages {

    // Case-insensitive, then case-sensitive so names differing only in case keep a stable order. The JSP
    // sorted case-sensitively, so its order differed for mixed-case names.
    private static final Comparator<String> BY_NAME = String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    private IpInterfacePollingPackages() {
    }

    /**
     * The packages come from Pollerd's package-to-address map ({@link PollerConfig#getAllPackageMatches}),
     * read as it stands: unlike {@code element/interface.jsp}, nothing rebuilds it, which would flush the
     * filter cache and run every package's filter.
     *
     * @param ipAddress the interface's address, as {@code InetAddressUtils.str} formats it
     * @param serviceNames names of the interface's monitored services
     * @return the matching packages sorted by name, each with its polled services sorted by name; a
     *     package name the config no longer defines is left out
     */
    static List<IpInterfacePollingPackageDto> compute(final PollerConfig config, final String ipAddress,
            final Collection<String> serviceNames) {
        return config.getAllPackageMatches(ipAddress).stream()
                .sorted(BY_NAME)
                .map(config::getPackage)
                .filter(Objects::nonNull)
                .map(pkg -> new IpInterfacePollingPackageDto(pkg.getName(), servicesIn(config, pkg, serviceNames)))
                .toList();
    }

    private static List<String> servicesIn(final PollerConfig config, final Package pkg, final Collection<String> serviceNames) {
        return serviceNames.stream()
                .filter(svc -> config.isServiceInPackageAndEnabled(svc, pkg))
                .sorted(BY_NAME)
                .toList();
    }
}
