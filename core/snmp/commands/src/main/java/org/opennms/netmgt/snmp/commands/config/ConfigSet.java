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
package org.opennms.netmgt.snmp.commands.config;

import java.util.List;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-set", description = "Changes the default values of the SNMP configuration",
        detailedDescription = "Changes only the attributes that are given as options. Use --unset to remove an attribute, so that "
                + "OpenNMS uses its built-in default for it." + AbstractAttributeCommand.SECRET_HELP)
@Service
public class ConfigSet extends AbstractAttributeCommand {

    @Option(name = "-u", aliases = "--unset", multiValued = true, description = "The name of an attribute to remove, for example "
            + "read-community. Give the option again for each attribute.")
    @Completion(AttributeNameCompleter.class)
    List<String> unset;

    @Override
    protected void doExecute() throws Exception {
        if (givenAttributes().isEmpty() && (unset == null || unset.isEmpty())) {
            throw new RefusedChangeException("Give one option or more to change. See snmp-config-set --help.");
        }
        askForPassphrases(read(), null);
        final SnmpConfig before = read();
        final List<String> changes = modify(config -> {
            applyAttributes(config, unset);
            final List<String> result = ConfigShellSupport.changes(before, config);
            return result.isEmpty() ? null : result;
        });
        if (changes == null) {
            println("The default values already have the values that were given. Nothing was stored.");
            return;
        }
        changes.forEach(AbstractSnmpConfigCommand::println);
        println("Stored the default values. " + ConfigShellSupport.RELOAD_NOTE);
    }
}
