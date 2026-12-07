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

import java.util.List;

import org.junit.Before;
import org.junit.Test;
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
    public void formLoginUsesLastAtSignAsRealmSeparator() {
        assertThrows(BadCredentialsException.class, () -> formLogin(new String[] {"CORP.EXAMPLE"}, true, "admin@CORP.EXAMPLE@ATTACKER.EXAMPLE"));
    }

    @Test
    public void allowedRealmsAcceptsCommaSeparatedValueFromSpringConfiguration() {
        final KerberosLdapAuthenticationProvider provider = formProvider(null, true);
        new BeanWrapperImpl(provider).setPropertyValue("allowedRealms", "CORP.EXAMPLE, EU.CORP.EXAMPLE");
        provider.afterPropertiesSet();

        when(kerberosClient.login("bob", "secret")).thenReturn("bob@EU.CORP.EXAMPLE");
        provider.authenticate(new UsernamePasswordAuthenticationToken("bob", "secret"));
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
    public void spnegoLoginAcceptsEveryConfiguredRealm() throws Exception {
        final Authentication result = spnegoLogin(new String[] {"CORP.EXAMPLE", "TRUSTED.EXAMPLE"}, "alice@TRUSTED.EXAMPLE");

        assertThat(((UserDetails) result.getPrincipal()).getUsername(), equalTo("alice"));
    }

    private Authentication formLogin(final String[] allowedRealms, final boolean trimRealm, final String principal) {
        final KerberosLdapAuthenticationProvider provider = formProvider(allowedRealms, trimRealm);
        provider.afterPropertiesSet();
        when(kerberosClient.login("typed", "secret")).thenReturn(principal);
        return provider.authenticate(new UsernamePasswordAuthenticationToken("typed", "secret"));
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
        final KerberosServiceLdapAuthenticationProvider provider = new KerberosServiceLdapAuthenticationProvider();
        provider.setTicketValidator(ticketValidator);
        provider.setLdapUserSearch(ldapUserSearch);
        provider.setLdapAuthoritiesPopulator(authoritiesPopulator);
        provider.setAllowedRealms(allowedRealms);
        provider.afterPropertiesSet();
        final byte[] token = new byte[] {1, 2, 3};
        when(ticketValidator.validateTicket(token)).thenReturn(new KerberosTicketValidation(principal, "HTTP/opennms.corp.example@CORP.EXAMPLE", null, null));
        return provider.authenticate(new KerberosServiceRequestToken(token));
    }
}
