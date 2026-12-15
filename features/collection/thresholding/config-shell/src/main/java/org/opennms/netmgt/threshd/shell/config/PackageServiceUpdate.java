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

import java.util.List;
import java.util.stream.Collectors;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;

@Command(scope = "opennms", name = "threshold-package-service-update", description = "Changes a service of a threshd package",
        detailedDescription = "Only the fields for which an option is given are changed.")
@Service
public class PackageServiceUpdate extends AbstractPackageServiceWriteCommand {

    @Option(name = "-n", aliases = "--name", description = "The new name of the service")
    String newName;

    @Option(name = "--remove-parameter", description = "The key of a parameter to remove. Can be given more than once.",
            multiValued = true)
    List<String> removeParameters;

    @Override
    protected void doExecute() {
        final boolean removes = removeParameters != null && !removeParameters.isEmpty();
        if (newName == null && !removes && !hasFieldOption()) {
            throw new IllegalArgumentException("Nothing to change. Give one field option or more.");
        }
        packageService.modifyPackage(ORIGIN, packageName, ShellSupport.unchangedTest(ifMatch), pkg -> {
            final org.opennms.netmgt.config.threshd.Service service = requireService(pkg, serviceName);
            if (newName != null && !newName.equals(serviceName)) {
                requireNoService(pkg, newName);
                service.setName(newName);
            }
            if (removes) {
                service.setParameters(service.getParameters().stream()
                        .filter(parameter -> !removeParameters.contains(parameter.getKey()))
                        .collect(Collectors.toList()));
            }
            applyTo(service);
        });
        println("Updated service '" + (newName != null ? newName : serviceName) + "' of threshd package '" + packageName + "'.");
    }
}
