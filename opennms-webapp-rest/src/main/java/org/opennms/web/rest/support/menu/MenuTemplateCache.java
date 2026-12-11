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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Keeps the parsed menu template, so that it is not read and parsed for each request: the side menu
 * asks for it on every page load. The file is read again only when its modified time or size changes.
 * There is no expiry, because the file normally changes only on upgrade, and an edit must show on the
 * next page load. A file that cannot be read or parsed is never cached.
 */
final class MenuTemplateCache {
    private record Entry(FileTime lastModified, long size, JsonNode tree) {
    }

    private final ObjectMapper mapper;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    MenuTemplateCache(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * The parsed template at this path. Callers must not change the returned tree: it is shared.
     *
     * @throws IOException when the file is missing, cannot be read or parsed, or is not a JSON object.
     *         Any cached tree for the path is dropped first.
     */
    JsonNode get(String path) throws IOException {
        try {
            final Path file = Path.of(path);
            final BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            final Entry cached = cache.get(path);

            if (cached != null && cached.lastModified().equals(attrs.lastModifiedTime()) && cached.size() == attrs.size()) {
                return cached.tree();
            }

            final JsonNode tree;
            try (InputStream in = Files.newInputStream(file)) {
                tree = mapper.readTree(in);
            }

            if (tree == null || !tree.isObject()) {
                throw new IOException("the menu template is not a JSON object");
            }

            cache.put(path, new Entry(attrs.lastModifiedTime(), attrs.size(), tree));
            return tree;
        } catch (IOException | RuntimeException e) {
            cache.remove(path);
            throw e;
        }
    }
}
