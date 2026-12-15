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
package org.opennms.web.rest.v2.model;

import java.util.ArrayList;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One entry of the body of {@code GET /nodes/{nodeCriteria}/ipinterfaces/{ipAddress}/pollingPackages}.
 */
@Schema(name = "IpInterfacePollingPackage", description = "A poller package whose filter and ranges include the "
        + "interface's address, with the interface's monitored services that the package polls.")
public class IpInterfacePollingPackageDto {

    @Schema(description = "Name of the poller package.", example = "example1")
    private String name;

    @Schema(description = "The interface's monitored services that are defined and enabled in this package, sorted "
            + "by name. Empty when the package matches the address but polls none of its services.",
            example = "[\"HTTP\", \"ICMP\"]")
    private List<String> services = new ArrayList<>();

    public IpInterfacePollingPackageDto() {
    }

    public IpInterfacePollingPackageDto(final String name, final List<String> services) {
        this.name = name;
        this.services = services;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public List<String> getServices() {
        return services;
    }

    public void setServices(final List<String> services) {
        this.services = services;
    }
}
