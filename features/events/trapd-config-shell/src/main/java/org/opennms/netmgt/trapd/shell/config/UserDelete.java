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
package org.opennms.netmgt.trapd.shell.config;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.trapd.Snmpv3User;

@Command(scope = "opennms", name = "trapd-snmpv3-user-delete", description = "Removes an SNMPv3 user from the trapd configuration",
        detailedDescription = "After the removal, trapd on the core and on all Minions drops the SNMPv3 traps that use this user.")
@Service
public class UserDelete extends AbstractTrapdConfigCommand {

    @Argument(index = 0, name = "id", description = UserIdCompleter.DESCRIPTION, required = true)
    @Completion(UserIdCompleter.class)
    String id;

    @Override
    protected void doExecute() {
        final Snmpv3User removed = modify(config -> {
            final Snmpv3User user = ShellSupport.requireUser(config, id);
            // Not List.remove(Object): Snmpv3User.equals does not compare the id, so it can remove a
            // different user that has the same content.
            config.getSnmpv3UserCollection().removeIf(candidate -> candidate == user);
            return user;
        });
        println("Removed " + ShellSupport.describe(removed) + ". " + ShellSupport.RELOAD_NOTE);
    }
}
