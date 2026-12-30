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
package org.opennms.web.rest.support.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeNotNull;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.FileSystems;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.core.test.Level;
import org.opennms.core.test.MockLogAppender;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class MenuTemplateCacheTest {
    private static final String A = "{\"templateName\":\"A\"}";

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private MenuTemplateCache cache;
    private Path file;

    @Before
    public void setUp() throws Exception {
        MockLogAppender.setupLogging(false, "DEBUG");
        cache = new MenuTemplateCache(new ObjectMapper());
        file = tempFolder.getRoot().toPath().resolve("menu-template.json");
    }

    private void write(String json) throws IOException {
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode get() {
        return cache.get(file.toString());
    }

    private static String name(JsonNode tree) {
        return tree.get("templateName").asText();
    }

    private static int warnings() {
        return MockLogAppender.getEventsAtLevel(Level.WARN).length;
    }

    @Test
    public void unchangedFileReturnsSameTree() throws Exception {
        write(A);

        JsonNode first = get();
        JsonNode second = get();

        assertSame(first, second);
        assertEquals("A", name(first));
    }

    @Test
    public void changedMtimeIsReread() throws Exception {
        write(A);
        JsonNode first = get();
        FileTime t = Files.getLastModifiedTime(file);

        write("{\"templateName\":\"B\"}");
        Files.setLastModifiedTime(file, FileTime.fromMillis(t.toMillis() + TimeUnit.SECONDS.toMillis(10)));
        JsonNode second = get();

        assertNotSame(first, second);
        assertEquals("B", name(second));
    }

    @Test
    public void sizeChangeWithSameMtimeIsReread() throws Exception {
        write(A);
        FileTime t = Files.getLastModifiedTime(file);
        get();

        write("{\"templateName\":\"BB\"}");
        Files.setLastModifiedTime(file, t);

        assertEquals("BB", name(get()));
    }

    @Test
    public void fileReplacedByRenameWithSameMtimeAndSizeIsReread() throws Exception {
        write(A);
        // Only a file key (on Unix, the inode) can tell the two files apart. Windows has none.
        assumeNotNull(Files.readAttributes(file, BasicFileAttributes.class).fileKey());
        FileTime t = Files.getLastModifiedTime(file);
        get();

        // As editors and package installs do: write a new file, then rename it over the old one.
        Path replacement = tempFolder.getRoot().toPath().resolve("menu-template.json.tmp");
        Files.write(replacement, "{\"templateName\":\"Z\"}".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(replacement, t);
        Files.move(replacement, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

        assertEquals("Z", name(get()));
    }

    @Test
    public void missingFileReturnsNullAndIsRereadWhenRestored() throws Exception {
        write(A);
        FileTime t = Files.getLastModifiedTime(file);
        get();

        Files.delete(file);
        assertNull(get());

        // Same size and same modified time as the first file: only a forgotten entry reads the new content.
        write("{\"templateName\":\"Z\"}");
        Files.setLastModifiedTime(file, t);

        assertEquals("Z", name(get()));
    }

    @Test
    public void invalidFileReturnsNullAndFixIsRead() throws Exception {
        write("{not json");
        assertNull(get());

        write(A);

        assertEquals("A", name(get()));
    }

    @Test
    public void emptyAndNonObjectFilesAreRejected() throws Exception {
        write("");
        assertNull(get());

        write("[]");
        assertNull(get());
    }

    @Test
    public void jsonThatIsNotAMenuIsRejected() throws Exception {
        write("{\"menus\":\"x\"}");

        assertNull(get());
    }

    @Test
    public void failureIsLoggedOncePerChange() throws Exception {
        write("{not json");
        get();
        get();
        get();
        assertEquals(1, warnings());

        write("{still not json}");
        get();
        get();
        assertEquals(2, warnings());

        Files.delete(file);
        get();
        get();
        assertEquals(3, warnings());

        write(A);
        assertNotNull(get());
        assertEquals(3, warnings());

        Files.delete(file);
        get();
        assertEquals(4, warnings());
    }

    @Test
    public void unreadableFileIsRereadAfterPermissionFix() throws Exception {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        write(A);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        // root can read the file anyway.
        assumeFalse(Files.isReadable(file));

        assertNull(get());
        assertNull(get());
        assertEquals(1, warnings());

        // chmod changes no modified time, size or inode.
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));

        assertEquals("A", name(get()));
    }

    @Test
    public void nullPathKeepsTheFirstError() {
        NullPointerException e = assertThrows(NullPointerException.class, () -> cache.get(null));

        assertEquals("path", e.getMessage());
    }
}
