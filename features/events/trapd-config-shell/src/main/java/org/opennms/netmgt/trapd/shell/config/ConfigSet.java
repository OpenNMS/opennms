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

import java.util.List;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;

@Command(scope = "opennms", name = "trapd-config-set", description = "Changes trap listener settings",
        detailedDescription = "Changes only the settings for which an option is given. All other settings and the "
                + "SNMPv3 users stay as they are. These settings apply to the trap listener of the core. "
                + "A Minion reads its listener settings from its own configuration.")
@Service
public class ConfigSet extends AbstractTrapdConfigCommand {

    @Option(name = "-a", aliases = "--address", description = "The IP address of this server that the listener binds to. '*' binds to all interfaces.")
    String address;

    @Option(name = "-p", aliases = "--port", description = "The UDP port that the listener binds to, 1 to 65535")
    Integer port;

    @Option(name = "--new-suspect-on-trap", description = "true or false: send a newSuspect event for a trap from an unknown address")
    String newSuspectOnTrap;

    @Option(name = "--include-raw-message", description = "true or false: attach the raw trap to the event")
    String includeRawMessage;

    @Option(name = "--use-address-from-varbind", description = "true or false: take the agent address from the snmpTrapAddress varbind")
    String useAddressFromVarbind;

    @Option(name = "--threads", description = "The number of threads that process traps. 0 uses the number of processors.")
    Integer threads;

    @Option(name = "--queue-size", description = "The maximum number of traps that wait to be processed, 1 or more")
    Integer queueSize;

    @Option(name = "--batch-size", description = "The maximum number of traps in one batch, 1 or more")
    Integer batchSize;

    @Option(name = "--batch-interval", description = "The maximum time in milliseconds before a batch that is not full is sent")
    Integer batchInterval;

    @Override
    protected void doExecute() {
        if (address == null && port == null && newSuspectOnTrap == null && includeRawMessage == null
                && useAddressFromVarbind == null && threads == null && queueSize == null && batchSize == null
                && batchInterval == null) {
            throw new RefusedChangeException("Give at least one option. Use --help to see the options.");
        }
        if (address != null) {
            // Before the lock, so that a refused address does not read the stored configuration.
            address = ShellSupport.requireListenAddress(address);
        }
        final List<String> changes = modify(config -> {
            final TrapdConfiguration before = ShellSupport.copyOf(config);
            apply(config);
            final List<String> found = ShellSupport.settingChanges(before, config);
            return found.isEmpty() ? null : found;
        });
        if (changes == null) {
            println("The settings already have these values. Nothing was stored.");
            return;
        }
        changes.forEach(AbstractTrapdConfigCommand::println);
        println("Stored the trapd configuration. " + ShellSupport.RELOAD_NOTE);
    }

    private void apply(final TrapdConfiguration config) {
        if (address != null) {
            config.setSnmpTrapAddress(address);
        }
        if (port != null) {
            config.setSnmpTrapPort(port);
        }
        if (newSuspectOnTrap != null) {
            config.setNewSuspectOnTrap(ShellSupport.parseBoolean(newSuspectOnTrap, "--new-suspect-on-trap"));
        }
        if (includeRawMessage != null) {
            config.setIncludeRawMessage(ShellSupport.parseBoolean(includeRawMessage, "--include-raw-message"));
        }
        if (useAddressFromVarbind != null) {
            config.setUseAddressFromVarbind(ShellSupport.parseBoolean(useAddressFromVarbind, "--use-address-from-varbind"));
        }
        if (threads != null) {
            config.setThreads(threads);
        }
        if (queueSize != null) {
            config.setQueueSize(queueSize);
        }
        if (batchSize != null) {
            config.setBatchSize(batchSize);
        }
        if (batchInterval != null) {
            config.setBatchInterval(batchInterval);
        }
    }
}
