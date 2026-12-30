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

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.threshd.Package;

@Command(scope = "opennms", name = "threshold-package-create", description = "Creates a threshd package without services",
        detailedDescription = "The option --filter is necessary. Add services with the threshold-package-service-add command.")
@Service
public class PackageCreate extends AbstractPackageWriteCommand {

    @Argument(index = 0, name = "package", description = "The name of the new threshd package", required = true)
    String packageName;

    @Override
    protected void doExecute() {
        if (filter == null) {
            throw new IllegalArgumentException("The option --filter is necessary.");
        }
        final Package pkg = new Package();
        pkg.setName(packageName);
        applyTo(pkg);
        packageService.createPackage(ORIGIN, pkg);
        println("Created threshd package '" + pkg.getName() + "'.");
    }
}
