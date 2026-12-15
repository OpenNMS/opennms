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

import java.io.IOException;
import java.util.function.Function;

import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.support.CommandException;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.api.SnmpAgentConfigFactory;
import org.opennms.netmgt.config.snmp.SnmpConfig;
import org.opennms.netmgt.dao.api.MonitoringLocationDao;

/**
 * Base class of the commands that read or change the SNMP configuration.
 *
 * <p>A change is: read the stored configuration, change a private copy, check the copy, and replace the
 * stored configuration with the copy. The commands replace the complete configuration because a partial
 * update of the configuration store does not remove a list that became empty, for example the last
 * definition.</p>
 *
 * <p>The lock in this class makes sure that two shell commands do not do these steps at the same time.
 * It cannot stop a change from a different writer between the read and the write; in that case the last
 * write wins. The other writers are the web UI, the REST API, Provisiond when it fits an SNMP profile to
 * an address, the configureSNMP event, and the snmp-fit command with its save option.</p>
 */
public abstract class AbstractSnmpConfigCommand implements Action {

    private static final Object WRITE_LOCK = new Object();

    @Reference
    SnmpAgentConfigFactory snmpAgentConfigFactory;

    @Reference
    MonitoringLocationDao monitoringLocationDao;

    @Override
    public final Object execute() throws Exception {
        // Karaf puts the complete command line into the name of the thread that runs the command, and the
        // log files show the thread name with each message.
        if (hasSecretOptions()) {
            // The name is replaced, not edited: the command line can write a secret with quotes or
            // escape characters, so a search for the value of the option in the name is not reliable.
            final Command command = getClass().getAnnotation(Command.class);
            Thread.currentThread().setName("pipe-" + (command == null ? "opennms:snmp-config" : command.scope() + ":" + command.name())
                    + " (options not shown)");
        }
        try {
            doExecute();
        } catch (final RefusedChangeException e) {
            // A refused change is not a defect: show the reason only, without a stack trace. Each other
            // exception is not caught here, so that a defect keeps its stack trace.
            throw new CommandException(e.getMessage());
        }
        return null;
    }

    protected abstract void doExecute() throws Exception;

    /** Tells if an option of this command has a value that must not go into a log file. */
    protected boolean hasSecretOptions() {
        return false;
    }

    /** Gives a private copy of the stored configuration. The factory returns a shared instance, which must not be changed. */
    protected SnmpConfig read() {
        final SnmpConfig stored = snmpAgentConfigFactory.getSnmpConfig();
        if (stored == null) {
            throw new RefusedChangeException("No SNMP configuration is stored.");
        }
        return ConfigShellSupport.copyOf(stored);
    }

    /**
     * Reads the stored configuration, lets the callback change a copy of it, and stores the copy.
     * The callback returns {@code null} to show that there is nothing to store.
     *
     * @return the value that the callback returned
     */
    protected <T> T modify(final Function<SnmpConfig, T> change) {
        synchronized (WRITE_LOCK) {
            final SnmpConfig config = read();
            final T result = change.apply(config);
            if (result != null) {
                store(config);
            }
            return result;
        }
    }

    /** Checks the configuration and replaces the stored configuration with it. */
    protected void store(final SnmpConfig config) {
        ConfigShellSupport.check(config);
        synchronized (WRITE_LOCK) {
            try {
                snmpAgentConfigFactory.setAndSaveConfig(config);
            } catch (final ValidationException e) {
                throw new RefusedChangeException("The configuration was refused: " + ConfigShellSupport.reasonOf(e));
            } catch (final IOException e) {
                throw new RefusedChangeException("The configuration was not stored: " + ConfigShellSupport.reasonOf(e));
            }
        }
    }

    /**
     * Gives the location in the form that a definition stores: {@code null} for the default location.
     * A location that is not the default location must exist.
     */
    protected String requireLocation(final String location) {
        final String normal = ConfigShellSupport.normalLocation(location);
        if (normal != null && monitoringLocationDao.get(normal) == null) {
            throw new RefusedChangeException("The location '" + normal + "' does not exist.");
        }
        return normal;
    }

    protected static void println(final String line) {
        System.out.println(line);
    }
}
