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

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import javax.security.auth.kerberos.KerberosPrincipal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;

/**
 * Maps an authenticated Kerberos principal to a directory user name.
 * Only principals of an allowed realm are mapped.
 */
final class KerberosRealms {
    private static final Logger LOG = LoggerFactory.getLogger(KerberosRealms.class);

    private KerberosRealms() {}

    /**
     * @return the configured realms, or the default realm of the Kerberos
     * configuration when none are configured
     */
    static Set<String> resolve(final String[] configuredRealms) {
        final Set<String> realms = configuredRealms != null ? parse(configuredRealms) : defaultRealm();
        if (realms.isEmpty()) {
            LOG.error("No Kerberos realm is allowed. Set allowedRealms or set default_realm in krb5.conf. All Kerberos logins are refused.");
        }
        return realms;
    }

    private static Set<String> parse(final String[] configuredRealms) {
        return Arrays.stream(configuredRealms)
                .filter(Objects::nonNull)
                .flatMap(realms -> Arrays.stream(realms.split(",")))
                .map(String::trim)
                .filter(realm -> !realm.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> defaultRealm() {
        try {
            final String realm = new KerberosPrincipal("opennms").getRealm();
            return realm == null || realm.isEmpty() ? Set.of() : Set.of(realm);
        } catch (IllegalArgumentException e) {
            LOG.debug("Cannot find the default Kerberos realm", e);
            return Set.of();
        }
    }

    static String toUsername(final String principal, final Set<String> allowedRealms, final boolean trimRealm) {
        final int at = principal.lastIndexOf('@');
        if (at < 0 || !allowedRealms.contains(principal.substring(at + 1))) {
            LOG.warn("Refused Kerberos principal {}: realm is not in allowedRealms {}", principal, allowedRealms);
            throw new BadCredentialsException("Kerberos realm is not allowed");
        }
        return trimRealm ? principal.substring(0, at) : principal;
    }
}
