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
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;

@Command(scope = "opennms", name = "threshold-package-delete", description = "Deletes a threshd package")
@Service
public class PackageDelete extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "package", description = "The name of the threshd package", required = true)
    @Completion(PackageNameCompleter.class)
    String packageName;

    @Option(name = "--if-match", description = ShellSupport.IF_MATCH_DESCRIPTION)
    String ifMatch;

    @Override
    protected void doExecute() {
        packageService.deletePackage(ORIGIN, packageName, ShellSupport.unchangedTest(ifMatch));
        println("Deleted threshd package '" + packageName + "'.");
    }
}
