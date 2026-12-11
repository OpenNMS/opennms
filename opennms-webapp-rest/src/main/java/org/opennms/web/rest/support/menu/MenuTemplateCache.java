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
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.opennms.web.rest.support.menu.model.MainMenu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Keeps the parsed menu template, so that it is not read and parsed for each request: the side menu
 * asks for it on every page load. The file is read again only when it changes: a different modified
 * time, size or file key (on Unix, the inode, which changes when a new file is renamed over the old one).
 * There is no expiry, because the file normally changes only on upgrade, and an edit must show on the
 * next page load.
 *
 * A file that cannot be read, is not a JSON object, or does not map to {@link MainMenu} gives null.
 * Bad content is not read again until the file changes. A file that cannot be found or read is tried
 * again on each request, because a fix such as chmod does not change the modified time, size or file key.
 * Each failure is logged as a warning once, not on each request.
 */
final class MenuTemplateCache {
    private static final Logger LOG = LoggerFactory.getLogger(MenuTemplateCache.class);

    /** What identifies one version of the file. fileKey can be null (e.g. on Windows). */
    private record FileState(FileTime lastModified, long size, Object fileKey) {
    }

    /**
     * A read of one file version: the tree, or the error when it failed. state is null when the
     * failure was not caused by the content (file not found, no permission, other I/O error): such an
     * entry never matches, so the next request tries again.
     */
    private record Entry(FileState state, JsonNode tree, String error) {
    }

    private final ObjectMapper mapper;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    MenuTemplateCache(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * The parsed template at this path, or null when it cannot be used. Callers must not change the
     * returned tree: it is shared.
     */
    JsonNode get(String path) {
        Objects.requireNonNull(path, "path");

        final Path file;
        final FileState state;
        try {
            file = Path.of(path);
            final BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            state = new FileState(attrs.lastModifiedTime(), attrs.size(), attrs.fileKey());
        } catch (IOException | RuntimeException e) {
            return fail(path, null, e);
        }

        final Entry cached = cache.get(path);
        if (cached != null && state.equals(cached.state())) {
            // null when this version of the file failed: that was already logged.
            return cached.tree();
        }

        final JsonNode tree;
        try (InputStream in = Files.newInputStream(file)) {
            tree = mapper.readTree(in);
        } catch (JsonProcessingException e) {
            // Bad content: remembered until the file changes.
            return fail(path, state, e);
        } catch (IOException | RuntimeException e) {
            // Not the content (e.g. no permission): tried again on the next request.
            return fail(path, null, e);
        }

        if (tree == null || !tree.isObject()) {
            return fail(path, state, new IllegalArgumentException("the menu template is not a JSON object"));
        }

        try {
            // Fails here, once, for a template that parses but is not a menu.
            mapper.treeToValue(tree, MainMenu.class);
        } catch (JsonProcessingException | RuntimeException e) {
            return fail(path, state, e);
        }

        cache.put(path, new Entry(state, tree, null));
        return tree;
    }

    private JsonNode fail(String path, FileState state, Exception e) {
        final Entry failed = new Entry(state, null, e.getClass().getName() + ": " + e.getMessage());
        final Entry previous = cache.put(path, failed);

        if (failed.equals(previous)) {
            LOG.debug("Unable to read menu template '{}' (unchanged since last warning): {}", path, e.getMessage());
        } else {
            LOG.warn("Unable to read menu template '{}': {}", path, e.getMessage(), e);
        }

        return null;
    }
}
