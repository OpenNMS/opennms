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
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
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
    static Set<String> resolve(final String provider, final String[] configuredRealms) {
        final Set<String> realms = configuredRealms != null ? parse(configuredRealms) : defaultRealm();
        if (realms.isEmpty()) {
            LOG.error("No Kerberos realm is allowed, so {} refuses all Kerberos logins. Set its allowedRealms property.", provider);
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
        final String realm = System.getProperty("java.security.krb5.realm");
        if (realm != null) {
            return realm.isBlank() ? Set.of() : Set.of(realm.trim());
        }
        String config = null;
        try {
            config = System.getProperty("java.security.krb5.conf");
            if (config == null) {
                final Path javaConfig = Path.of(System.getProperty("java.home"), "conf", "security", "krb5.conf");
                config = (Files.notExists(javaConfig) ? Path.of("/etc/krb5.conf") : javaConfig).toString();
            }
            final Set<String> realms = KerberosProfile.defaultRealm(Path.of(config));
            if (realms.isEmpty()) {
                LOG.error("No default_realm in the [libdefaults] section of {}", config);
            }
            return realms;
        } catch (IOException | InvalidPathException | SecurityException e) {
            LOG.error("Cannot read default_realm from {}: {}", config, e.toString());
            LOG.debug("Kerberos configuration read failure", e);
            return Set.of();
        }
    }

    // Select a trusted KDC before giving JAAS the password. For a short name
    // the JVM can select among allowed realms, but cannot add one to the set.
    static String loginPrincipal(final String name, final Set<String> allowedRealms) {
        if (allowedRealms.isEmpty() || name == null || name.isEmpty() || name.endsWith("\\")) {
            throw new BadCredentialsException("Kerberos realm is not allowed");
        }
        String principal = name;
        if (realmSeparator(name) < 0) {
            try {
                final String realm = allowedRealms.size() == 1 ? allowedRealms.iterator().next()
                        : new KerberosPrincipal(name).getRealm();
                principal = name + "@" + realm;
            } catch (IllegalArgumentException e) {
                throw new BadCredentialsException("Cannot determine Kerberos realm", e);
            }
        }
        requireAllowedRealm(principal, allowedRealms);
        return principal;
    }

    private static int realmSeparator(final String principal) {
        for (int i = 0; i < principal.length(); i++) {
            if (principal.charAt(i) == '@' && (i == 0 || principal.charAt(i - 1) != '\\')) {
                return i;
            }
        }
        return -1;
    }

    // A ticket API returning only a display name cannot distinguish an escaped @
    // from a realm separator following a literal trailing backslash in a name.
    static String authenticatedUsername(final String principal, final Set<String> allowedRealms,
            final boolean trimRealm, final String requestedPrincipal) {
        if (principal != null && principal.contains("\\@") && !principal.equals(requestedPrincipal)) {
            throw new BadCredentialsException("Ambiguous authenticated Kerberos principal");
        }
        final int at = requireAllowedRealm(principal, allowedRealms);
        return trimRealm ? principal.substring(0, at) : principal;
    }

    private static int requireAllowedRealm(final String principal, final Set<String> allowedRealms) {
        final int at = principal == null ? -1 : realmSeparator(principal);
        if (at <= 0 || principal.indexOf('@', at + 1) >= 0 || !allowedRealms.contains(principal.substring(at + 1))) {
            LOG.warn("Refused Kerberos principal {}: realm is not in allowedRealms {}", forLog(principal), allowedRealms);
            throw new BadCredentialsException("Kerberos realm is not allowed");
        }
        return at;
    }

    private static String forLog(final String principal) {
        return principal == null ? null : principal.replaceAll("\\p{Cntrl}", "?");
    }
}
