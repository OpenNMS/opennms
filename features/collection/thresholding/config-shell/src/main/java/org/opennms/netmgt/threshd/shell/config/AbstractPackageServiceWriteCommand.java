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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.ServiceStatus;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigException.Reason;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;

/**
 * The arguments and options that set the fields of a service of a threshd package. The add command and the
 * update command have the same options: the update command changes only those given.
 */
public abstract class AbstractPackageServiceWriteCommand extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "package", description = "The name of the threshd package", required = true)
    @Completion(PackageNameCompleter.class)
    String packageName;

    @Argument(index = 1, name = "service", description = "The name of the service, for example SNMP", required = true)
    String serviceName;

    @Option(name = "-i", aliases = "--interval", description = "The time between two threshold checks, in milliseconds")
    Long interval;

    @Option(name = "-s", aliases = "--status", description = "on to check thresholds for the service, off to skip it")
    String status;

    @Option(name = "--user-defined", description = "true or false. The web UI uses this to mark a service that an operator added.")
    String userDefined;

    @Option(name = "-g", aliases = "--group", description = "The threshold group that the service uses. "
            + "The same as --parameter thresholding-group=<group>.")
    @Completion(GroupNameCompleter.class)
    String group;

    @Option(name = "-p", aliases = "--parameter", description = "A parameter in the form key=value. Can be given more "
            + "than once. A parameter with the same key is replaced.", multiValued = true)
    List<String> parameters;

    @Option(name = "--if-match", description = "Make the change only when the stored package has this hash. "
            + "The threshold-package-list and threshold-package-show commands print the hash.")
    String ifMatch;

    /** Sets the fields for which an option was given. */
    protected void applyTo(final Service service) {
        if (interval != null) {
            service.setInterval(interval);
        }
        if (status != null) {
            service.setStatus(parseStatus(status));
        }
        if (userDefined != null) {
            service.setUserDefined(ShellSupport.parseBoolean(userDefined, "--user-defined"));
        }
        if (parameters != null) {
            for (final String text : parameters) {
                final Map.Entry<String, String> entry = ShellSupport.keyValue(text, "--parameter");
                setParameter(service, entry.getKey(), entry.getValue());
            }
        }
        if (group != null) {
            setParameter(service, ThresholdGroupService.THRESHOLDING_GROUP_PARAMETER, group);
        }
    }

    protected boolean hasFieldOption() {
        return interval != null || status != null || userDefined != null || group != null
                || (parameters != null && !parameters.isEmpty());
    }

    protected static Service findService(final Package pkg, final String name) {
        return pkg.getServices().stream().filter(service -> name.equals(service.getName())).findFirst().orElse(null);
    }

    protected static Service requireService(final Package pkg, final String name) {
        final Service service = findService(pkg, name);
        if (service == null) {
            throw new ThresholdConfigException(Reason.NOT_FOUND, "Threshd package '" + pkg.getName()
                    + "' has no service '" + name + "'.");
        }
        return service;
    }

    protected static void requireNoService(final Package pkg, final String name) {
        if (findService(pkg, name) != null) {
            throw new ThresholdConfigException(Reason.CONFLICT, "Threshd package '" + pkg.getName()
                    + "' already has a service '" + name + "'.");
        }
    }

    private static void setParameter(final Service service, final String key, final String value) {
        final List<Parameter> parameters = new ArrayList<>();
        boolean replaced = false;
        for (final Parameter existing : service.getParameters()) {
            if (key.equals(existing.getKey())) {
                if (!replaced) {
                    parameters.add(parameter(key, value));
                    replaced = true;
                }
            } else {
                parameters.add(existing);
            }
        }
        if (!replaced) {
            parameters.add(parameter(key, value));
        }
        service.setParameters(parameters);
    }

    private static Parameter parameter(final String key, final String value) {
        final Parameter parameter = new Parameter();
        parameter.setKey(key);
        parameter.setValue(value);
        return parameter;
    }

    private static ServiceStatus parseStatus(final String text) {
        for (final ServiceStatus status : ServiceStatus.values()) {
            if (status.name().equalsIgnoreCase(text.trim())) {
                return status;
            }
        }
        throw new IllegalArgumentException("The value of --status must be on or off, but was '" + text + "'.");
    }
}
