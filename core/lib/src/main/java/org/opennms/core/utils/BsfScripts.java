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

package org.opennms.core.utils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Locates BSF scripts inside a confined directory.
 *
 * The directory defaults to {@code $OPENNMS_HOME/etc/bsf-scripts}. It can be overridden with the
 * {@value #SCRIPT_DIR_PROPERTY} system property. A configured file name is resolved below that
 * directory; a path that resolves outside the directory is rejected. An absolute path is allowed
 * only when it is already inside the directory. This stops a
 * low-privilege user, who can write files elsewhere below {@code $OPENNMS_HOME} (for example
 * through the requisition or group REST endpoints), from pointing a BSF detector or monitor at a
 * file they control.
 *
 * The check is lexical. Symbolic-link resolution is tracked in NMS-20686, because on Debian
 * {@code etc} is a link to a directory outside {@code $OPENNMS_HOME} and needs separate handling.
 */
public final class BsfScripts {

    public static final String SCRIPT_DIR_PROPERTY = "org.opennms.bsf.scriptDir";

    private BsfScripts() {
    }

    /**
     * The directory that BSF scripts must live in.
     */
    public static Path scriptDirectory() {
        final String override = System.getProperty(SCRIPT_DIR_PROPERTY);
        if (override != null && !override.trim().isEmpty()) {
            return Paths.get(override);
        }
        final String home = System.getProperty("opennms.home");
        return Paths.get(home != null ? home : "", "etc", "bsf-scripts");
    }

    /**
     * Resolve a configured file name to a script file inside the script directory.
     *
     * @param fileName the configured {@code file-name} parameter
     * @return the file to read, always inside the script directory
     * @throws IOException if the file name is empty, or resolves outside the script directory
     */
    public static File resolve(final String fileName) throws IOException {
        if (fileName == null || fileName.trim().isEmpty()) {
            throw new IOException("No BSF script file-name was configured.");
        }
        final Path base = scriptDirectory().toAbsolutePath().normalize();
        final Path resolved = base.resolve(fileName).toAbsolutePath().normalize();
        if (!resolved.startsWith(base) || resolved.equals(base)) {
            throw new IOException("The BSF script '" + fileName + "' must be inside " + base + ".");
        }
        return resolved.toFile();
    }
}
