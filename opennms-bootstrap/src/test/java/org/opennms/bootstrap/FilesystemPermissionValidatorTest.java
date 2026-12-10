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
package org.opennms.bootstrap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class FilesystemPermissionValidatorTest {
    private Path home;

    @Before
    public void setUp() throws IOException {
        // root passes every access check
        assumeFalse("root".equals(System.getProperty("user.name")));
        home = Files.createTempDirectory("fspv");
        for (final String dir : new String[] { "etc/imports/pending", "etc/examples", "lib", "system", "logs", "data/tmp", "share/rrd" }) {
            Files.createDirectories(home.resolve(dir));
        }
        for (final String file : new String[] { "etc/opennms.properties", "etc/poller-configuration.xml", "etc/examples/foo.xml",
                "etc/imports/pending/a.xml", "lib/a.jar", "system/b.jar", "logs/manager.log", "data/tmp/x", "share/rrd/y.jrb" }) {
            Files.writeString(home.resolve(file), "");
        }
    }

    @After
    public void tearDown() throws IOException {
        if (home == null) {
            return;
        }
        delete(home);
    }

    private static void delete(final Path path) throws IOException {
        // restore access first so the walk and the deletes succeed
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
        if (Files.isDirectory(path)) {
            try (Stream<Path> children = Files.list(path)) {
                for (final Path child : children.collect(Collectors.toList())) {
                    delete(child);
                }
            }
        }
        Files.delete(path);
    }

    private void chmod(final String file, final String mode) throws IOException {
        Files.setPosixFilePermissions(home.resolve(file), PosixFilePermissions.fromString(mode));
    }

    private Set<Path> problems() {
        try {
            new FilesystemPermissionValidator().validate("opennms", home);
            return Set.of();
        } catch (final FilesystemPermissionException e) {
            return e.problems.stream().map(p -> home.relativize(p.path)).collect(Collectors.toSet());
        }
    }

    @Test
    public void testWritableLayoutPasses() {
        assertEquals(Set.of(), problems());
    }

    @Test
    public void testReadOnlyFilesThatAreNeverWrittenPass() throws IOException {
        chmod("etc/opennms.properties", "r--r--r--");
        chmod("etc/examples/foo.xml", "r--r--r--");
        chmod("etc/examples", "r-xr-xr-x");
        chmod("lib/a.jar", "r--r--r--");
        chmod("system/b.jar", "r--r--r--");
        assertEquals(Set.of(), problems());
    }

    @Test
    public void testAllProblemsAreReported() throws IOException {
        chmod("etc/poller-configuration.xml", "r--r--r--");
        chmod("etc/imports/pending/a.xml", "r--r--r--");
        chmod("etc/opennms.properties", "-w-------");
        chmod("lib/a.jar", "---------");
        chmod("logs/manager.log", "r--r--r--");
        assertEquals(Set.of(Path.of("etc/poller-configuration.xml"), Path.of("etc/imports/pending/a.xml"),
                Path.of("etc/opennms.properties"), Path.of("lib/a.jar"), Path.of("logs/manager.log")), problems());
    }

    @Test
    public void testReadOnlyEtcDirectoryFails() throws IOException {
        chmod("etc", "r-xr-xr-x");
        assertEquals(Set.of(Path.of("etc")), problems());
    }

    @Test
    public void testUnlistableDirectoryIsReportedOnce() throws IOException {
        chmod("etc/examples", "---------");
        assertEquals(Set.of(Path.of("etc/examples")), problems());
    }

    @Test
    public void testReadOnlySpotDirectoryFails() throws IOException {
        chmod("share/rrd/y.jrb", "r--r--r--");
        assertEquals(Set.of(Path.of("share/rrd/y.jrb")), problems());
    }

    @Test
    public void testEtcAccess() {
        assertEquals(FilesystemPermissionValidator.Access.WRITE, FilesystemPermissionValidator.etcAccess(Path.of("")));
        assertEquals(FilesystemPermissionValidator.Access.WRITE, FilesystemPermissionValidator.etcAccess(Path.of("foreign-sources/pending/x.xml")));
        assertEquals(FilesystemPermissionValidator.Access.WRITE, FilesystemPermissionValidator.etcAccess(Path.of("org.opennms.features.geocoder.google.cfg")));
        assertEquals(FilesystemPermissionValidator.Access.READ, FilesystemPermissionValidator.etcAccess(Path.of("datacollection/mib2.xml")));
        assertEquals(FilesystemPermissionValidator.Access.READ, FilesystemPermissionValidator.etcAccess(Path.of("examples/poller-configuration.xml")));
        assertEquals(FilesystemPermissionValidator.Access.READ, FilesystemPermissionValidator.etcAccess(Path.of("importsfoo.xml")));
    }

    @Test
    public void testMissingDirectoriesAreSkipped() throws IOException {
        Files.delete(home.resolve("system/b.jar"));
        Files.delete(home.resolve("system"));
        assertTrue(problems().isEmpty());
    }
}
