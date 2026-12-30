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
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.threshd.Package;

@Command(scope = "opennms", name = "threshold-package-show", description = "Shows one threshd package and its services")
@Service
public class PackageShow extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "package", description = "The name of the threshd package", required = true)
    @Completion(PackageNameCompleter.class)
    String packageName;

    @Option(name = "-x", aliases = "--xml", description = "Print the package as XML")
    boolean xml;

    @Override
    protected void doExecute() {
        final Package pkg = requirePackage(packageName);
        if (xml) {
            println(JaxbUtils.marshal(pkg));
            return;
        }
        ConfigText.line("Package", pkg.getName());
        ConfigText.line("Filter", pkg.getFilter() == null ? "" : pkg.getFilter().getContent().orElse(""));
        pkg.getSpecifics().forEach(specific -> ConfigText.line("Specific", specific));
        pkg.getIncludeRanges().forEach(range -> ConfigText.line("Include range", range.getBegin() + "-" + range.getEnd()));
        pkg.getExcludeRanges().forEach(range -> ConfigText.line("Exclude range", range.getBegin() + "-" + range.getEnd()));
        pkg.getIncludeUrls().forEach(url -> ConfigText.line("Include URL", url));
        pkg.getOutageCalendars().forEach(calendar -> ConfigText.line("Outage calendar", calendar));
        ConfigText.line("Hash", ShellSupport.hashOf(pkg));
        println("");
        ConfigText.printServices(pkg);
    }
}
