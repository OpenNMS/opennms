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
package org.opennms.netmgt.config.trapd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TrapdConfigRulesTest {

    private static TrapdConfiguration config() {
        final TrapdConfiguration config = new TrapdConfiguration();
        config.setSnmpTrapPort(10162);
        config.setNewSuspectOnTrap(false);
        return config;
    }

    private static Snmpv3User user(final Integer level, final String authProtocol, final String authPassphrase,
            final String privacyProtocol, final String privacyPassphrase) {
        final Snmpv3User user = new Snmpv3User();
        user.setSecurityName("trapUser");
        user.setSecurityLevel(level);
        user.setAuthProtocol(authProtocol);
        user.setAuthPassphrase(authPassphrase);
        user.setPrivacyProtocol(privacyProtocol);
        user.setPrivacyPassphrase(privacyPassphrase);
        return user;
    }

    @Test
    public void acceptsTheDefaults() {
        assertNull(TrapdConfigRules.validate(config()));
    }

    @Test
    public void checksTheSettings() {
        TrapdConfiguration config = new TrapdConfiguration();
        assertEquals("snmpTrapPort is required and must be between 1 and 65535.", TrapdConfigRules.validate(config));
        config = config();
        config.setSnmpTrapPort(65536);
        assertEquals("snmpTrapPort is required and must be between 1 and 65535.", TrapdConfigRules.validate(config));
        config = config();
        config.setThreads(-1);
        assertEquals("threads must be non-negative.", TrapdConfigRules.validate(config));
        config = config();
        config.setQueueSize(0);
        assertEquals("queueSize must be greater than 0.", TrapdConfigRules.validate(config));
        config = config();
        config.setBatchSize(0);
        assertEquals("batchSize must be greater than 0.", TrapdConfigRules.validate(config));
        config = config();
        config.setBatchInterval(-1);
        assertEquals("batchInterval must be non-negative.", TrapdConfigRules.validate(config));
    }

    @Test
    public void acceptsCorrectUsers() {
        assertNull(TrapdConfigRules.validateUser(user(null, null, null, null, null)));
        assertNull(TrapdConfigRules.validateUser(user(1, null, null, null, null)));
        assertNull(TrapdConfigRules.validateUser(user(2, "SHA-256", "auth-secret", null, null)));
        assertNull(TrapdConfigRules.validateUser(user(3, "MD5", "auth-secret", "AES256", "${scv:trapd:priv}")));
        assertNull("The masked text is not checked", TrapdConfigRules.validateUser(user(3, "SHA", "******", "AES", "******")));
    }

    @Test
    public void checksTheUsers() {
        assertEquals("entry must not be null.", TrapdConfigRules.validateUser(null));
        final Snmpv3User unnamed = user(1, null, null, null, null);
        unnamed.setSecurityName(" ");
        assertEquals("securityName is required.", TrapdConfigRules.validateUser(unnamed));
        assertEquals("securityLevel must be between 1 and 3.", TrapdConfigRules.validateUser(user(4, null, null, null, null)));
        assertEquals("Unsupported authProtocol.", TrapdConfigRules.validateUser(user(2, "sha", "auth-secret", null, null)));
        assertEquals("Unsupported privacyProtocol.", TrapdConfigRules.validateUser(user(3, "SHA", "auth-secret", "3DES", "priv-secret")));
        assertEquals("authProtocol and authPassphrase must be provided together.", TrapdConfigRules.validateUser(user(2, "SHA", null, null, null)));
        assertEquals("privacyProtocol and privacyPassphrase must be provided together.",
                TrapdConfigRules.validateUser(user(3, "SHA", "auth-secret", null, "priv-secret")));
        assertEquals("authPassphrase must not begin with '*'.", TrapdConfigRules.validateUser(user(2, "SHA", "*short", null, null)));
        assertEquals("privacyPassphrase must not begin with '*'.", TrapdConfigRules.validateUser(user(3, "SHA", "auth-secret", "AES", "*******")));
        assertEquals("authPassphrase must be at least 8 bytes.", TrapdConfigRules.validateUser(user(2, "SHA", "short", null, null)));
        assertEquals("privacyPassphrase must be at least 8 bytes.", TrapdConfigRules.validateUser(user(3, "SHA", "auth-secret", "AES", "short")));
        assertEquals("securityLevel 1 does not allow auth or privacy credentials.", TrapdConfigRules.validateUser(user(1, "SHA", "auth-secret", null, null)));
        assertEquals("securityLevel 2 requires auth credentials and does not allow privacy credentials.",
                TrapdConfigRules.validateUser(user(2, null, null, null, null)));
        assertEquals("securityLevel 3 requires both auth and privacy credentials.", TrapdConfigRules.validateUser(user(3, "SHA", "auth-secret", null, null)));
    }

    @Test
    public void reportsTheIndexAndDuplicateIds() {
        final TrapdConfiguration config = config();
        final Snmpv3User first = user(1, null, null, null, null);
        first.setId("id-1");
        final Snmpv3User second = user(4, null, null, null, null);
        config.addSnmpv3User(first);
        config.addSnmpv3User(second);
        assertEquals("Invalid SNMPv3 user at index 1: securityLevel must be between 1 and 3.", TrapdConfigRules.validate(config));

        second.setSecurityLevel(1);
        assertNull("Users without an id are new and can be many", TrapdConfigRules.validate(config));
        second.setId("id-1");
        assertEquals("Duplicate SNMPv3 user id 'id-1' at index 1; each SNMPv3 user id must be unique.", TrapdConfigRules.validate(config));
    }

    @Test
    public void derivesTheLevelFromTheCredentials() {
        assertEquals(1, TrapdConfigRules.securityLevelFor(user(null, null, null, null, null)));
        assertEquals(2, TrapdConfigRules.securityLevelFor(user(null, "SHA", "auth-secret", null, null)));
        assertEquals(3, TrapdConfigRules.securityLevelFor(user(null, "SHA", "auth-secret", "AES", "priv-secret")));
    }
}
