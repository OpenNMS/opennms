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
package org.opennms.upgrade.implementations;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

import org.opennms.core.utils.ConfigFileConstants;
import org.opennms.features.scv.jceks.JCEKSSecureCredentialsVault;
import org.opennms.features.scv.utils.ScvKeyResolver;
import org.opennms.features.scv.utils.ScvUtils;
import org.opennms.upgrade.api.AbstractOnmsUpgrade;
import org.opennms.upgrade.api.OnmsUpgradeException;

/**
 * Moves the key of the SCV keystore to the key file.
 * <ul>
 *   <li>A keystore that uses the default key gets a new random key.</li>
 *   <li>A key from the property {@link ScvUtils#KEYSTORE_KEY_PROPERTY} in a file in {@code etc} moves to the key file.
 *       The property is then removed from the files in {@code etc/opennms.properties.d}.</li>
 * </ul>
 * <p>The task acts on the state of the keystore, thus it runs with each installation.</p>
 */
public class ScvKeyFileMigratorOffline extends AbstractOnmsUpgrade {

    private static final String PROPERTY_NAME = ScvUtils.KEYSTORE_KEY_PROPERTY;

    private final Path etcDir;

    public ScvKeyFileMigratorOffline() throws OnmsUpgradeException {
        super();
        this.etcDir = Path.of(ConfigFileConstants.getHome(), "etc");
    }

    @Override
    public int getOrder() {
        return 21;
    }

    @Override
    public String getDescription() {
        return "Moves the key of the SCV keystore to the file etc/scv.key and replaces the default key, see NMS-20713";
    }

    @Override
    public boolean requiresOnmsRunning() {
        return false;
    }

    @Override
    public boolean runOnlyOnce() {
        return false;
    }

    @Override
    public void preExecute() throws OnmsUpgradeException {
    }

    @Override
    public void postExecute() throws OnmsUpgradeException {
    }

    @Override
    public void rollback() throws OnmsUpgradeException {
    }

    @Override
    public void execute() throws OnmsUpgradeException {
        final Properties scvProperties = ScvUtils.loadScvProperties(ConfigFileConstants.getHome());
        final JCEKSSecureCredentialsVault vault;
        try {
            vault = JCEKSSecureCredentialsVault.open(etcDir.resolve("scv.jce").toString(), false, scvProperties);
        } catch (RuntimeException e) {
            throw new OnmsUpgradeException("Can't open the SCV keystore: " + e.getMessage(), e);
        }

        if (!vault.getKeystoreFile().isFile()) {
            log("No SCV keystore exists. Nothing to do.\n");
            return;
        }

        final boolean keyIsFromProperty = vault.getKeySource() == ScvKeyResolver.Source.PROPERTY;

        if (vault.isDefaultKeyInUse()) {
            if (!Files.isWritable(vault.getKeystoreFile().toPath())) {
                log("Warning: the SCV keystore %s uses the default key, but it is read-only. It keeps the default key.\n", vault.getKeystoreFile());
                return;
            }
            try {
                vault.rekey();
            } catch (RuntimeException e) {
                throw new OnmsUpgradeException("Can't give a new key to the SCV keystore: " + e.getMessage(), e);
            }
            log("The SCV keystore %s used the default key. It has a new key in the file %s.\n", vault.getKeystoreFile(), vault.getKeyFile());
            if (keyIsFromProperty) {
                removePropertyFromFiles();
            }
            return;
        }

        if (!keyIsFromProperty) {
            log("The key of the SCV keystore is in a key file. Nothing to do.\n");
            return;
        }

        final String key = scvProperties.getProperty(PROPERTY_NAME);
        if (!isInFileInEtc(key)) {
            log("The key of the SCV keystore comes from a JVM option. Nothing to do.\n");
            return;
        }

        try {
            ScvKeyResolver.writeKeyFile(vault.getKeyFile(), key);
        } catch (RuntimeException e) {
            throw new OnmsUpgradeException(e.getMessage(), e);
        }
        log("The key of the SCV keystore is now in the file %s. The keystore did not change.\n", vault.getKeyFile());
        removePropertyFromFiles();
    }

    private List<Path> getPropertiesDFiles() throws OnmsUpgradeException {
        final List<Path> files = new ArrayList<>();
        final Path propertiesD = etcDir.resolve(ScvUtils.OPENNMS_PROPERTIES_D_NAME);
        if (Files.isDirectory(propertiesD)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(propertiesD, "*.properties")) {
                stream.forEach(files::add);
            } catch (IOException e) {
                throw new OnmsUpgradeException("Can't list the files in " + propertiesD, e);
            }
        }
        return files;
    }

    private boolean isInFileInEtc(final String key) throws OnmsUpgradeException {
        final List<Path> files = getPropertiesDFiles();
        files.add(etcDir.resolve(ScvUtils.OPENNMS_PROPERTIES_NAME));
        for (final Path file : files) {
            if (!Files.isRegularFile(file)) {
                continue;
            }
            final Properties properties = new Properties();
            try (InputStream is = Files.newInputStream(file)) {
                properties.load(is);
            } catch (IOException e) {
                throw new OnmsUpgradeException("Can't read " + file, e);
            }
            if (key.equals(properties.getProperty(PROPERTY_NAME))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes the property from each file in {@code etc/opennms.properties.d}. A file that then contains
     * no property is deleted. No backup is made, because it would contain the key.
     */
    private void removePropertyFromFiles() throws OnmsUpgradeException {
        for (final Path file : getPropertiesDFiles()) {
            try {
                final String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                final Properties properties = load(content);
                if (!properties.containsKey(PROPERTY_NAME)) {
                    continue;
                }

                final Optional<String> newContent = withoutProperty(content, PROPERTY_NAME);
                if (newContent.isEmpty() || load(newContent.get()).containsKey(PROPERTY_NAME)) {
                    log("Warning: can't remove the property %s from %s. Remove it manually. The key file has priority.\n", PROPERTY_NAME, file);
                } else if (load(newContent.get()).isEmpty()) {
                    Files.delete(file);
                    log("Deleted %s, which contained only the property %s.\n", file, PROPERTY_NAME);
                } else {
                    Files.write(file, newContent.get().getBytes(StandardCharsets.ISO_8859_1));
                    log("Removed the property %s from %s.\n", PROPERTY_NAME, file);
                }
            } catch (IOException e) {
                log("Warning: can't remove the property %s from %s because: %s. Remove it manually. The key file has priority.\n",
                        PROPERTY_NAME, file, e.getMessage());
            }
        }
    }

    private static Properties load(final String content) throws IOException {
        final Properties properties = new Properties();
        properties.load(new StringReader(content));
        return properties;
    }

    /**
     * Removes the lines that set the property. Other lines, comments and line ends stay as they are.
     *
     * @return the content without the property, or empty when a value of the property continues on a second line
     */
    static Optional<String> withoutProperty(final String content, final String name) {
        final StringBuilder kept = new StringBuilder();
        boolean inContinuation = false;
        int start = 0;
        while (start < content.length()) {
            int end = content.indexOf('\n', start);
            end = end == -1 ? content.length() : end + 1;
            final String lineWithEnd = content.substring(start, end);
            start = end;

            final String line = lineWithEnd.replaceAll("[\r\n]+$", "");
            final boolean continues = endsWithContinuation(line, inContinuation);
            if (!inContinuation && setsProperty(line, name)) {
                if (continues) {
                    return Optional.empty();
                }
            } else {
                kept.append(lineWithEnd);
            }
            inContinuation = continues;
        }
        return Optional.of(kept.toString());
    }

    private static boolean setsProperty(final String line, final String name) {
        final String entry = line.stripLeading();
        if (!entry.startsWith(name)) {
            return false;
        }
        return entry.length() == name.length() || "=: \t\f".indexOf(entry.charAt(name.length())) != -1;
    }

    /** A line continues on the next line when it ends with an odd number of backslashes. Comments and blank lines do not continue. */
    private static boolean endsWithContinuation(final String line, final boolean inContinuation) {
        if (!inContinuation) {
            final String entry = line.stripLeading();
            if (entry.isEmpty() || entry.startsWith("#") || entry.startsWith("!")) {
                return false;
            }
        }
        int backslashes = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }
}
