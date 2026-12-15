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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.apache.karaf.shell.api.console.Session;
import org.junit.Test;
import org.opennms.netmgt.config.trapd.Snmpv3User;

public class UserCommandsTest {

    private final ShellTestSupport support = new ShellTestSupport();
    private final Session session = mock(Session.class);

    private UserAdd add(final String name) {
        final UserAdd command = new UserAdd();
        command.session = session;
        command.securityName = name;
        return command;
    }

    private UserUpdate update(final String id) {
        final UserUpdate command = new UserUpdate();
        command.session = session;
        command.id = id;
        return command;
    }

    private Snmpv3User storedByName(final String name) {
        return support.stored().getSnmpv3UserCollection().stream()
                .filter(user -> name.equals(user.getSecurityName())).findFirst().orElse(null);
    }

    @Test
    public void listHidesPassphrases() throws Exception {
        final String out = support.run(new UserList());
        assertThat(out, containsString(ShellTestSupport.ALPHA_ID));
        assertThat(out, containsString("beta"));
        assertThat(out, not(containsString("alpha-auth-secret")));
    }

    @Test
    public void addWithPassphraseOptionsSetsTheLevel() throws Exception {
        final UserAdd command = add("gamma");
        command.engineId = "0x8000000001020304";
        command.authProtocol = "sha-256";
        command.authPassphrase = "gamma-auth-secret";
        command.privacyProtocol = "aes256";
        command.privacyPassphrase = "${scv:trapd:priv}";
        final String out = support.run(command);

        final Snmpv3User gamma = storedByName("gamma");
        assertNotNull(gamma);
        assertNotNull(gamma.getId());
        assertThat(out, containsString(gamma.getId()));
        assertThat(out, not(containsString("gamma-auth-secret")));
        assertEquals("SHA-256", gamma.getAuthProtocol());
        assertEquals("AES256", gamma.getPrivacyProtocol());
        assertEquals("${scv:trapd:priv}", gamma.getPrivacyPassphrase());
        assertEquals(Integer.valueOf(3), gamma.getSecurityLevel());
        assertEquals(3, support.stored().getSnmpv3UserCount());
        verify(session, never()).readLine(anyString(), eq('*'));
    }

    @Test
    public void thePassphraseOptionsAreRemovedFromTheThreadName() throws Exception {
        final Thread thread = Thread.currentThread();
        final String original = thread.getName();
        try {
            thread.setName("pipe-opennms:trapd-snmpv3-user-add -a SHA -A gamma-auth-secret -x AES -X ${scv:trapd:priv} gamma");
            final UserAdd command = add("gamma");
            command.authProtocol = "SHA";
            command.authPassphrase = "gamma-auth-secret";
            command.privacyProtocol = "AES";
            command.privacyPassphrase = "${scv:trapd:priv}";
            support.run(command);
            assertEquals("pipe-opennms:trapd-snmpv3-user-add (options not shown)", thread.getName());

            final String harmless = "pipe-opennms:trapd-snmpv3-user-update -X ${scv:trapd:priv2} " + ShellTestSupport.ALPHA_ID;
            thread.setName(harmless);
            final UserUpdate update = update(ShellTestSupport.ALPHA_ID);
            update.privacyPassphrase = "${scv:trapd:priv2}";
            support.run(update);
            assertEquals("An SCV expression is not a secret", harmless, thread.getName());
        } finally {
            thread.setName(original);
        }
    }

    @Test
    public void addWithoutCredentialsHasLevelOne() throws Exception {
        support.run(add("plain"));
        assertEquals(Integer.valueOf(1), storedByName("plain").getSecurityLevel());
    }

    @Test
    public void addAsksForAPassphraseThatIsNotGiven() throws Exception {
        when(session.readLine("Authentication passphrase: ", '*')).thenReturn("typed-auth-secret");
        when(session.readLine("Authentication passphrase (again): ", '*')).thenReturn("typed-auth-secret");
        final UserAdd command = add("delta");
        command.authProtocol = "SHA";
        support.run(command);

        final Snmpv3User delta = storedByName("delta");
        assertEquals("typed-auth-secret", delta.getAuthPassphrase());
        assertEquals(Integer.valueOf(2), delta.getSecurityLevel());
    }

    @Test
    public void addRefusesEntriesThatAreDifferent() throws Exception {
        when(session.readLine("Authentication passphrase: ", '*')).thenReturn("typed-auth-secret");
        when(session.readLine("Authentication passphrase (again): ", '*')).thenReturn("typed-auth-secrex");
        final UserAdd command = add("delta");
        command.authProtocol = "SHA";
        assertThat(support.refused(command), containsString("not the same"));
    }

    @Test
    public void addRefusesWhenNoPassphraseIsEntered() throws Exception {
        final UserAdd command = add("delta");
        command.authProtocol = "SHA";
        assertThat(support.refused(command), containsString("No passphrase was entered"));
    }

    @Test
    public void addRefusesWhenTheSessionCannotAsk() throws Exception {
        when(session.readLine(anyString(), eq('*'))).thenThrow(new UnsupportedOperationException());
        final UserAdd command = add("delta");
        command.authProtocol = "SHA";
        assertThat(support.refused(command), containsString("This session cannot ask for a passphrase"));
    }

    @Test
    public void addAppliesTheSharedRules() throws Exception {
        UserAdd command = add("delta");
        command.authProtocol = "SHA";
        command.authPassphrase = "short";
        assertEquals("Invalid SNMPv3 user 'delta': authPassphrase must be at least 8 bytes.", support.refused(command));

        command = add("delta");
        command.authProtocol = "SHA1";
        command.authPassphrase = "long-enough-secret";
        assertEquals("Invalid SNMPv3 user 'delta': Unsupported authProtocol.", support.refused(command));

        command = add("delta");
        command.authPassphrase = "long-enough-secret";
        assertThat(support.refused(command), containsString("authProtocol and authPassphrase must be provided together"));

        command = add("delta");
        command.securityLevel = 3;
        assertThat(support.refused(command), containsString("securityLevel 3 requires both auth and privacy credentials"));

        command = add("delta");
        command.authProtocol = "SHA";
        command.authPassphrase = "******";
        assertThat(support.refused(command), containsString("hides a stored passphrase"));

        assertThat(support.refused(add(" ")), containsString("securityName is required"));
    }

    @Test
    public void updateChangesOnlyTheGivenFieldsAndAcceptsAnIdPrefix() throws Exception {
        final UserUpdate command = update("aaa");
        command.securityName = "alpha2";
        command.engineId = "0x0102030405";
        final String out = support.run(command);

        final Snmpv3User alpha = support.storedUser(ShellTestSupport.ALPHA_ID);
        assertThat(out, containsString("alpha2"));
        assertEquals("alpha2", alpha.getSecurityName());
        assertEquals("0x0102030405", alpha.getEngineId());
        assertEquals("SHA", alpha.getAuthProtocol());
        assertEquals("alpha-auth-secret", alpha.getAuthPassphrase());
        assertEquals("alpha-priv-secret", alpha.getPrivacyPassphrase());
        assertEquals(Integer.valueOf(3), alpha.getSecurityLevel());
        verify(session, never()).readLine(anyString(), eq('*'));
    }

    @Test
    public void updateKeepsThePassphraseWhenOnlyTheProtocolChanges() throws Exception {
        final UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.authProtocol = "SHA-512";
        support.run(command);
        assertEquals("SHA-512", support.storedUser(ShellTestSupport.ALPHA_ID).getAuthProtocol());
        assertEquals("alpha-auth-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getAuthPassphrase());
        verify(session, never()).readLine(anyString(), eq('*'));
    }

    @Test
    public void updateAsksWhenAProtocolIsAddedAndSetsTheLevel() throws Exception {
        when(session.readLine("Authentication passphrase: ", '*')).thenReturn("beta-auth-secret");
        when(session.readLine("Authentication passphrase (again): ", '*')).thenReturn("beta-auth-secret");
        final UserUpdate command = update(ShellTestSupport.BETA_ID);
        command.authProtocol = "MD5";
        support.run(command);

        final Snmpv3User beta = support.storedUser(ShellTestSupport.BETA_ID);
        assertEquals("beta-auth-secret", beta.getAuthPassphrase());
        assertEquals(Integer.valueOf(2), beta.getSecurityLevel());
    }

    @Test
    public void updateAsksForAllPassphrasesOnRequest() throws Exception {
        when(session.readLine("Authentication passphrase: ", '*')).thenReturn("new-auth-secret");
        when(session.readLine("Authentication passphrase (again): ", '*')).thenReturn("new-auth-secret");
        when(session.readLine("Privacy passphrase: ", '*')).thenReturn("new-priv-secret");
        when(session.readLine("Privacy passphrase (again): ", '*')).thenReturn("new-priv-secret");
        final UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.askPassphrases = true;
        support.run(command);

        assertEquals("new-auth-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getAuthPassphrase());
        assertEquals("new-priv-secret", support.storedUser(ShellTestSupport.ALPHA_ID).getPrivacyPassphrase());
    }

    @Test
    public void updateStoresNothingWhenTheValuesAreEqual() throws Exception {
        UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.securityName = "alpha";
        command.authProtocol = "sha";
        assertThat(support.run(command), containsString("Nothing was stored"));

        command = update(ShellTestSupport.BETA_ID);
        command.askPassphrases = true;
        assertThat("The user has no protocol, so there is nothing to ask", support.run(command), containsString("Nothing was stored"));
        assertEquals(0, support.replaces());
        verify(session, never()).readLine(anyString(), eq('*'));
    }

    @Test
    public void updateRemovesTheEngineIdAndSetsAnExplicitLevel() throws Exception {
        UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.engineId = "0x0102030405";
        support.run(command);
        command = update(ShellTestSupport.ALPHA_ID);
        command.engineId = "";
        support.run(command);
        assertNull(support.storedUser(ShellTestSupport.ALPHA_ID).getEngineId());

        command = update(ShellTestSupport.ALPHA_ID);
        command.securityLevel = 2;
        assertThat(support.refused(command), containsString("securityLevel 2 requires auth credentials and does not allow privacy"));
    }

    @Test
    public void aCompleteIdWinsOverAPrefix() throws Exception {
        support.stored().addSnmpv3User(ShellTestSupport.user(ShellTestSupport.ALPHA_ID + "0", "longer", 1, null, null, null, null));
        final UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.securityName = "alpha2";
        support.run(command);
        assertEquals("alpha2", support.storedUser(ShellTestSupport.ALPHA_ID).getSecurityName());
        assertEquals("longer", support.storedUser(ShellTestSupport.ALPHA_ID + "0").getSecurityName());
    }

    @Test
    public void deleteRemovesTheSelectedUserOfTwoEqualUsers() throws Exception {
        support.run(add("twin"));
        support.run(add("twin"));
        final String first = support.stored().getSnmpv3UserCollection().get(2).getId();
        final String second = support.stored().getSnmpv3UserCollection().get(3).getId();

        final UserDelete command = new UserDelete();
        command.id = second;
        support.run(command);
        assertNotNull("The user that was not selected must stay", support.storedUser(first));
        assertNull(support.storedUser(second));
    }

    @Test
    public void theCompleterOffersTheIds() {
        final UserIdCompleter completer = new UserIdCompleter();
        completer.trapdConfigDao = support.dao;
        final org.apache.karaf.shell.api.console.CommandLine line = mock(org.apache.karaf.shell.api.console.CommandLine.class);
        when(line.getCursorArgument()).thenReturn("aab");
        when(line.getArgumentPosition()).thenReturn(3);
        when(line.getBufferPosition()).thenReturn(3);
        final java.util.List<String> candidates = new java.util.ArrayList<>();
        completer.complete(session, line, candidates);
        assertEquals(1, candidates.size());
        assertThat(candidates.get(0), containsString(ShellTestSupport.BETA_ID));
    }

    @Test
    public void updateRemovesCredentials() throws Exception {
        UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.noPrivacy = true;
        support.run(command);
        Snmpv3User alpha = support.storedUser(ShellTestSupport.ALPHA_ID);
        assertNull(alpha.getPrivacyProtocol());
        assertNull(alpha.getPrivacyPassphrase());
        assertEquals(Integer.valueOf(2), alpha.getSecurityLevel());

        command = update(ShellTestSupport.ALPHA_ID);
        command.noAuth = true;
        support.run(command);
        alpha = support.storedUser(ShellTestSupport.ALPHA_ID);
        assertNull(alpha.getAuthProtocol());
        assertEquals(Integer.valueOf(1), alpha.getSecurityLevel());
    }

    @Test
    public void updateRefusesBadRequests() throws Exception {
        assertThat(support.refused(update(ShellTestSupport.ALPHA_ID)), containsString("at least one option"));

        UserUpdate command = update("aa");
        command.securityName = "x";
        assertThat(support.refused(command), containsString("2 SNMPv3 users have an id that starts with 'aa'"));

        command = update("zz");
        command.securityName = "x";
        assertThat(support.refused(command), containsString("No SNMPv3 user has an id that starts with 'zz'"));

        command = update(ShellTestSupport.ALPHA_ID);
        command.noAuth = true;
        assertThat("Privacy without authentication is not permitted", support.refused(command),
                containsString("Give --no-privacy together with --no-auth"));

        command = update(ShellTestSupport.ALPHA_ID);
        command.noAuth = true;
        command.authProtocol = "SHA";
        assertThat(support.refused(command), containsString("--no-auth or the authentication options"));
    }

    @Test
    public void theRulesAreAppliedBeforeThePrompt() throws Exception {
        // The user beta has no authentication protocol, so a privacy protocol is not permitted.
        final UserUpdate update = update(ShellTestSupport.BETA_ID);
        update.privacyProtocol = "AES";
        assertThat(support.refused(update), containsString("Invalid SNMPv3 user 'beta' (id " + ShellTestSupport.BETA_ID + "): "));

        final UserAdd add = add("delta");
        add.authProtocol = "SHA1";
        assertEquals("Invalid SNMPv3 user 'delta': Unsupported authProtocol.", support.refused(add));

        final UserAdd addWithLevel = add("delta");
        addWithLevel.authProtocol = "SHA";
        addWithLevel.securityLevel = 3;
        assertThat(support.refused(addWithLevel), containsString("securityLevel 3 requires both auth and privacy credentials"));

        verify(session, never()).readLine(anyString(), eq('*'));
    }

    @Test
    public void aStoredUserThatIsNotValidIsNamedInTheMessage() throws Exception {
        // The stored document can hold such a user: the schema does not have the rules.
        support.stored().getSnmpv3UserById(ShellTestSupport.BETA_ID).setAuthProtocol("SHA");
        final UserUpdate command = update(ShellTestSupport.ALPHA_ID);
        command.securityName = "renamed";
        assertEquals("Invalid SNMPv3 user 'beta' (id " + ShellTestSupport.BETA_ID
                + "): authProtocol and authPassphrase must be provided together.", support.refused(command));
    }

    @Test
    public void deleteRemovesOneUser() throws Exception {
        final UserDelete command = new UserDelete();
        command.id = ShellTestSupport.BETA_ID;
        assertThat(support.run(command), containsString("Removed SNMPv3 user 'beta'"));
        assertEquals(1, support.stored().getSnmpv3UserCount());
        assertNotNull(support.storedUser(ShellTestSupport.ALPHA_ID));

        final UserDelete again = new UserDelete();
        again.id = ShellTestSupport.BETA_ID;
        assertThat(support.refused(again), containsString("No SNMPv3 user"));
    }
}
