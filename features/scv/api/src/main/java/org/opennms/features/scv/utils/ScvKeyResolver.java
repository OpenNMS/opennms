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
package org.opennms.features.scv.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the key that protects the SCV keystore.
 * <p>
 * The key comes from the first of these sources that is available:
 * </p>
 * <ol>
 *   <li>the file that {@link ScvUtils#KEY_FILE_PROPERTY} points to,</li>
 *   <li>the file {@value #KEY_FILE_NAME} in the directory of the keystore,</li>
 *   <li>the property {@link ScvUtils#KEYSTORE_KEY_PROPERTY},</li>
 *   <li>the default key, when a keystore file exists.</li>
 * </ol>
 * <p>
 * When none is available, there is no key yet. The vault then creates the key file
 * when it writes the keystore for the first time.
 * </p>
 */
public final class ScvKeyResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ScvKeyResolver.class);

    public static final String DEFAULT_KEY = "QqSezYvBtk2gzrdpggMHvt5fJGWCdkRw";
    public static final String KEY_FILE_NAME = "scv.key";

    private static final int KEY_LENGTH_IN_BYTES = 32;
    private static final Set<PosixFilePermission> OWNER_READ_WRITE =
            EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final Set<PosixFilePermission> OWNER_READ = EnumSet.of(PosixFilePermission.OWNER_READ);

    /** Identifiers of the warnings that this process has logged. Each warning is logged one time. */
    private static final Set<String> LOGGED_WARNINGS = ConcurrentHashMap.newKeySet();

    public enum Source {
        /** The file that {@link ScvUtils#KEY_FILE_PROPERTY} points to. */
        CONFIGURED_KEY_FILE,
        /** The file {@value ScvKeyResolver#KEY_FILE_NAME} in the directory of the keystore. */
        KEY_FILE,
        /** The property {@link ScvUtils#KEYSTORE_KEY_PROPERTY}. */
        PROPERTY,
        /** The default key. */
        DEFAULT_KEY,
        /** No key exists yet. */
        NONE
    }

    public static final class ResolvedKey {
        private final Source source;
        private final String key;
        private final Path keyFile;

        private ResolvedKey(final Source source, final String key, final Path keyFile) {
            this.source = source;
            this.key = key;
            this.keyFile = keyFile;
        }

        public Source getSource() {
            return source;
        }

        /** @return the key, or {@code null} when the source is {@link Source#NONE} */
        public String getKey() {
            return key;
        }

        /** @return the file that contains the key, or the file that will contain a new key */
        public Path getKeyFile() {
            return keyFile;
        }

        public boolean isFromKeyFile() {
            return source == Source.CONFIGURED_KEY_FILE || source == Source.KEY_FILE;
        }
    }

    private ScvKeyResolver() {
    }

    /**
     * @param keystoreFile the keystore file, which does not have to exist
     * @param scvProperties the SCV properties, see {@link ScvUtils#loadScvProperties(String)}
     * @throws IllegalStateException when a key file is configured or present, but is not readable or is empty
     */
    public static ResolvedKey resolve(final Path keystoreFile, final Properties scvProperties) {
        Objects.requireNonNull(keystoreFile);
        Objects.requireNonNull(scvProperties);

        final String configuredKeyFile = scvProperties.getProperty(ScvUtils.KEY_FILE_PROPERTY);
        final String propertyKey = scvProperties.getProperty(ScvUtils.KEYSTORE_KEY_PROPERTY);
        final boolean hasPropertyKey = propertyKey != null && !propertyKey.isEmpty();

        if (configuredKeyFile != null && !configuredKeyFile.trim().isEmpty()) {
            final Path keyFile = Paths.get(configuredKeyFile.trim());
            final String key = readKeyFile(keyFile);
            if (hasPropertyKey) {
                warnThatPropertyHasNoEffect(keyFile);
            }
            return new ResolvedKey(Source.CONFIGURED_KEY_FILE, key, keyFile);
        }

        final Path keyFile = defaultKeyFile(keystoreFile);
        if (Files.exists(keyFile)) {
            final String key = readKeyFile(keyFile);
            if (hasPropertyKey) {
                warnThatPropertyHasNoEffect(keyFile);
            }
            return new ResolvedKey(Source.KEY_FILE, key, keyFile);
        }

        if (hasPropertyKey) {
            warnOnce("deprecated-property", "The property {} is deprecated. Run 'scvcli rekey' to move the SCV key to the file {}.",
                    ScvUtils.KEYSTORE_KEY_PROPERTY, keyFile);
            return new ResolvedKey(Source.PROPERTY, propertyKey, keyFile);
        }

        if (Files.exists(keystoreFile)) {
            warnOnce("default-key", "The SCV keystore {} uses the default key. Run 'scvcli rekey' to give it a new key.", keystoreFile);
            return new ResolvedKey(Source.DEFAULT_KEY, DEFAULT_KEY, keyFile);
        }

        return new ResolvedKey(Source.NONE, null, keyFile);
    }

    /** @return the file {@value #KEY_FILE_NAME} in the directory of the keystore */
    public static Path defaultKeyFile(final Path keystoreFile) {
        return keystoreFile.toAbsolutePath().resolveSibling(KEY_FILE_NAME);
    }

    /**
     * @return the key in the file, without leading and trailing white space
     * @throws IllegalStateException when the file is not readable or is empty
     */
    public static String readKeyFile(final Path keyFile) {
        final String key;
        try {
            key = new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
        } catch (final IOException e) {
            throw new IllegalStateException("Cannot read the SCV key file " + keyFile + ".", e);
        }
        if (key.isEmpty()) {
            throw new IllegalStateException("The SCV key file " + keyFile + " is empty.");
        }
        return key;
    }

    /** @return a new random key */
    public static String generateKey() {
        final byte[] bytes = new byte[KEY_LENGTH_IN_BYTES];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * Creates the key file with a new random key. When the file exists, the key in the file stays.
     *
     * @return the key in the file
     * @throws IllegalStateException when the file cannot be created
     */
    public static String createKeyFile(final Path keyFile) {
        if (Files.exists(keyFile)) {
            return readKeyFile(keyFile);
        }
        final String key = generateKey();
        try {
            write(keyFile, key, false);
        } catch (final FileAlreadyExistsException e) {
            return readKeyFile(keyFile);
        } catch (final IOException e) {
            throw new IllegalStateException("Cannot create the SCV key file " + keyFile + ".", e);
        }
        LOG.info("Created the SCV key file {}.", keyFile);
        return key;
    }

    /**
     * Writes the key to the key file. A key file that exists is replaced.
     *
     * @throws IllegalStateException when the file cannot be written
     */
    public static void writeKeyFile(final Path keyFile, final String key) {
        try {
            write(keyFile, key, true);
        } catch (final IOException e) {
            throw new IllegalStateException("Cannot write the SCV key file " + keyFile + ".", e);
        }
    }

    /**
     * Writes the key to a temporary file in the same directory and moves that file to the key file,
     * so that a reader never sees a partial key. Only the owner can read the key file.
     */
    private static void write(final Path keyFile, final String key, final boolean replace) throws IOException {
        final Path directory = keyFile.toAbsolutePath().getParent();
        final boolean posix = Files.getFileStore(directory).supportsFileAttributeView("posix");
        final Path temporaryFile = Files.createTempFile(directory, KEY_FILE_NAME, ".tmp");
        try {
            if (posix) {
                Files.setPosixFilePermissions(temporaryFile, OWNER_READ_WRITE);
            }
            Files.write(temporaryFile, (key + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
            if (posix) {
                Files.setPosixFilePermissions(temporaryFile, OWNER_READ);
            }
            if (replace) {
                Files.move(temporaryFile, keyFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(temporaryFile, keyFile);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    private static void warnThatPropertyHasNoEffect(final Path keyFile) {
        warnOnce("property-has-no-effect", "The SCV key comes from the file {}. The property {} has no effect. Remove the property.",
                keyFile, ScvUtils.KEYSTORE_KEY_PROPERTY);
    }

    private static void warnOnce(final String id, final String message, final Object... arguments) {
        if (LOGGED_WARNINGS.add(id)) {
            LOG.warn(message, arguments);
        }
    }
}
