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

import java.util.function.Function;

import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.support.CommandException;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfigRules;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;
import org.opennms.netmgt.dao.api.TrapdConfigDao;

/**
 * Base class of the commands that read or change the trapd configuration.
 *
 * <p>The DAO has no partial update and no write lock. A change is thus: read the stored configuration,
 * change a private copy, apply the rules, and replace the stored configuration. The lock in this class
 * makes sure that two shell commands do not do these steps at the same time. It cannot stop a change
 * from the web UI or the REST API between the read and the write; in that case the last write wins,
 * as it does for two REST clients.</p>
 */
public abstract class AbstractTrapdConfigCommand implements Action {

    private static final Object WRITE_LOCK = new Object();

    @Reference
    TrapdConfigDao trapdConfigDao;

    @Override
    public final Object execute() throws Exception {
        // Karaf puts the complete command line into the name of the thread that runs the command, and the
        // log files show the thread name with each message.
        if (hasSecretOptions()) {
            // The name is replaced, not edited: the command line can write a passphrase with quotes or
            // escape characters, so a search for the value of the option in the name is not reliable.
            final Command command = getClass().getAnnotation(Command.class);
            Thread.currentThread().setName("pipe-" + (command == null ? "opennms:trapd" : command.scope() + ":" + command.name())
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

    /** Gives a private copy of the stored configuration. The DAO returns its shared instance, which must not be changed. */
    protected TrapdConfiguration read() {
        final TrapdConfiguration stored = trapdConfigDao.getConfig();
        if (stored == null) {
            throw new RefusedChangeException("No trapd configuration is stored.");
        }
        return ShellSupport.copyOf(stored);
    }

    /**
     * Reads the stored configuration, lets the callback change a copy of it, and stores the copy.
     * The callback returns {@code null} to show that there is nothing to store.
     *
     * @return the value that the callback returned
     */
    protected <T> T modify(final Function<TrapdConfiguration, T> change) {
        synchronized (WRITE_LOCK) {
            final TrapdConfiguration config = read();
            final T result = change.apply(config);
            if (result != null) {
                store(config);
            }
            return result;
        }
    }

    /** Applies the rules and replaces the stored configuration. The DAO then sends the reload event to trapd. */
    protected void store(final TrapdConfiguration config) {
        check(config);
        synchronized (WRITE_LOCK) {
            try {
                trapdConfigDao.replaceConfig(config);
            } catch (final ValidationException e) {
                throw new RefusedChangeException("The configuration was refused: " + ShellSupport.reasonOf(e));
            }
        }
    }

    protected static void check(final TrapdConfiguration config) {
        // The users are checked one at a time and before the other rules. The message of the shared rules
        // gives the index of the user, which the shell does not show: the operator identifies a user by
        // its id and its security name.
        int position = 1;
        for (final Snmpv3User user : config.getSnmpv3UserCollection()) {
            String userMessage = TrapdConfigRules.validateUser(user);
            // The REST API replaces this text with the stored passphrase. The shell has no such step, so
            // the text would be stored as the passphrase.
            if (userMessage == null && (TrapdConfigRules.MASKED_PASSPHRASE.equals(user.getAuthPassphrase())
                    || TrapdConfigRules.MASKED_PASSPHRASE.equals(user.getPrivacyPassphrase()))) {
                userMessage = "the passphrase '" + TrapdConfigRules.MASKED_PASSPHRASE
                        + "' is the text that hides a stored passphrase. Give the real passphrase.";
            }
            if (userMessage != null) {
                throw new RefusedChangeException(ShellSupport.invalidUser(user, position, userMessage));
            }
            position++;
        }
        final String message = TrapdConfigRules.validate(config);
        if (message != null) {
            throw new RefusedChangeException(message);
        }
    }

    protected static void println(final String line) {
        System.out.println(line);
    }
}
