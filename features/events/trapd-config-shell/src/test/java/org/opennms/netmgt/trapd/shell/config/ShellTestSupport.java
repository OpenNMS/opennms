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

import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.apache.karaf.shell.support.CommandException;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.config.exception.ValidationException;
import org.opennms.netmgt.config.trapd.Snmpv3User;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;
import org.opennms.netmgt.dao.api.TrapdConfigDao;

/**
 * Runs the commands against a DAO that keeps the configuration in memory.
 *
 * <p>The start configuration listens on port 10162 and has the users {@code alpha} (id {@code aaaa-1},
 * SHA and AES, level 3) and {@code beta} (id {@code aabb-2}, no credentials, level 1).</p>
 */
class ShellTestSupport {

    static final String ALPHA_ID = "aaaa-1";
    static final String BETA_ID = "aabb-2";

    /** Has the behavior of the real DAO that the commands rely on: a shared instance, and ids for new users. */
    static class FakeTrapdConfigDao implements TrapdConfigDao {
        private TrapdConfiguration config;
        private int replaceCount;
        private int nextId = 1;
        String refusal;

        FakeTrapdConfigDao(final TrapdConfiguration config) {
            this.config = config;
        }

        @Override
        public TrapdConfiguration getConfig() {
            return config;
        }

        @Override
        public void updateConfig(final TrapdConfiguration config) {
            throw new UnsupportedOperationException("The commands must use replaceConfig");
        }

        @Override
        public void replaceConfig(final TrapdConfiguration replacement) {
            for (final Snmpv3User user : replacement.getSnmpv3UserCollection()) {
                if (user.getId() == null || user.getId().trim().isEmpty()) {
                    user.setId("new-" + nextId++);
                }
            }
            if (refusal != null) {
                throw new ValidationException(refusal);
            }
            // An XML round trip, not the copy helper of the commands: a field that the helper loses
            // must not also be lost here.
            config = JaxbUtils.unmarshal(TrapdConfiguration.class, JaxbUtils.marshal(replacement));
            replaceCount++;
        }
    }

    final FakeTrapdConfigDao dao;

    ShellTestSupport() {
        final TrapdConfiguration config = new TrapdConfiguration();
        config.setSnmpTrapAddress("*");
        config.setSnmpTrapPort(10162);
        config.setNewSuspectOnTrap(false);
        config.addSnmpv3User(user(ALPHA_ID, "alpha", 3, "SHA", "alpha-auth-secret", "AES", "alpha-priv-secret"));
        config.addSnmpv3User(user(BETA_ID, "beta", 1, null, null, null, null));
        dao = new FakeTrapdConfigDao(config);
    }

    /** Runs the command and gives what it printed. */
    String run(final AbstractTrapdConfigCommand command) throws Exception {
        command.trapdConfigDao = dao;
        final PrintStream original = System.out;
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            command.execute();
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    /** Runs a command that must be refused and gives the reason. */
    String refused(final AbstractTrapdConfigCommand command) throws Exception {
        final int before = dao.replaceCount;
        try {
            run(command);
        } catch (final CommandException e) {
            if (dao.replaceCount != before) {
                fail("A refused command must not store the configuration");
            }
            return e.getMessage();
        }
        fail("Expected the command to be refused");
        return null;
    }

    int replaces() {
        return dao.replaceCount;
    }

    TrapdConfiguration stored() {
        return dao.getConfig();
    }

    Snmpv3User storedUser(final String id) {
        return dao.getConfig().getSnmpv3UserById(id);
    }

    static Snmpv3User user(final String id, final String name, final Integer level, final String authProtocol,
            final String authPassphrase, final String privacyProtocol, final String privacyPassphrase) {
        final Snmpv3User user = new Snmpv3User();
        user.setId(id);
        user.setSecurityName(name);
        user.setSecurityLevel(level);
        user.setAuthProtocol(authProtocol);
        user.setAuthPassphrase(authPassphrase);
        user.setPrivacyProtocol(privacyProtocol);
        user.setPrivacyPassphrase(privacyPassphrase);
        return user;
    }
}
