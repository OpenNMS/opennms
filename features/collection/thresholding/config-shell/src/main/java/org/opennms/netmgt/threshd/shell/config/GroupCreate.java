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
import org.opennms.netmgt.config.threshd.Group;

@Command(scope = "opennms", name = "threshold-group-create", description = "Creates an empty threshold group")
@Service
public class GroupCreate extends AbstractThresholdConfigCommand {

    /** The system property that holds the directory below which the time series files are. */
    static final String RRD_BASE_DIR_PROPERTY = "rrd.base.dir";

    @Argument(index = 0, name = "group", description = "The name of the new threshold group", required = true)
    String groupName;

    @Option(name = "-r", aliases = "--rrd-repository", description = "The directory of the time series files that the "
            + "group reads. The default is the snmp directory below the directory in the system property rrd.base.dir.")
    String rrdRepository;

    @Override
    protected void doExecute() {
        final Group group = new Group();
        group.setName(groupName);
        group.setRrdRepository(rrdRepository != null ? rrdRepository : defaultRrdRepository());
        groupService.createGroup(ORIGIN, group);
        println("Created threshold group '" + group.getName() + "'.");
    }

    private static String defaultRrdRepository() {
        final String base = System.getProperty(RRD_BASE_DIR_PROPERTY);
        if (base == null || base.trim().isEmpty()) {
            throw new IllegalArgumentException("The system property " + RRD_BASE_DIR_PROPERTY
                    + " is not set. Give the directory with --rrd-repository.");
        }
        return (base.endsWith("/") ? base : base + "/") + "snmp/";
    }
}
