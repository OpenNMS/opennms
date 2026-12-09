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
package org.opennms.netmgt.threshd.shell.config;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Service;

@Command(scope = "opennms", name = "threshold-package-service-add", description = "Adds a service to a threshd package",
        detailedDescription = "The option --interval is necessary. Give --group to bind the service to a threshold group.")
@Service
public class PackageServiceAdd extends AbstractPackageServiceWriteCommand {

    @Override
    protected void doExecute() {
        if (interval == null) {
            throw new IllegalArgumentException("The option --interval is necessary.");
        }
        final org.opennms.netmgt.config.threshd.Service service = new org.opennms.netmgt.config.threshd.Service();
        service.setName(serviceName);
        applyTo(service);

        packageService.modifyPackage(ORIGIN, packageName, ShellSupport.unchangedTest(ifMatch), pkg -> {
            requireNoService(pkg, service.getName());
            pkg.addService(service);
        });
        println("Added service '" + service.getName() + "' to threshd package '" + packageName + "'.");
    }
}
