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
package org.opennms.web.account.selfService;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;

import javax.servlet.http.HttpServlet;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.config.UserFactory;
import org.opennms.netmgt.config.UserManager;
import org.opennms.netmgt.config.users.User;
import org.opennms.netmgt.model.OnmsUser;
import org.opennms.web.springframework.security.LoginRedirects;
import org.opennms.web.springframework.security.SessionPasswordCheckFilter;
import org.opennms.web.springframework.security.SpringSecurityUser;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Checks which password change servlets keep their session logged in, with the servlets and
 * {@link SessionPasswordCheckFilter} together.
 */
public class PasswordChangeSessionTest {
    private static final String USERNAME = "admin";
    private static final String OLD_PASSWORD = "admin";
    private static final String NEW_PASSWORD = "Abcdefgh1234!";
    private static final String OLD_HASH = "old-hash";
    private static final String NEW_HASH = "new-hash";

    private UserManager m_userManager;
    private SessionPasswordCheckFilter m_filter;
    private MockHttpSession m_session;

    @Before
    public void setUp() throws Exception {
        m_userManager = mock(UserManager.class);
        when(m_userManager.getUser(USERNAME)).thenReturn(new User(USERNAME));
        when(m_userManager.comparePasswords(USERNAME, OLD_PASSWORD)).thenReturn(true);
        when(m_userManager.encryptedPassword(anyString(), anyBoolean())).thenReturn(NEW_HASH);
        when(m_userManager.getOnmsUser(USERNAME)).thenReturn(onmsUser(OLD_HASH));
        // the stored password changes when the servlet saves the user
        doAnswer(invocation -> {
            when(m_userManager.getOnmsUser(USERNAME)).thenReturn(onmsUser(NEW_HASH));
            return null;
        }).when(m_userManager).saveUser(eq(USERNAME), any(User.class));
        UserFactory.setInstance(m_userManager);

        m_filter = new SessionPasswordCheckFilter(m_userManager);
        m_session = new MockHttpSession();
        m_session.setAttribute("user.newPassword.jsp", new User(USERNAME));
        // the gate runs only after a login with the default admin password
        m_session.setAttribute(LoginRedirects.PASSWORD_GATE_PENDING_ATTRIBUTE, Boolean.TRUE);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            new SpringSecurityUser(onmsUser(OLD_HASH)), null, Collections.emptyList()));
    }

    @After
    public void tearDown() {
        SecurityContextHolder.clearContext();
        UserFactory.setInstance(null);
    }

    @Test
    public void passwordGateKeepsItsSession() throws Exception {
        final String sessionId = m_session.getId();

        changePassword(new PasswordGateActionServlet());
        nextRequest();

        assertFalse(m_session.isInvalid());
        assertNotEquals(sessionId, m_session.getId());
    }

    @Test
    public void passwordGateKeepsItsSessionWhenARequestComesRightAfterTheSave() throws Exception {
        doAnswer(invocation -> {
            when(m_userManager.getOnmsUser(USERNAME)).thenReturn(onmsUser(NEW_HASH));
            // a concurrent request of the session, before the servlet continues
            nextRequest();
            return null;
        }).when(m_userManager).saveUser(eq(USERNAME), any(User.class));

        changePassword(new PasswordGateActionServlet());
        nextRequest();

        assertFalse(m_session.isInvalid());
    }

    @Test
    public void selfServiceLogsOutItsSession() throws Exception {
        changePassword(new NewPasswordActionServlet());
        nextRequest();

        assertTrue(m_session.isInvalid());
    }

    private void changePassword(final HttpServlet servlet) throws Exception {
        servlet.init(new MockServletConfig(new MockServletContext()));
        final MockHttpServletRequest request = request("POST");
        request.setRemoteUser(USERNAME);
        request.addParameter("currentPassword", OLD_PASSWORD);
        request.addParameter("newPassword", NEW_PASSWORD);
        servlet.service(request, new MockHttpServletResponse());
    }

    private void nextRequest() throws Exception {
        m_filter.doFilter(request("GET"), new MockHttpServletResponse(), new MockFilterChain());
    }

    private MockHttpServletRequest request(final String method) {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, "/opennms/index.jsp");
        request.setContextPath("/opennms");
        request.setSession(m_session);
        return request;
    }

    private static OnmsUser onmsUser(final String passwordHash) {
        final OnmsUser user = new OnmsUser(USERNAME);
        user.setPassword(passwordHash);
        return user;
    }
}
