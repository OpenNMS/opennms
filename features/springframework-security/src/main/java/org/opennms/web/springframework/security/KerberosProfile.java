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
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Reads an explicitly configured [libdefaults] default_realm for authorization. */
final class KerberosProfile {
    private final Set<Path> files = new HashSet<>();
    private String realm;

    static Set<String> defaultRealm(Path file) throws IOException {
        KerberosProfile profile = new KerberosProfile();
        profile.read(file);
        return profile.realm == null ? Set.of() : Set.of(profile.realm);
    }

    private void read(Path file) throws IOException {
        if (!files.add(file.toRealPath())) {
            throw new IOException("Repeated Kerberos profile include: " + file);
        }
        String section = null;
        int depth = 0;
        for (String rawLine : Files.readAllLines(file)) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]") && depth == 0) {
                section = line.substring(1, line.length() - 1).trim();
            } else if (section == null) {
                readDirective(line);
            } else if (line.equals("}")) {
                if (--depth < 0) {
                    throw new IOException("Unexpected closing brace in " + file);
                }
            } else if (line.equals("{")) {
                depth++;
            } else {
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    throw new IOException("Invalid Kerberos profile entry in " + file);
                }
                String key = line.substring(0, equals).trim();
                String value = unquote(line.substring(equals + 1).trim());
                if (depth == 0 && "libdefaults".equalsIgnoreCase(section) && "default_realm".equals(key)) {
                    setRealm(value);
                } else if (value.equals("{")) {
                    depth++;
                }
            }
        }
        if (depth != 0) {
            throw new IOException("Unclosed Kerberos profile section in " + file);
        }
    }

    private void readDirective(String line) throws IOException {
        String[] directive = line.split(" +", 2);
        if (directive.length != 2 || !Path.of(directive[1]).isAbsolute()) {
            throw new IOException("Expected an absolute Kerberos profile include");
        }
        Path path = Path.of(directive[1]);
        if ("include".equals(directive[0])) {
            read(path);
        } else if ("includedir".equals(directive[0])) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
                for (Path entry : entries) {
                    String name = entry.getFileName().toString();
                    if ((name.matches("[A-Za-z0-9_-]+") || (!name.startsWith(".") && name.endsWith(".conf")))
                            && !Files.isDirectory(entry)) {
                        read(entry);
                    }
                }
            } catch (DirectoryIteratorException e) {
                throw e.getCause();
            }
        } else {
            throw new IOException("Unsupported Kerberos profile directive: " + directive[0]);
        }
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length() - 1).trim();
        }
        return value;
    }

    private void setRealm(String value) throws IOException {
        if (!value.matches("[A-Za-z0-9_.-]+") || (realm != null && !realm.equals(value))) {
            throw new IOException("Expected one literal default_realm in [libdefaults]");
        }
        realm = value;
    }
}
