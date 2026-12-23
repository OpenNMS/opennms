/*******************************************************************************
 * This file is part of OpenNMS(R).
 *
 * Copyright (C) 2026 The OpenNMS Group, Inc.
 * OpenNMS(R) is Copyright (C) 1999-2026 The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is a registered trademark of The OpenNMS Group, Inc.
 *
 * OpenNMS(R) is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * OpenNMS(R) is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with OpenNMS(R).  If not, see:
 *      http://www.gnu.org/licenses/
 *
 * For more information contact:
 *     OpenNMS(R) Licensing <license@opennms.org>
 *     http://www.opennms.org/
 *     http://www.opennms.com/
 *******************************************************************************/

package org.opennms.web.springframework.security;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import javax.security.auth.kerberos.KerberosPrincipal;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.ldap.core.DirContextOperations;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.kerberos.authentication.KerberosClient;
import org.springframework.security.kerberos.authentication.KerberosServiceRequestToken;
import org.springframework.security.kerberos.authentication.KerberosTicketValidation;
import org.springframework.security.kerberos.authentication.KerberosTicketValidator;
import org.springframework.security.ldap.search.LdapUserSearch;
import org.springframework.security.ldap.userdetails.LdapAuthoritiesPopulator;

public class KerberosRealmAuthenticationTest {
    private static final List<GrantedAuthority> ADMIN_ROLES = List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));

    private final KerberosClient kerberosClient = mock(KerberosClient.class);
    private final KerberosTicketValidator ticketValidator = mock(KerberosTicketValidator.class);
    private final LdapUserSearch ldapUserSearch = mock(LdapUserSearch.class);
    private final LdapAuthoritiesPopulator authoritiesPopulator = mock(LdapAuthoritiesPopulator.class);

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Before
    public void setUp() {
        final DirContextOperations entry = mock(DirContextOperations.class);
        when(ldapUserSearch.searchForUser(anyString())).thenReturn(entry);
        when(authoritiesPopulator.getGrantedAuthorities(any(), anyString())).thenAnswer(invocation -> ADMIN_ROLES);
    }

    @Test
    public void formLoginMapsPrincipalOfAllowedRealmToDirectoryUser() {
        final Authentication result = formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin@CORP.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("admin"));
        assertThat(result.getAuthorities(), containsInAnyOrder(ADMIN_ROLES.toArray()));
        verify(ldapUserSearch).searchForUser("admin");
    }

    @Test
    public void formLoginRefusesPrincipalOfOtherRealm() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin@ATTACKER.EXAMPLE"));
        verify(ldapUserSearch, never()).searchForUser(anyString());
    }

    @Test
    public void formLoginComparesRealmsExactly() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin@corp.example"));
    }

    @Test
    public void formLoginRefusesPrincipalWithoutRealm() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin"));
    }

    @Test
    public void formLoginRefusesEveryPrincipalWhenNoRealmIsAllowed() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {}, true, "admin@CORP.EXAMPLE"));
    }

    @Test
    public void formLoginAcceptsEveryConfiguredRealm() {
        final Authentication result = formLogin(new String[] {"CORP.EXAMPLE", "EU.CORP.EXAMPLE"}, true, "alice@EU.CORP.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("alice"));
    }

    @Test
    public void formLoginChecksRealmWhenRealmIsNotTrimmed() {
        final Authentication result = formLogin(new String[] {"CORP.EXAMPLE"}, false, "admin@CORP.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("admin@CORP.EXAMPLE"));
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, false, "admin@ATTACKER.EXAMPLE"));
    }

    @Test
    public void formLoginRefusesAmbiguousAuthenticatedRealm() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin@CORP.EXAMPLE@ATTACKER.EXAMPLE"));
    }

    @Test
    public void formLoginRefusesUnlistedRealmBeforeSendingCredentials() {
        final KerberosLdapAuthenticationProvider provider = formProvider(new String[] {"CORP.EXAMPLE"}, true);
        provider.afterPropertiesSet();
        assertThrows(BadCredentialsException.class, () -> provider.authenticate(
                new UsernamePasswordAuthenticationToken("alice@OTHER.EXAMPLE", "secret")));
        verify(kerberosClient, never()).login(anyString(), anyString());
        verify(ldapUserSearch, never()).searchForUser(anyString());
    }

    @Test
    public void shortNameUsesTheSingleAllowedRealm() {
        final KerberosLdapAuthenticationProvider provider = formProvider(new String[] {"CORP.EXAMPLE"}, true);
        provider.afterPropertiesSet();
        when(kerberosClient.login("alice@CORP.EXAMPLE", "secret")).thenReturn("alice@CORP.EXAMPLE");
        provider.authenticate(new UsernamePasswordAuthenticationToken("alice", "secret"));
        verify(ldapUserSearch).searchForUser("alice");
    }

    @Test
    public void formLoginPreservesEscapedAtInUsername() {
        final String principal = "alice\\@office@CORP.EXAMPLE";
        final KerberosLdapAuthenticationProvider provider = formProvider(new String[] {"CORP.EXAMPLE"}, true);
        provider.afterPropertiesSet();
        when(kerberosClient.login(principal, "secret")).thenReturn(principal);
        provider.authenticate(new UsernamePasswordAuthenticationToken(principal, "secret"));
        verify(ldapUserSearch).searchForUser("alice\\@office");
    }

    @Test
    public void onlyTheConfiguredFileDefaultCanAuthorizeARealm() throws Exception {
        final Path config = temporaryFolder.newFile("krb5.conf").toPath();
        final String original = System.getProperty("java.security.krb5.conf");
        try {
            System.setProperty("java.security.krb5.conf", config.toString());
            Files.writeString(config, "[libdefaults]\ndns_lookup_realm = true\n[other]\ndefault_realm = OTHER.EXAMPLE\n");
            assertThat(KerberosRealms.resolve("test", null), equalTo(Set.of()));
            Files.writeString(config, "[libdefaults]\ndefault_realm = CORP.EXAMPLE\n");
            assertThat(KerberosRealms.resolve("test", null), equalTo(Set.of("CORP.EXAMPLE")));
            assertThat(KerberosRealms.resolve("test", new String[0]), equalTo(Set.of()));
        } finally {
            restoreProperty("java.security.krb5.conf", original);
        }
    }

    @Test
    public void realmPropertyIsTheDefaultRealmBeforeTheFile() throws Exception {
        final Path config = temporaryFolder.newFile("krb5.conf").toPath();
        Files.writeString(config, "[libdefaults]\ndefault_realm = OTHER.EXAMPLE\n");
        final String originalConfig = System.getProperty("java.security.krb5.conf");
        final String originalRealm = System.getProperty("java.security.krb5.realm");
        try {
            System.setProperty("java.security.krb5.conf", config.toString());
            System.setProperty("java.security.krb5.realm", "CORP.EXAMPLE");
            assertThat(KerberosRealms.resolve("test", null), equalTo(Set.of("CORP.EXAMPLE")));
            System.setProperty("java.security.krb5.realm", " ");
            assertThat(KerberosRealms.resolve("test", null), equalTo(Set.of()));
        } finally {
            restoreProperty("java.security.krb5.conf", originalConfig);
            restoreProperty("java.security.krb5.realm", originalRealm);
        }
    }

    @Test
    public void shortNameUsesTheJvmDefaultRealmWhenSeveralRealmsAreAllowed() {
        final KerberosLdapAuthenticationProvider provider = formProvider(new String[] {"CORP.EXAMPLE", "EU.CORP.EXAMPLE"}, true);
        provider.afterPropertiesSet();
        when(kerberosClient.login("alice@EU.CORP.EXAMPLE", "secret")).thenReturn("alice@EU.CORP.EXAMPLE");

        try (MockedConstruction<KerberosPrincipal> ignored = jvmDefaultRealm("EU.CORP.EXAMPLE")) {
            provider.authenticate(new UsernamePasswordAuthenticationToken("alice", "secret"));
        }
        verify(ldapUserSearch).searchForUser("alice");

        try (MockedConstruction<KerberosPrincipal> ignored = jvmDefaultRealm("OTHER.EXAMPLE")) {
            assertThrows(BadCredentialsException.class, () -> provider.authenticate(new UsernamePasswordAuthenticationToken("bob", "secret")));
        }
        verify(kerberosClient, never()).login(Mockito.startsWith("bob"), anyString());
    }

    // The JVM default realm depends on the machine that runs the test.
    private static MockedConstruction<KerberosPrincipal> jvmDefaultRealm(final String realm) {
        return Mockito.mockConstruction(KerberosPrincipal.class, (principal, context) -> when(principal.getRealm()).thenReturn(realm));
    }

    private static void restoreProperty(final String name, final String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    @Test
    public void includedProfilesMustAgreeOnAnExplicitDefault() throws IOException {
        Path config = temporaryFolder.newFile("krb5.conf").toPath();
        Path directory = temporaryFolder.newFolder("krb5.conf.d").toPath();
        Path fragment = directory.resolve("site.conf");
        Files.writeString(config, "includedir " + directory + "\n[libdefaults]\n");
        Files.writeString(directory.resolve(".backup.conf"), "[libdefaults]\ndefault_realm = IGNORED\n");
        Files.writeString(fragment, "[libdefaults]\nsite = {\ndefault_realm = NESTED\n}\ndefault_realm = \"CORP.EXAMPLE\"\n");
        assertThat(KerberosProfile.defaultRealm(config), equalTo(Set.of("CORP.EXAMPLE")));

        Files.writeString(directory.resolve("conflict"), "[libdefaults]\ndefault_realm = DIFFERENT\n");
        assertThrows(IOException.class, () -> KerberosProfile.defaultRealm(config));
        Files.writeString(fragment, "include " + config + "\n");
        assertThrows(IOException.class, () -> KerberosProfile.defaultRealm(config));
    }

    @Test
    public void includeAfterASectionIsRejectedLikeTheJdk() throws IOException {
        Path config = temporaryFolder.newFile("krb5.conf").toPath();
        Path fragment = temporaryFolder.newFile("site.conf").toPath();
        Files.writeString(fragment, "[libdefaults]\ndefault_realm = CORP.EXAMPLE\n");
        Files.writeString(config, "[logging]\ndefault = FILE:/var/log/krb5libs.log\n\ninclude " + fragment + "\n");

        assertThrows(IOException.class, () -> KerberosProfile.defaultRealm(config));
    }

    @Test
    public void allowedRealmsAcceptsCommaSeparatedValueFromSpringConfiguration() {
        final KerberosLdapAuthenticationProvider provider = formProvider(null, true);
        new BeanWrapperImpl(provider).setPropertyValue("allowedRealms", "CORP.EXAMPLE, EU.CORP.EXAMPLE");
        provider.afterPropertiesSet();

        when(kerberosClient.login("bob@EU.CORP.EXAMPLE", "secret")).thenReturn("bob@EU.CORP.EXAMPLE");
        provider.authenticate(new UsernamePasswordAuthenticationToken("bob@EU.CORP.EXAMPLE", "secret"));
        verify(ldapUserSearch).searchForUser("bob");
    }

    @Test
    public void spnegoLoginMapsPrincipalOfAllowedRealmToDirectoryUser() throws Exception {
        final Authentication result = spnegoLogin(new String[] {"CORP.EXAMPLE"}, "admin@CORP.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("admin"));
        verify(ldapUserSearch).searchForUser("admin");
    }

    @Test
    public void spnegoLoginRefusesPrincipalOfOtherRealm() throws Exception {
        assertThrows(BadCredentialsException.class, () -> spnegoLogin(new String[] {"CORP.EXAMPLE"}, "admin@TRUSTED.EXAMPLE"));
        verify(ldapUserSearch, never()).searchForUser(anyString());
    }

    @Test
    public void spnegoChecksTheWholeRealmBeforeSearchingLdap() {
        final String[] realms = {"CORP.EXAMPLE"};
        assertThrows(BadCredentialsException.class, () -> spnegoLogin(realms, "alice@FOREIGN@CORP.EXAMPLE"));
        assertThrows(BadCredentialsException.class, () -> spnegoLogin(realms, "alice\\@FOREIGN@CORP.EXAMPLE"));
        verify(ldapUserSearch, never()).searchForUser(anyString());
    }

    @Test
    public void spnegoLoginAcceptsEveryConfiguredRealm() throws Exception {
        final Authentication result = spnegoLogin(new String[] {"CORP.EXAMPLE", "TRUSTED.EXAMPLE"}, "alice@TRUSTED.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("alice"));
    }

    @Test
    public void sameShortNameInTwoRealmsUsesDistinctLdapEntries() throws Exception {
        final String[] realms = {"CORP.EXAMPLE", "TRUSTED.EXAMPLE"};
        final String first = "alice@CORP.EXAMPLE";
        final String second = "alice@TRUSTED.EXAMPLE";
        assertThat(formLogin(realms, false, first).getName(), equalTo(first));
        assertThat(spnegoLogin(realms, false, second).getName(), equalTo(second));
        verify(ldapUserSearch).searchForUser(first);
        verify(ldapUserSearch).searchForUser(second);
        verify(ldapUserSearch, never()).searchForUser("alice");
    }

    private Authentication formLogin(final String[] allowedRealms, final boolean trimRealm, final String principal) {
        final KerberosLdapAuthenticationProvider provider = formProvider(allowedRealms, trimRealm);
        provider.afterPropertiesSet();
        final String submitted = "typed@CORP.EXAMPLE";
        when(kerberosClient.login(submitted, "secret")).thenReturn(principal);
        return provider.authenticate(new UsernamePasswordAuthenticationToken(submitted, "secret"));
    }

    private KerberosLdapAuthenticationProvider formProvider(final String[] allowedRealms, final boolean trimRealm) {
        final KerberosLdapAuthenticationProvider provider = new KerberosLdapAuthenticationProvider();
        provider.setKerberosClient(kerberosClient);
        provider.setLdapUserSearch(ldapUserSearch);
        provider.setLdapAuthoritiesPopulator(authoritiesPopulator);
        provider.setTrimRealm(trimRealm);
        provider.setAllowedRealms(allowedRealms);
        return provider;
    }

    private Authentication spnegoLogin(final String[] allowedRealms, final String principal) throws Exception {
        return spnegoLogin(allowedRealms, true, principal);
    }

    private Authentication spnegoLogin(final String[] allowedRealms, final boolean trimRealm, final String principal) throws Exception {
        final KerberosServiceLdapAuthenticationProvider provider = new KerberosServiceLdapAuthenticationProvider();
        provider.setTicketValidator(ticketValidator);
        provider.setTrimRealm(trimRealm);
        provider.setLdapUserSearch(ldapUserSearch);
        provider.setLdapAuthoritiesPopulator(authoritiesPopulator);
        provider.setAllowedRealms(allowedRealms);
        provider.afterPropertiesSet();
        final byte[] token = new byte[] {1, 2, 3};
        when(ticketValidator.validateTicket(token)).thenReturn(new KerberosTicketValidation(principal, "HTTP/opennms.corp.example@CORP.EXAMPLE", null, null));
        return provider.authenticate(new KerberosServiceRequestToken(token));
    }
}
