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

import java.io.IOException;
import java.util.Objects;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.opennms.netmgt.config.UserManager;
import org.opennms.netmgt.model.OnmsUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs out a session when the password of its user changed or the user was deleted after login.
 * Put this filter before the authentication filters, so that it checks only the authentication from the session.
 */
public class SessionPasswordCheckFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(SessionPasswordCheckFilter.class);

    private final UserManager m_userManager;

    private final LogoutHandler m_logoutHandler = new SecurityContextLogoutHandler();

    public SessionPasswordCheckFilter(final UserManager userManager) {
        m_userManager = Objects.requireNonNull(userManager);
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response, final FilterChain chain) throws ServletException, IOException {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof SpringSecurityUser
                && isPasswordChanged((SpringSecurityUser) authentication.getPrincipal())) {
            LOG.info("Logging out a session of user {}: the password changed or the user was deleted.", authentication.getName());
            m_logoutHandler.logout(request, response, authentication);
        }
        chain.doFilter(request, response);
    }

    private boolean isPasswordChanged(final SpringSecurityUser sessionUser) {
        final OnmsUser currentUser;
        try {
            currentUser = m_userManager.getOnmsUser(sessionUser.getUsername());
        } catch (final IOException | RuntimeException e) {
            LOG.warn("Unable to read user {}. The session stays valid.", sessionUser.getUsername(), e);
            return false;
        }
        return currentUser == null || !Objects.equals(currentUser.getPassword(), sessionUser.getPassword());
    }
}
