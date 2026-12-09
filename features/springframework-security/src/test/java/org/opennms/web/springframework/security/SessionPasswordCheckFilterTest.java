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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Collections;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.UserManager;
import org.opennms.netmgt.model.OnmsUser;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public class SessionPasswordCheckFilterTest {
    private static final String USERNAME = "test";
    private static final String OLD_HASH = "old-hash";
    private static final String NEW_HASH = "new-hash";

    private UserManager m_userManager;
    private SessionPasswordCheckFilter m_filter;
    private MockHttpSession m_session;
    private MockHttpServletRequest m_request;
    private MockFilterChain m_chain;

    @Before
    public void setUp() {
        m_userManager = mock(UserManager.class);
        m_filter = new SessionPasswordCheckFilter(m_userManager);
        m_session = new MockHttpSession();
        m_request = new MockHttpServletRequest();
        m_request.setSession(m_session);
        m_chain = new MockFilterChain();
    }

    @After
    public void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void keepsSessionWhenPasswordIsUnchanged() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(OLD_HASH));
        final Authentication authentication = sessionLogin(OLD_HASH);

        doFilter();

        assertFalse(m_session.isInvalid());
        assertEquals(authentication, SecurityContextHolder.getContext().getAuthentication());
        assertNotNull(m_chain.getRequest());
    }

    @Test
    public void logsOutSessionWhenPasswordChanged() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(NEW_HASH));
        sessionLogin(OLD_HASH);

        doFilter();

        assertTrue(m_session.isInvalid());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertNotNull(m_chain.getRequest());
    }

    @Test
    public void logsOutSessionWhenUserWasDeleted() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(null);
        sessionLogin(OLD_HASH);

        doFilter();

        assertTrue(m_session.isInvalid());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    public void keepsSessionWhenUserCannotBeRead() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenThrow(new IOException("users.xml is not valid"));
        sessionLogin(OLD_HASH);

        doFilter();

        assertFalse(m_session.isInvalid());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    public void keepsSessionWhenUserStoreFails() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenThrow(new IllegalStateException("database is not available"));
        sessionLogin(OLD_HASH);

        doFilter();

        assertFalse(m_session.isInvalid());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    public void ignoresUsersFromExternalAuthentication() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(null);
        final Authentication authentication = new UsernamePasswordAuthenticationToken(USERNAME, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(authentication);

        doFilter();

        assertFalse(m_session.isInvalid());
        assertEquals(authentication, SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    public void passesRequestsWithoutAuthentication() throws Exception {
        doFilter();

        assertFalse(m_session.isInvalid());
        assertNotNull(m_chain.getRequest());
    }

    @Test
    public void keepsSessionThatChangedThePassword() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(NEW_HASH));
        sessionLogin(OLD_HASH);
        SessionPasswordCheckFilter.keepSession(m_session, NEW_HASH);

        doFilter();

        assertFalse(m_session.isInvalid());
        assertEquals(NEW_HASH, sessionPassword());
    }

    @Test
    public void keepsSessionWhileTheOldPasswordIsStillRead() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(OLD_HASH), user(NEW_HASH));
        sessionLogin(OLD_HASH);
        SessionPasswordCheckFilter.keepSession(m_session, NEW_HASH);

        doFilter();
        assertFalse(m_session.isInvalid());
        assertEquals(OLD_HASH, sessionPassword());

        doFilter();
        assertFalse(m_session.isInvalid());
        assertEquals(NEW_HASH, sessionPassword());
    }

    @Test
    public void keepsSessionWhenAConcurrentRequestHoldsTheOldPrincipal() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(NEW_HASH));
        final Authentication oldAuthentication = sessionLogin(OLD_HASH);
        SessionPasswordCheckFilter.keepSession(m_session, NEW_HASH);

        doFilter();
        assertEquals(NEW_HASH, sessionPassword());

        // a second request of the session that read the authentication before the first request replaced it
        SecurityContextHolder.getContext().setAuthentication(oldAuthentication);
        doFilter();

        assertFalse(m_session.isInvalid());
        assertEquals(NEW_HASH, sessionPassword());
    }

    @Test
    public void logsOutKeptSessionAtTheNextPasswordChange() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(NEW_HASH), user("third-hash"));
        sessionLogin(OLD_HASH);
        SessionPasswordCheckFilter.keepSession(m_session, NEW_HASH);

        doFilter();
        assertFalse(m_session.isInvalid());

        doFilter();
        assertTrue(m_session.isInvalid());
    }

    @Test
    public void logsOutSessionWhenAnotherPasswordWasAccepted() throws Exception {
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(user(NEW_HASH));
        sessionLogin(OLD_HASH);
        SessionPasswordCheckFilter.keepSession(m_session, "other-hash");

        doFilter();

        assertTrue(m_session.isInvalid());
    }

    private static String sessionPassword() {
        final Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return ((SpringSecurityUser) principal).getPassword();
    }

    private void doFilter() throws Exception {
        m_chain = new MockFilterChain();
        m_filter.doFilter(m_request, new MockHttpServletResponse(), m_chain);
    }

    private static Authentication sessionLogin(final String passwordHash) {
        final SpringSecurityUser principal = new SpringSecurityUser(user(passwordHash));
        final Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }

    private static OnmsUser user(final String passwordHash) {
        final OnmsUser user = new OnmsUser(USERNAME);
        user.setPassword(passwordHash);
        return user;
    }
}
