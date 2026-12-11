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
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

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
        cache = new MenuTemplateCache(new ObjectMapper());
        file = tempFolder.getRoot().toPath().resolve("menu-template.json");
    }

    private void write(String json) throws IOException {
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode get() throws IOException {
        return cache.get(file.toString());
    }

    private static String name(JsonNode tree) {
        return tree.get("templateName").asText();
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
    public void missingFileThrowsAndEvicts() throws Exception {
        write(A);
        FileTime t = Files.getLastModifiedTime(file);
        get();

        Files.delete(file);
        assertThrows(IOException.class, this::get);

        // Same size and same modified time as the first file: only an evicted entry reads the new content.
        write("{\"templateName\":\"Z\"}");
        Files.setLastModifiedTime(file, t);

        assertEquals("Z", name(get()));
    }

    @Test
    public void invalidFileThrowsAndIsNotCached() throws Exception {
        write("{not json");
        assertThrows(IOException.class, this::get);

        write(A);

        assertEquals("A", name(get()));
    }

    @Test
    public void emptyAndNonObjectFilesAreRejected() throws Exception {
        write("");
        assertThrows(IOException.class, this::get);

        write("[]");
        assertThrows(IOException.class, this::get);
    }
}
