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
package org.opennms.features.scv.jceks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Map;
import java.util.Properties;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.features.scv.api.Credentials;
import org.opennms.features.scv.api.SecureCredentialsVault.KeyStoreType;
import org.opennms.features.scv.utils.ScvKeyResolver;
import org.opennms.features.scv.utils.ScvUtils;

public class ScvKeyFileTest {

    private static final Credentials HTTP = new Credentials("adm1n", "p@ssw0rd", Map.of("token", "t0ken"));
    private static final Credentials BROKER = new Credentials("broker", "s3cret");

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File keystoreFile;
    private Path keyFile;
    private Properties scvProperties;

    @Before
    public void setUp() {
        keystoreFile = new File(tempFolder.getRoot(), "scv.jce");
        keyFile = tempFolder.getRoot().toPath().resolve(ScvKeyResolver.KEY_FILE_NAME);
        scvProperties = new Properties();
    }

    private JCEKSSecureCredentialsVault open() {
        return JCEKSSecureCredentialsVault.open(keystoreFile.getAbsolutePath(), false, scvProperties);
    }

    private JCEKSSecureCredentialsVault openWithKey(final String key) {
        return new JCEKSSecureCredentialsVault(keystoreFile.getAbsolutePath(), key);
    }

    private String keyInFile() throws IOException {
        return new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
    }

    @Test
    public void firstWriteCreatesTheKeyFile() throws IOException {
        final JCEKSSecureCredentialsVault scv = open();
        assertEquals(ScvKeyResolver.Source.NONE, scv.getKeySource());
        assertFalse(Files.exists(keyFile));

        scv.setCredentials("http", HTTP);

        assertTrue(Files.exists(keyFile));
        assertEquals(ScvKeyResolver.Source.KEY_FILE, scv.getKeySource());
        assertFalse(scv.isDefaultKeyInUse());
        assertEquals(HTTP, open().getCredentials("http"));
        assertEquals(HTTP, openWithKey(keyInFile()).getCredentials("http"));
        assertThrows(RuntimeException.class, () -> openWithKey(ScvKeyResolver.DEFAULT_KEY));
    }

    @Test
    public void onlyTheOwnerCanReadTheKeyFile() throws IOException {
        assumeTrue(Files.getFileStore(tempFolder.getRoot().toPath()).supportsFileAttributeView("posix"));

        open().setCredentials("http", HTTP);

        assertEquals(EnumSet.of(PosixFilePermission.OWNER_READ), Files.getPosixFilePermissions(keyFile));
    }

    @Test
    public void readAccessCreatesNoKeyFile() {
        final JCEKSSecureCredentialsVault scv = open();

        assertNull(scv.getCredentials("http"));
        assertTrue(scv.getAliases().isEmpty());
        assertTrue(scv.getAllCredentials().isEmpty());

        assertFalse(Files.exists(keyFile));
        assertFalse(keystoreFile.exists());
    }

    @Test
    public void keystoreWithoutKeyFileUsesTheDefaultKey() {
        openWithKey(ScvKeyResolver.DEFAULT_KEY).setCredentials("http", HTTP);

        final JCEKSSecureCredentialsVault scv = open();

        assertEquals(ScvKeyResolver.Source.DEFAULT_KEY, scv.getKeySource());
        assertTrue(scv.isDefaultKeyInUse());
        assertEquals(HTTP, scv.getCredentials("http"));

        scv.setCredentials("broker", BROKER);
        assertFalse(Files.exists(keyFile));
        assertEquals(BROKER, openWithKey(ScvKeyResolver.DEFAULT_KEY).getCredentials("broker"));
    }

    @Test
    public void propertyGivesTheKeyWhenThereIsNoKeyFile() {
        scvProperties.setProperty(ScvUtils.KEYSTORE_KEY_PROPERTY, "testing123");

        final JCEKSSecureCredentialsVault scv = open();
        scv.setCredentials("http", HTTP);

        assertEquals(ScvKeyResolver.Source.PROPERTY, scv.getKeySource());
        assertFalse(Files.exists(keyFile));
        assertEquals(HTTP, openWithKey("testing123").getCredentials("http"));
    }

    @Test
    public void keyFileHasPriorityOverTheProperty() throws IOException {
        open().setCredentials("http", HTTP);
        scvProperties.setProperty(ScvUtils.KEYSTORE_KEY_PROPERTY, "testing123");

        final JCEKSSecureCredentialsVault scv = open();

        assertEquals(ScvKeyResolver.Source.KEY_FILE, scv.getKeySource());
        assertEquals(HTTP, scv.getCredentials("http"));
    }

    @Test
    public void keyFileCanHaveWhiteSpaceAroundTheKey() throws IOException {
        openWithKey("testing123").setCredentials("http", HTTP);
        Files.write(keyFile, "  testing123 \r\n\n".getBytes(StandardCharsets.UTF_8));

        assertEquals(HTTP, open().getCredentials("http"));
    }

    @Test
    public void configuredKeyFileGivesTheKey() throws IOException {
        final Path configuredKeyFile = tempFolder.newFolder("secrets").toPath().resolve("vault.key");
        Files.write(configuredKeyFile, "testing123\n".getBytes(StandardCharsets.UTF_8));
        scvProperties.setProperty(ScvUtils.KEY_FILE_PROPERTY, configuredKeyFile.toString());

        final JCEKSSecureCredentialsVault scv = open();
        scv.setCredentials("http", HTTP);

        assertEquals(ScvKeyResolver.Source.CONFIGURED_KEY_FILE, scv.getKeySource());
        assertFalse(Files.exists(keyFile));
        assertEquals(HTTP, openWithKey("testing123").getCredentials("http"));
    }

    @Test
    public void missingConfiguredKeyFileFails() throws IOException {
        final Path configuredKeyFile = tempFolder.getRoot().toPath().resolve("missing.key");
        scvProperties.setProperty(ScvUtils.KEY_FILE_PROPERTY, configuredKeyFile.toString());
        scvProperties.setProperty(ScvUtils.KEYSTORE_KEY_PROPERTY, "testing123");

        final IllegalStateException e = assertThrows(IllegalStateException.class, this::open);

        assertTrue(e.getMessage(), e.getMessage().contains(configuredKeyFile.toString()));
        assertFalse(Files.exists(configuredKeyFile));
        assertFalse(Files.exists(keyFile));
    }

    @Test
    public void emptyKeyFileFails() throws IOException {
        Files.write(keyFile, "\n".getBytes(StandardCharsets.UTF_8));

        assertThrows(IllegalStateException.class, this::open);
    }

    @Test
    public void defaultKeyOpensTheKeystoreWhenTheKeyFileDoesNot() throws IOException {
        openWithKey(ScvKeyResolver.DEFAULT_KEY).setCredentials("http", HTTP);
        Files.write(keyFile, "a-key-for-a-different-keystore\n".getBytes(StandardCharsets.UTF_8));

        final JCEKSSecureCredentialsVault scv = open();

        assertTrue(scv.isDefaultKeyInUse());
        assertEquals(HTTP, scv.getCredentials("http"));
    }

    @Test
    public void wrongKeyFileFailsWhenTheDefaultKeyDoesNotOpenTheKeystore() throws IOException {
        openWithKey("testing123").setCredentials("http", HTTP);
        Files.write(keyFile, "a-key-for-a-different-keystore\n".getBytes(StandardCharsets.UTF_8));

        assertThrows(RuntimeException.class, this::open);
    }

    @Test
    public void rekeyReplacesTheDefaultKey() throws IOException {
        final JCEKSSecureCredentialsVault defaultKeyVault = openWithKey(ScvKeyResolver.DEFAULT_KEY);
        defaultKeyVault.setCredentials("http", HTTP);
        defaultKeyVault.setCredentials("broker", BROKER);

        final JCEKSSecureCredentialsVault scv = open();
        scv.rekey();

        assertFalse(scv.isDefaultKeyInUse());
        assertEquals(ScvKeyResolver.Source.KEY_FILE, scv.getKeySource());
        assertEquals(Map.of("http", HTTP, "broker", BROKER), scv.getAllCredentials());
        assertEquals(Map.of("http", HTTP, "broker", BROKER), open().getAllCredentials());
        assertEquals(Map.of("http", HTTP, "broker", BROKER), openWithKey(keyInFile()).getAllCredentials());
        assertThrows(RuntimeException.class, () -> openWithKey(ScvKeyResolver.DEFAULT_KEY));
        assertEquals("only the keystore and the key file stay", 2, tempFolder.getRoot().list().length);

        scv.setCredentials("http", BROKER);
        assertEquals(BROKER, open().getCredentials("http"));
    }

    @Test
    public void rekeyReplacesTheKeyInTheKeyFile() throws IOException {
        open().setCredentials("http", HTTP);
        final String firstKey = keyInFile();

        open().rekey();

        assertNotEquals(firstKey, keyInFile());
        assertEquals(HTTP, open().getCredentials("http"));
        assertThrows(RuntimeException.class, () -> openWithKey(firstKey));
    }

    @Test
    public void rekeyMovesAPropertyKeyToTheKeyFile() throws IOException {
        scvProperties.setProperty(ScvUtils.KEYSTORE_KEY_PROPERTY, "testing123");
        open().setCredentials("http", HTTP);

        open().rekey();

        final JCEKSSecureCredentialsVault scv = open();
        assertEquals(ScvKeyResolver.Source.KEY_FILE, scv.getKeySource());
        assertEquals(HTTP, scv.getCredentials("http"));
        assertThrows(RuntimeException.class, () -> openWithKey("testing123"));
    }

    @Test
    public void rekeyWritesTheConfiguredKeyFile() throws IOException {
        final Path configuredKeyFile = tempFolder.newFolder("secrets").toPath().resolve("vault.key");
        Files.write(configuredKeyFile, "testing123\n".getBytes(StandardCharsets.UTF_8));
        scvProperties.setProperty(ScvUtils.KEY_FILE_PROPERTY, configuredKeyFile.toString());
        open().setCredentials("http", HTTP);

        open().rekey();

        assertFalse(Files.exists(keyFile));
        assertNotEquals("testing123", new String(Files.readAllBytes(configuredKeyFile), StandardCharsets.UTF_8).trim());
        assertEquals(HTTP, open().getCredentials("http"));
    }

    @Test
    public void rekeyWorksForPkcs12() throws IOException {
        scvProperties.setProperty(ScvUtils.SCV_KEYSTORE_TYPE_PROPERTY, KeyStoreType.PKCS12.toString());
        final JCEKSSecureCredentialsVault scv = open();
        scv.setCredentials("http", HTTP);
        assertEquals("scv.pk12", scv.getKeystoreFile().getName());

        open().rekey();

        assertEquals(HTTP, open().getCredentials("http"));
    }

    @Test
    public void rekeyKeepsAReadOnlyKeystore() throws IOException {
        openWithKey(ScvKeyResolver.DEFAULT_KEY).setCredentials("http", HTTP);
        assertTrue(keystoreFile.setWritable(false));
        // A user with all privileges can write a read-only file.
        assumeFalse(Files.isWritable(keystoreFile.toPath()));

        final IllegalStateException e = assertThrows(IllegalStateException.class, () -> open().rekey());

        assertTrue(e.getMessage(), e.getMessage().contains("read-only"));
        assertFalse(Files.exists(keyFile));
        assertEquals(HTTP, openWithKey(ScvKeyResolver.DEFAULT_KEY).getCredentials("http"));
    }

    @Test
    public void rekeyFailsWithoutAKeystore() {
        assertThrows(IllegalStateException.class, () -> open().rekey());

        assertFalse(Files.exists(keyFile));
    }
}
