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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.GroupManager;
import org.opennms.netmgt.config.mock.MockGroupManager;
import org.opennms.netmgt.config.mock.MockUserManager;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public class SessionPasswordCheckLoginTest {
    private static final String USERNAME = "test";
    private static final String OLD_PASSWORD = "Old.Password.1";
    private static final String NEW_PASSWORD = "New.Password.2";

    private static final String USERS_XML = "<userinfo><users><user>"
            + "<user-id>" + USERNAME + "</user-id><full-name>Test</full-name><password>x</password>"
            + "</user></users></userinfo>";

    /** Reloads nothing: the user DAO keeps its cache, as in the time after a change and before the next reload check. */
    private static class NoReloadUserManager extends MockUserManager {
        NoReloadUserManager(final GroupManager groupManager, final String xmlString) {
            super(groupManager, xmlString);
        }

        @Override
        protected void doUpdate() {
        }
    }

    private NoReloadUserManager m_userManager;
    private HybridOpenNMSUserAuthenticationProvider m_provider;
    private SessionPasswordCheckFilter m_filter;

    @Before
    public void setUp() throws Exception {
        m_userManager = new NoReloadUserManager(new MockGroupManager("<groupinfo><groups><group><name>Users</name></group></groups></groupinfo>"), USERS_XML);
        m_userManager.setUnencryptedPassword(USERNAME, OLD_PASSWORD);

        final SpringSecurityUserDaoImpl userDao = new SpringSecurityUserDaoImpl();
        userDao.setUserManager(m_userManager);

        m_provider = new HybridOpenNMSUserAuthenticationProvider();
        m_provider.setUserDao(userDao);
        m_provider.setUserManager(m_userManager);

        m_filter = new SessionPasswordCheckFilter(m_userManager);
    }

    @After
    public void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void keepsSessionOfLoginRightAfterPasswordChange() throws Exception {
        final Authentication oldLogin = login(OLD_PASSWORD);

        m_userManager.setUnencryptedPassword(USERNAME, NEW_PASSWORD);
        final Authentication newLogin = login(NEW_PASSWORD);

        assertTrue(isValidAtNextRequest(newLogin));
        assertFalse(isValidAtNextRequest(oldLogin));
    }

    private Authentication login(final String password) {
        return m_provider.authenticate(new UsernamePasswordAuthenticationToken(USERNAME, password));
    }

    private boolean isValidAtNextRequest(final Authentication login) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(login);
        final MockHttpSession session = new MockHttpSession();
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);

        m_filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        final boolean valid = !session.isInvalid() && SecurityContextHolder.getContext().getAuthentication() == login;
        SecurityContextHolder.clearContext();
        return valid;
    }
}
