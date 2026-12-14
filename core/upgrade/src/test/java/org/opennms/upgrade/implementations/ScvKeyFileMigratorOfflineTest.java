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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.features.scv.api.Credentials;
import org.opennms.features.scv.jceks.JCEKSSecureCredentialsVault;
import org.opennms.features.scv.utils.ScvKeyResolver;
import org.opennms.features.scv.utils.ScvUtils;

public class ScvKeyFileMigratorOfflineTest {

    private static final String CUSTOM_KEY = "testing123";
    private static final String PROPERTY = ScvUtils.KEYSTORE_KEY_PROPERTY;
    private static final Credentials HTTP = new Credentials("adm1n", "p@ssw0rd", Map.of("token", "t0ken"));

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private Path etc;
    private Path propertiesD;
    private Path keystore;
    private Path keyFile;

    @Before
    public void setUp() throws IOException {
        clearScvSystemProperties();
        etc = temporaryFolder.newFolder("etc").toPath();
        propertiesD = Files.createDirectory(etc.resolve("opennms.properties.d"));
        keystore = etc.resolve("scv.jce");
        keyFile = etc.resolve("scv.key");
        Files.createFile(etc.resolve("opennms.properties"));
        Files.createFile(etc.resolve("rrd-configuration.properties"));
        System.setProperty("opennms.home", temporaryFolder.getRoot().getAbsolutePath());
    }

    @After
    public void tearDown() {
        clearScvSystemProperties();
    }

    private static void clearScvSystemProperties() {
        System.clearProperty(PROPERTY);
        System.clearProperty(ScvUtils.KEY_FILE_PROPERTY);
        System.clearProperty(ScvUtils.SCV_KEYSTORE_TYPE_PROPERTY);
    }

    private void createKeystore(final String key) {
        new JCEKSSecureCredentialsVault(keystore.toString(), key).setCredentials("http", HTTP);
    }

    private Credentials readWithResolvedKey() {
        final Properties scvProperties = ScvUtils.loadScvProperties(temporaryFolder.getRoot().getAbsolutePath());
        return JCEKSSecureCredentialsVault.open(keystore.toString(), false, scvProperties).getCredentials("http");
    }

    private Credentials readWithKey(final String key) {
        return new JCEKSSecureCredentialsVault(keystore.toString(), key).getCredentials("http");
    }

    private String keyInFile() throws IOException {
        return new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
    }

    private static void write(final Path file, final String content) throws IOException {
        Files.write(file, content.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String read(final Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
    }

    @Test
    public void defaultKeyIsReplaced() throws Exception {
        createKeystore(ScvKeyResolver.DEFAULT_KEY);

        new ScvKeyFileMigratorOffline().execute();

        assertTrue(Files.exists(keyFile));
        assertEquals(HTTP, readWithResolvedKey());
        assertEquals(HTTP, readWithKey(keyInFile()));
        assertThrows(RuntimeException.class, () -> readWithKey(ScvKeyResolver.DEFAULT_KEY));
    }

    @Test
    public void secondRunChangesNothing() throws Exception {
        createKeystore(ScvKeyResolver.DEFAULT_KEY);
        new ScvKeyFileMigratorOffline().execute();
        final byte[] keystoreAfterFirstRun = Files.readAllBytes(keystore);
        final String keyAfterFirstRun = keyInFile();

        new ScvKeyFileMigratorOffline().execute();

        assertArrayEquals(keystoreAfterFirstRun, Files.readAllBytes(keystore));
        assertEquals(keyAfterFirstRun, keyInFile());
    }

    @Test
    public void customKeyMovesToTheKeyFileAndTheFileWithOnlyTheKeyIsDeleted() throws Exception {
        createKeystore(CUSTOM_KEY);
        final byte[] keystoreBefore = Files.readAllBytes(keystore);
        final Path scvProperties = propertiesD.resolve("scv.properties");
        write(scvProperties, "# The key of the vault\n" + PROPERTY + "=" + CUSTOM_KEY + "\n");

        new ScvKeyFileMigratorOffline().execute();

        assertEquals(CUSTOM_KEY, keyInFile());
        assertArrayEquals(keystoreBefore, Files.readAllBytes(keystore));
        assertFalse(Files.exists(scvProperties));
        assertEquals(HTTP, readWithResolvedKey());
    }

    @Test
    public void otherPropertiesInTheSameFileStay() throws Exception {
        createKeystore(CUSTOM_KEY);
        final Path custom = propertiesD.resolve("custom.properties");
        write(custom, "# Vault\r\n"
                + ScvUtils.SCV_KEYSTORE_TYPE_PROPERTY + "=JCEKS\r\n"
                + "  " + PROPERTY + " = " + CUSTOM_KEY + "\r\n"
                + "org.opennms.example=a \\\r\n"
                + "    b\r\n");
        final Path second = propertiesD.resolve("second.properties");
        write(second, PROPERTY + ":" + CUSTOM_KEY + "\nother=1");

        new ScvKeyFileMigratorOffline().execute();

        assertEquals(CUSTOM_KEY, keyInFile());
        assertEquals("# Vault\r\n"
                + ScvUtils.SCV_KEYSTORE_TYPE_PROPERTY + "=JCEKS\r\n"
                + "org.opennms.example=a \\\r\n"
                + "    b\r\n", read(custom));
        assertEquals("other=1", read(second));
    }

    @Test
    public void propertyWithTheDefaultKeyGetsANewKey() throws Exception {
        createKeystore(ScvKeyResolver.DEFAULT_KEY);
        final Path scvProperties = propertiesD.resolve("scv.properties");
        write(scvProperties, PROPERTY + "=" + ScvKeyResolver.DEFAULT_KEY + "\n");

        new ScvKeyFileMigratorOffline().execute();

        assertNotEquals(ScvKeyResolver.DEFAULT_KEY, keyInFile());
        assertFalse(Files.exists(scvProperties));
        assertEquals(HTTP, readWithResolvedKey());
        assertThrows(RuntimeException.class, () -> readWithKey(ScvKeyResolver.DEFAULT_KEY));
    }

    @Test
    public void keyFromAJvmOptionStays() throws Exception {
        createKeystore(CUSTOM_KEY);
        final byte[] keystoreBefore = Files.readAllBytes(keystore);
        System.setProperty(PROPERTY, CUSTOM_KEY);

        new ScvKeyFileMigratorOffline().execute();

        assertFalse(Files.exists(keyFile));
        assertArrayEquals(keystoreBefore, Files.readAllBytes(keystore));
    }

    @Test
    public void keyInOpennmsPropertiesMovesToTheKeyFileAndTheFileStays() throws Exception {
        createKeystore(CUSTOM_KEY);
        final Path opennmsProperties = etc.resolve("opennms.properties");
        final String content = "a=b\n" + PROPERTY + "=" + CUSTOM_KEY + "\n";
        write(opennmsProperties, content);

        new ScvKeyFileMigratorOffline().execute();

        assertEquals(CUSTOM_KEY, keyInFile());
        assertEquals(content, read(opennmsProperties));
    }

    @Test
    public void propertyOnTwoLinesStaysInTheFile() throws Exception {
        createKeystore(CUSTOM_KEY);
        final Path scvProperties = propertiesD.resolve("scv.properties");
        final String content = PROPERTY + "=testing\\\n123\n";
        write(scvProperties, content);

        new ScvKeyFileMigratorOffline().execute();

        assertEquals(CUSTOM_KEY, keyInFile());
        assertEquals(content, read(scvProperties));
    }

    @Test
    public void keystoreWithAKeyFileStays() throws Exception {
        final Properties noProperties = new Properties();
        JCEKSSecureCredentialsVault.open(keystore.toString(), false, noProperties).setCredentials("http", HTTP);
        final byte[] keystoreBefore = Files.readAllBytes(keystore);
        final String keyBefore = keyInFile();

        new ScvKeyFileMigratorOffline().execute();

        assertArrayEquals(keystoreBefore, Files.readAllBytes(keystore));
        assertEquals(keyBefore, keyInFile());
    }

    @Test
    public void keystoreWithTheDefaultKeyAndADifferentKeyFileGetsANewKey() throws Exception {
        createKeystore(ScvKeyResolver.DEFAULT_KEY);
        write(keyFile, "a-key-for-a-different-keystore\n");

        new ScvKeyFileMigratorOffline().execute();

        assertNotEquals("a-key-for-a-different-keystore", keyInFile());
        assertEquals(HTTP, readWithResolvedKey());
        assertThrows(RuntimeException.class, () -> readWithKey(ScvKeyResolver.DEFAULT_KEY));
    }

    @Test
    public void installationWithoutAKeystoreGetsNoKeyFile() throws Exception {
        new ScvKeyFileMigratorOffline().execute();

        assertFalse(Files.exists(keyFile));
        assertFalse(Files.exists(keystore));
    }

    @Test
    public void readOnlyKeystoreKeepsTheDefaultKey() throws Exception {
        createKeystore(ScvKeyResolver.DEFAULT_KEY);
        assertTrue(keystore.toFile().setWritable(false));
        // A user with all privileges can write a read-only file.
        assumeFalse(Files.isWritable(keystore));

        new ScvKeyFileMigratorOffline().execute();

        assertFalse(Files.exists(keyFile));
        assertEquals(HTTP, readWithKey(ScvKeyResolver.DEFAULT_KEY));
    }

    @Test
    public void withoutPropertyKeepsCommentsAndContinuedValues() {
        final String content = "# " + PROPERTY + "=in-a-comment\n"
                + "first=1 \\\n"
                + PROPERTY + "=part-of-first\n"
                + PROPERTY + ".other=2\n"
                + PROPERTY + "=secret\n"
                + "last=3";

        assertEquals(Optional.of("# " + PROPERTY + "=in-a-comment\n"
                + "first=1 \\\n"
                + PROPERTY + "=part-of-first\n"
                + PROPERTY + ".other=2\n"
                + "last=3"), ScvKeyFileMigratorOffline.withoutProperty(content, PROPERTY));
    }

    @Test
    public void withoutPropertyGivesNoResultForAValueOnTwoLines() {
        assertEquals(Optional.empty(), ScvKeyFileMigratorOffline.withoutProperty(PROPERTY + "=a\\\nb\n", PROPERTY));
    }
}
