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

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.features.scv.utils.ScvUtils;
import org.opennms.netmgt.config.trapd.TrapdConfiguration;
import org.opennms.netmgt.dao.api.TrapdConfigDao;

public class SettingsCommandsTest {

    private final ShellTestSupport support = new ShellTestSupport();

    @Test
    public void showPrintsSettingsAndHidesPassphrases() throws Exception {
        support.stored().getSnmpv3UserById(ShellTestSupport.BETA_ID).setAuthPassphrase("${scv:trapd:auth}");
        final String out = support.run(new ConfigShow());
        assertThat(out, containsString("snmp-trap-port:"));
        assertThat(out, containsString("10162"));
        assertThat(out, containsString("alpha"));
        assertThat(out, containsString("******"));
        assertThat(out, not(containsString("alpha-auth-secret")));
        assertThat(out, not(containsString("alpha-priv-secret")));
        assertThat("An SCV expression is not a secret", out, containsString("${scv:trapd:auth}"));
        assertEquals(0, support.replaces());
    }

    @Test
    public void setChangesOnlyTheGivenSettings() throws Exception {
        final TrapdConfiguration shared = support.stored();
        final ConfigSet command = new ConfigSet();
        command.port = 162;
        command.newSuspectOnTrap = "TRUE";
        final String out = support.run(command);

        assertThat(out, containsString("snmp-trap-port: 10162 -> 162"));
        assertThat(out, containsString("new-suspect-on-trap: false -> true"));
        assertEquals(1, support.replaces());
        assertEquals(162, support.stored().getSnmpTrapPort());
        assertTrue(support.stored().getNewSuspectOnTrap());
        assertEquals("*", support.stored().getSnmpTrapAddress());
        assertEquals(10000, support.stored().getQueueSize());
        assertEquals("The users must stay", 2, support.stored().getSnmpv3UserCount());
        assertEquals("alpha-auth-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getAuthPassphrase());
        assertNotSame(shared, support.stored());
        assertEquals("The shared instance of the DAO must not be changed", 10162, shared.getSnmpTrapPort());
    }

    @Test
    public void aRefusalOfTheConfigurationManagerIsReported() throws Exception {
        support.dao.refusal = "queue-size is not permitted";
        final ConfigSet command = new ConfigSet();
        command.port = 162;
        assertEquals("The configuration was refused: queue-size is not permitted", support.refused(command));
    }

    @Test
    public void onlyAnExpressionThatTheRestApiAcceptsIsShown() {
        assertEquals("${scv:trapd:auth}", ShellSupport.hidden("${scv:trapd:auth}"));
        assertEquals("${scv:trapd:auth|fallback}", ShellSupport.hidden("${scv:trapd:auth|fallback}"));
        assertEquals("******", ShellSupport.hidden("${scv:my secret phrase}"));
        assertEquals("******", ShellSupport.hidden("${scv:a:b:c}"));
        assertEquals("******", ShellSupport.hidden("plain-secret"));
        assertEquals("", ShellSupport.hidden(null));
    }

    @Test
    public void setStoresNothingWhenTheValuesAreEqual() throws Exception {
        final ConfigSet command = new ConfigSet();
        command.port = 10162;
        assertThat(support.run(command), containsString("Nothing was stored"));
        assertEquals(0, support.replaces());
    }

    @Test
    public void setAcceptsOnlyAnIpLiteralOrAStar() throws Exception {
        // "localhost" resolves on each server. The listener would accept it, but the shell does not.
        for (final String address : new String[] { "localhost", "trap.example.org", "256.1.1.1", "1.2.3", "10.0.0.1.", "::zz",
                "host:162", "fe:162", "[::1]", "::1%", ":" }) {
            final ConfigSet command = new ConfigSet();
            command.address = address;
            assertEquals("The listener address '" + address + "' is not '*' and is not an IP address.", support.refused(command));
        }
        for (final String address : new String[] { "192.0.2.1", "::1", "2001:db8::1", "::ffff:192.0.2.1", "*" }) {
            final ConfigSet command = new ConfigSet();
            command.address = address;
            command.port = 1162;
            support.run(command);
            assertEquals(address, support.stored().getSnmpTrapAddress());
        }
    }

    @Test
    public void aWriteDoesNotStoreAValueThatIsNotSet() throws Exception {
        assertNull(support.stored().getUseAddressFromVarbind());
        final ConfigSet command = new ConfigSet();
        command.port = 1162;
        support.run(command);

        assertEquals(1162, support.stored().getSnmpTrapPort());
        assertNull(support.stored().getUseAddressFromVarbind());
        assertThat(JaxbUtils.marshal(support.stored()), not(containsString("use-address-from-varbind")));
    }

    @Test
    public void aStoredUserThatIsNotValidIsNamedInTheMessage() throws Exception {
        support.stored().getSnmpv3UserById(ShellTestSupport.BETA_ID).setAuthProtocol("SHA");
        final ConfigSet command = new ConfigSet();
        command.port = 1162;
        assertEquals("Invalid SNMPv3 user 'beta' (id " + ShellTestSupport.BETA_ID
                + "): authProtocol and authPassphrase must be provided together.", support.refused(command));
    }

    @Test
    public void anExceptionThatIsNotARefusalIsNotHidden() throws Exception {
        final TrapdConfigDao broken = mock(TrapdConfigDao.class);
        when(broken.getConfig()).thenThrow(new NumberFormatException("a defect"));
        final ConfigSet command = new ConfigSet();
        command.trapdConfigDao = broken;
        command.port = 1162;
        try {
            command.execute();
            fail("Expected the exception of the defect");
        } catch (final NumberFormatException e) {
            assertEquals("a defect", e.getMessage());
        }
    }

    @Test
    public void theCopyOfTheScvPatternIsTheSameAsTheOriginal() {
        assertEquals(ScvUtils.SCV_EXPRESSION_PATTERN.pattern(), ShellSupport.SCV_EXPRESSION.pattern());
        assertEquals(ScvUtils.SCV_EXPRESSION_PATTERN.flags(), ShellSupport.SCV_EXPRESSION.flags());
    }

    @Test
    public void setRefusesBadValues() throws Exception {
        assertThat(support.refused(new ConfigSet()), containsString("at least one option"));

        ConfigSet command = new ConfigSet();
        command.port = 70000;
        assertEquals("snmpTrapPort is required and must be between 1 and 65535.", support.refused(command));

        command = new ConfigSet();
        command.queueSize = 0;
        assertEquals("queueSize must be greater than 0.", support.refused(command));

        command = new ConfigSet();
        command.includeRawMessage = "yes";
        assertThat(support.refused(command), containsString("--include-raw-message must be true or false"));

        command = new ConfigSet();
        command.address = " ";
        assertThat(support.refused(command), containsString("address must not be empty"));

        command = new ConfigSet();
        command.address = "::zz";
        assertThat(support.refused(command), containsString("The listener address '::zz' is not '*' and is not an IP address."));

        command = new ConfigSet();
        command.address = " 127.0.0.1 ";
        support.run(command);
        assertEquals("127.0.0.1", support.stored().getSnmpTrapAddress());
        assertFalse(support.stored().isIncludeRawMessage());
    }
}
