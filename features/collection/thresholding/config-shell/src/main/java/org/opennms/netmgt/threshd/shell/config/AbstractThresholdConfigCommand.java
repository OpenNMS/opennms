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

import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.support.CommandException;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;

/**
 * The base of the commands that read and change the threshold configuration.
 *
 * <p>The commands do not touch the configuration themselves. They use the same services as the REST API, so
 * the same rules apply to a change from the shell and to a change from the web UI.</p>
 */
public abstract class AbstractThresholdConfigCommand implements Action {

    /** The origin that the services record for a change made with these commands. */
    static final String ORIGIN = "Karaf shell";

    @Reference
    ThresholdGroupService groupService;

    @Reference
    ThreshdPackageService packageService;

    @Override
    public final Object execute() throws Exception {
        try {
            doExecute();
        } catch (final ThresholdConfigException | IllegalArgumentException e) {
            // A refused change is not a defect: show the reason only, without a stack trace.
            throw new CommandException(e.getMessage());
        }
        return null;
    }

    protected abstract void doExecute() throws Exception;

    protected ThresholdGroupInfo requireGroup(final String groupName) {
        return groupService.getGroup(groupName).orElseThrow(() -> new ThresholdConfigException(Reason.NOT_FOUND,
                "Threshold group '" + groupName + "' does not exist."));
    }

    protected Package requirePackage(final String packageName) {
        return packageService.getPackage(packageName).orElseThrow(() -> new ThresholdConfigException(Reason.NOT_FOUND,
                "Threshd package '" + packageName + "' does not exist."));
    }

    protected static void println(final String line) {
        System.out.println(line);
    }
}
