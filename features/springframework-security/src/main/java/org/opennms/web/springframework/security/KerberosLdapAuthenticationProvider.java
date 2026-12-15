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
package org.opennms.web.springframework.security;

import java.util.Collection;
import java.util.Set;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.ldap.core.DirContextOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.kerberos.authentication.KerberosAuthenticationProvider;
import org.springframework.security.kerberos.authentication.KerberosClient;
import org.springframework.security.kerberos.authentication.KerberosServiceAuthenticationProvider;
import org.springframework.security.ldap.search.LdapUserSearch;
import org.springframework.security.ldap.userdetails.LdapAuthoritiesPopulator;

/**
 * Authentication provider which validates users via Kerberos credentials
 * and then populates the users' authorities using the specified implementation
 * of LdapAuthoritiesPopulator. Created for use cases where no existing
 * UserDetailsService implementation will quite do the job.
 * 
 * @author Jeff Gehlbach <jeffg@opennms.org>
 * @see KerberosServiceLdapAuthenticationProvider
 * @see KerberosServiceAuthenticationProvider
 * @see LdapUserSearch
 * @see LdapAuthoritiesPopulator
 */
public class KerberosLdapAuthenticationProvider extends KerberosAuthenticationProvider implements InitializingBean {
    private KerberosClient m_kerberosClient;
    private LdapUserSearch m_ldapUserSearch;
    private LdapAuthoritiesPopulator m_ldapAuthoritiesPopulator;
    private boolean m_trimRealm = true;
    private String[] m_allowedRealms;
    private Set<String> m_resolvedRealms = Set.of();

    @Override
    public void afterPropertiesSet() {
        m_resolvedRealms = KerberosRealms.resolve(getClass().getSimpleName(), m_allowedRealms);
    }
    
    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        UsernamePasswordAuthenticationToken auth = (UsernamePasswordAuthenticationToken) authentication;
        
        String loginPrincipal = KerberosRealms.loginPrincipal(auth.getName(), m_resolvedRealms);
        String principal = m_kerberosClient.login(loginPrincipal, auth.getCredentials().toString());
        String validatedUsername = KerberosRealms.authenticatedUsername(principal, m_resolvedRealms, m_trimRealm, loginPrincipal);

        DirContextOperations ldapUserEntry = m_ldapUserSearch.searchForUser(validatedUsername);
        Collection<? extends GrantedAuthority> grantedAuthorities = m_ldapAuthoritiesPopulator.getGrantedAuthorities(ldapUserEntry, validatedUsername);
        
        UserDetails userDetails = new User(validatedUsername, "notUsed", true, true, true, true, grantedAuthorities);
        UsernamePasswordAuthenticationToken output = new UsernamePasswordAuthenticationToken(userDetails, auth.getCredentials(), grantedAuthorities);
        return output;
    }
    
    /**
     * 
     * @param ldapAuthoritiesPopulator The LdapAuthoritiesPopulator to use
     * for retrieving granted authorities from an LDAP directory
     */
    public void setLdapAuthoritiesPopulator(LdapAuthoritiesPopulator ldapAuthoritiesPopulator) {
        m_ldapAuthoritiesPopulator = ldapAuthoritiesPopulator;
    }
    
    public LdapAuthoritiesPopulator getLdapAuthoritiesPopulator() {
        return m_ldapAuthoritiesPopulator;
    }
    
    /**
     * 
     * @param ldapUserSearch The LdapUserSearch with which to look up
     * users in an LDAP directory
     */
    public void setLdapUserSearch(LdapUserSearch ldapUserSearch) {
        m_ldapUserSearch = ldapUserSearch;
    }
    
    public LdapUserSearch getLdapUserSearch() {
        return m_ldapUserSearch;
    }
    
    @Override
    public void setKerberosClient(KerberosClient kerberosClient) {
        m_kerberosClient = kerberosClient;
    }
    
    public KerberosClient getKerberosClient() {
        return m_kerberosClient;
    }
    
    /**
     * 
     * @param trimRealm Defaults to true. If set to false, do not trim the
     * realm portion (e.g. @EXAMPLE.ORG) from the authenticated user principal
     * name (e.g. user@EXAMPLE.ORG).
     */
    public void setTrimRealm(boolean trimRealm) {
        m_trimRealm = trimRealm;
    }
    
    public boolean getTrimRealm() {
        return m_trimRealm;
    }

    /**
     *
     * @param allowedRealms Kerberos realms whose principals can log in.
     * Defaults to the default realm of the Kerberos configuration.
     */
    public void setAllowedRealms(String[] allowedRealms) {
        m_allowedRealms = allowedRealms;
    }

    public String[] getAllowedRealms() {
        return m_allowedRealms;
    }
}
