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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableEntryException;
import java.security.cert.CertificateException;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.apache.commons.codec.binary.Base64;
import org.opennms.core.fileutils.FileUpdateCallback;
import org.opennms.core.fileutils.FileUpdateWatcher;
import org.opennms.features.scv.api.Credentials;
import org.opennms.features.scv.api.SecureCredentialsVault;
import org.opennms.features.scv.utils.ScvKeyResolver;
import org.opennms.features.scv.utils.ScvUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.base.Throwables;
import com.google.common.collect.Sets;

/**
 * Java Keystore based credentials store
 *
 * @author jwhite
 */
public class JCEKSSecureCredentialsVault implements SecureCredentialsVault, FileUpdateCallback {

    public static final Logger LOG = LoggerFactory.getLogger(JCEKSSecureCredentialsVault.class);
    public static final String KEYSTORE_KEY_PROPERTY = ScvUtils.KEYSTORE_KEY_PROPERTY;
    public static final String DEFAULT_KEYSTORE_KEY = ScvKeyResolver.DEFAULT_KEY;
    private static final byte[] DEFAULT_SALT = {0x0, 0xd, 0xd, 0xb, 0xa, 0x1, 0x1};
    private static final int DEFAULT_ITERATION_COUNT = 16;
    private static final int DEFAULT_KEY_LENGTH = 4096;
    private final KeyStore m_keystore;
    private final File m_keystoreFile;
    /** The SCV properties that give the key, or {@code null} when the caller gave the key. */
    private final Properties m_scvProperties;
    /** The key, or {@code null} until the key file is created at the first write. */
    private char[] m_password;
    /** The file that contains the key, or that receives a new key. */
    private Path m_keyFile;
    private ScvKeyResolver.Source m_keySource;
    private final byte[] m_salt;
    private final int m_iterationCount;
    private final int m_keyLength;
    private final HashMap<String, Credentials> m_credentialsCache = new HashMap<>();
    private FileUpdateWatcher m_fileUpdateWatcher;
    private final AtomicBoolean m_fileUpdated = new AtomicBoolean(false);
    private long m_lastModified = System.currentTimeMillis();
    private final String m_keyStoreType;

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, boolean useWatcher)  {
        this(keystoreFile, password, useWatcher, DEFAULT_SALT);
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, boolean useWatcher, String keyStoreType)  {
        this(keystoreFile, password, useWatcher, DEFAULT_SALT, keyStoreType);
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password)  {
        this(keystoreFile, password, false, DEFAULT_SALT);
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, String keyStoreType)  {
        this(keystoreFile, password, false, keyStoreType);
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, boolean useWatcher, byte[] salt) {
        this(keystoreFile, password, useWatcher, salt, DEFAULT_ITERATION_COUNT, DEFAULT_KEY_LENGTH, KeyStoreType.JCEKS.toString());
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, boolean useWatcher, byte[] salt, String keyStoreType) {
        this(keystoreFile, password, useWatcher, salt, DEFAULT_ITERATION_COUNT, DEFAULT_KEY_LENGTH, keyStoreType);
    }

    public JCEKSSecureCredentialsVault(String keystoreFile, String password, boolean useWatcher, byte[] salt, int iterationCount, int keyLength, String keyStoreType) {
        this(keystoreFile, Objects.requireNonNull(password).toCharArray(), null, useWatcher, salt, iterationCount, keyLength, keyStoreType);
    }

    private JCEKSSecureCredentialsVault(String keystoreFile, char[] password, Properties scvProperties, boolean useWatcher, byte[] salt, int iterationCount, int keyLength, String keyStoreType) {
        m_password = password;
        m_scvProperties = scvProperties;
        m_salt = Objects.requireNonNull(salt);
        m_iterationCount = iterationCount;
        m_keyLength = keyLength;
        m_keyStoreType = getValidKeyStoreType(keyStoreType);
        m_keystoreFile = new File(getKeyStoreFileName(keystoreFile));
        m_keyFile = ScvKeyResolver.defaultKeyFile(m_keystoreFile.toPath());

        try {
            m_keystore = KeyStore.getInstance(m_keyStoreType);
            if (m_keystoreFile.isFile()) {
                LOG.info("Loading existing keystore from: {}", m_keystoreFile);
            } else {
                LOG.info("No existing keystore found at: {}. Using empty keystore.", m_keystoreFile);
            }
            openKeystore();

            // Enable watcher to load changes to keystore file that happens outside OpenNMS
            if (useWatcher) {
                createFileUpdateWatcher();
            }

        } catch (KeyStoreException | NoSuchAlgorithmException | CertificateException | IOException e) {
            throw Throwables.propagate(e);
        }
    }

    /**
     * Opens the vault with the key that {@link ScvKeyResolver} finds for the keystore file.
     * The SCV properties come from the system properties and from the properties files
     * in the {@code etc} directory of {@code opennms.home}.
     */
    public static JCEKSSecureCredentialsVault open(String keystoreFile, boolean useWatcher) {
        return open(keystoreFile, useWatcher, ScvUtils.loadScvProperties(System.getProperty("opennms.home")));
    }

    /**
     * Opens the vault with the key that {@link ScvKeyResolver} finds for the keystore file.
     *
     * @param scvProperties the SCV properties, see {@link ScvUtils#loadScvProperties(String)}
     */
    public static JCEKSSecureCredentialsVault open(String keystoreFile, boolean useWatcher, Properties scvProperties) {
        Objects.requireNonNull(scvProperties);
        return new JCEKSSecureCredentialsVault(keystoreFile, null, scvProperties, useWatcher, DEFAULT_SALT,
                DEFAULT_ITERATION_COUNT, DEFAULT_KEY_LENGTH, scvProperties.getProperty(ScvUtils.SCV_KEYSTORE_TYPE_PROPERTY));
    }

    /**
     * Finds the key, when the caller did not give it, and loads the keystore file with it.
     * When a key file does not open the keystore and the default key does, the default key is in use.
     */
    private void openKeystore() throws IOException, NoSuchAlgorithmException, CertificateException {
        if (m_scvProperties != null) {
            final ScvKeyResolver.ResolvedKey resolvedKey = ScvKeyResolver.resolve(m_keystoreFile.toPath(), m_scvProperties);
            m_password = resolvedKey.getKey() == null ? null : resolvedKey.getKey().toCharArray();
            m_keyFile = resolvedKey.getKeyFile();
            m_keySource = resolvedKey.getSource();
        }

        if (!m_keystoreFile.isFile()) {
            m_keystore.load(null, m_password);
            return;
        }

        try {
            loadKeystoreFile(m_password);
        } catch (IOException e) {
            if (m_keySource != ScvKeyResolver.Source.CONFIGURED_KEY_FILE && m_keySource != ScvKeyResolver.Source.KEY_FILE) {
                throw e;
            }
            final char[] defaultKey = ScvKeyResolver.DEFAULT_KEY.toCharArray();
            try {
                loadKeystoreFile(defaultKey);
            } catch (IOException defaultKeyException) {
                throw e;
            }
            LOG.warn("The key in the file {} does not open the keystore {}. The default key opens it and is in use. Run 'scvcli rekey' to give the keystore a new key.",
                    m_keyFile, m_keystoreFile);
            m_password = defaultKey;
        }
    }

    private void loadKeystoreFile(char[] password) throws IOException, NoSuchAlgorithmException, CertificateException {
        try (InputStream is = new FileInputStream(m_keystoreFile)) {
            m_keystore.load(is, password);
        }
    }

    /** Creates the key file when the vault has no key yet. Call this before a write to the keystore. */
    private void ensureKey() {
        if (m_password == null) {
            m_password = ScvKeyResolver.createKeyFile(m_keyFile).toCharArray();
            m_keySource = ScvKeyResolver.Source.KEY_FILE;
        }
    }

    /** @return the keystore file, which does not have to exist */
    public File getKeystoreFile() {
        return m_keystoreFile;
    }

    /** @return the file that contains the key, or that receives a new key */
    public Path getKeyFile() {
        return m_keyFile;
    }

    /** @return the source of the key, or {@code null} when the caller gave the key */
    public ScvKeyResolver.Source getKeySource() {
        return m_keySource;
    }

    /** @return {@code true} if a keystore file exists and the default key protects it */
    public boolean isDefaultKeyInUse() {
        synchronized (m_credentialsCache) {
            return m_keystoreFile.isFile() && m_password != null
                    && Arrays.equals(m_password, ScvKeyResolver.DEFAULT_KEY.toCharArray());
        }
    }

    private String getKeyStoreFileName(String keystoreFile) {
        String fileName = keystoreFile;

        if (KeyStoreType.PKCS12.toString().equals(m_keyStoreType)) {
            fileName = keystoreFile.replaceAll(".jce",".pk12");
        }

        return fileName;
    }

    private void createFileUpdateWatcher() {
        if (m_fileUpdateWatcher == null) {
            try {
                m_fileUpdateWatcher = new FileUpdateWatcher(m_keystoreFile.getAbsolutePath(), this, true);
            } catch (IOException e) {
                LOG.warn("Failed to create file update watcher", e);
            }
        }
    }

    private void loadCredentials() {
        synchronized (m_credentialsCache) {
            if (!m_credentialsCache.isEmpty() && !m_fileUpdated.get()) {
                return;
            }

            if (m_fileUpdated.get()) {
                m_fileUpdated.set(false);
                m_credentialsCache.clear();
            }

            try {
                m_credentialsCache.putAll(readCredentials(m_keystore, m_password));
            } catch (KeyStoreException | InvalidKeySpecException | NoSuchAlgorithmException | IOException | ClassNotFoundException | UnrecoverableEntryException e) {
                throw Throwables.propagate(e);
            }
        }
    }

    @Override
    public Credentials getCredentials(String alias) {
        loadCredentials();

        synchronized (m_credentialsCache) {
            return m_credentialsCache.get(alias);
        }
    }

    @Override
    public Map<String, Credentials> getAllCredentials() {
        loadCredentials();

        synchronized (m_credentialsCache) {
            return Collections.unmodifiableMap(m_credentialsCache);
        }
    }

    @Override
    public void setCredentials(String alias, Credentials credentials) {
        Objects.requireNonNull(alias);
        Objects.requireNonNull(credentials);

        if (alias.equalsIgnoreCase(Credentials.GET_ALL_ALIAS)) {
            throw new IllegalArgumentException("Cannot set credentials using alias '" + Credentials.GET_ALL_ALIAS + "'.");
        }

        try {
            loadCredentials();

            synchronized (m_credentialsCache) {
                ensureKey();
                m_keystore.setEntry(alias, toSecretKeyEntry(credentials), new KeyStore.PasswordProtection(m_password));
                writeKeystoreToDisk();
                m_credentialsCache.put(alias, credentials);
            }
        } catch (KeyStoreException | InvalidKeySpecException | NoSuchAlgorithmException | IOException e) {
            throw Throwables.propagate(e);
        }
    }

    @Override
    public void deleteCredentials(final String alias) {
        try {
            synchronized (m_credentialsCache) {
                ensureKey();
                m_keystore.deleteEntry(alias);
                m_credentialsCache.remove(alias);
                writeKeystoreToDisk();
            }
        } catch (final KeyStoreException e) {
            throw Throwables.propagate(e);
        }
    }

    public void destroy() {
        if (m_fileUpdateWatcher != null) {
            m_fileUpdateWatcher.destroy();
        }
    }

    private void writeKeystoreToDisk() {
        try (OutputStream os = new FileOutputStream(m_keystoreFile)) {
            m_keystore.store(os, m_password);
            m_lastModified = m_keystoreFile.lastModified();
        } catch (IOException | KeyStoreException | NoSuchAlgorithmException | CertificateException e) {
            throw Throwables.propagate(e);
        }
    }

    private KeyStore.SecretKeyEntry toSecretKeyEntry(Credentials credentials) throws IOException, NoSuchAlgorithmException, InvalidKeySpecException {
        byte[] credentialBytes = toBase64EncodedByteArray(credentials);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBE");
        SecretKey generatedSecret = factory.generateSecret(
                new PBEKeySpec(new String(credentialBytes).toCharArray(), m_salt, m_iterationCount, m_keyLength));
        return new KeyStore.SecretKeyEntry(generatedSecret);
    }

    /** @return the credentials in the keystore, by alias. Entries that are not secret keys are not included. */
    private static Map<String, Credentials> readCredentials(KeyStore keystore, char[] password) throws KeyStoreException,
            NoSuchAlgorithmException, UnrecoverableEntryException, InvalidKeySpecException, IOException, ClassNotFoundException {
        final Map<String, Credentials> credentials = new HashMap<>();
        final KeyStore.PasswordProtection keyStorePP = new KeyStore.PasswordProtection(password);
        final SecretKeyFactory factory = SecretKeyFactory.getInstance("PBE");

        for (String alias : Collections.list(keystore.aliases())) {
            KeyStore.SecretKeyEntry ske = (KeyStore.SecretKeyEntry) keystore.getEntry(alias, keyStorePP);
            if (ske == null) {
                continue;
            }
            PBEKeySpec keySpec = (PBEKeySpec) factory.getKeySpec(ske.getSecretKey(), PBEKeySpec.class);
            credentials.put(alias, fromBase64EncodedByteArray(new String(keySpec.getPassword()).getBytes()));
        }
        return credentials;
    }

    /**
     * Encrypts the keystore with a new random key and stores that key in the key file.
     * <p>
     * The new keystore is written to a temporary file and read back. It replaces the keystore file
     * only when it contains the same credentials. When a step fails, the keystore file and the key file
     * stay as they were.
     * </p>
     *
     * @throws IllegalStateException when the keystore does not get a new key
     */
    public void rekey() {
        synchronized (m_credentialsCache) {
            final Path keystorePath = m_keystoreFile.toPath();
            if (!m_keystoreFile.isFile()) {
                throw new IllegalStateException("The keystore " + m_keystoreFile + " does not exist.");
            }
            if (!Files.isWritable(keystorePath)) {
                throw new IllegalStateException("The keystore " + m_keystoreFile + " is read-only.");
            }

            final Path temporaryKeystore = keystorePath.resolveSibling(m_keystoreFile.getName() + ".rekey");
            final char[] newPassword = ScvKeyResolver.generateKey().toCharArray();
            final byte[] previousKeyFile;
            boolean keyFileWritten = false;
            try {
                previousKeyFile = Files.exists(m_keyFile) ? Files.readAllBytes(m_keyFile) : null;

                final Map<String, Credentials> credentials = readCredentials(m_keystore, m_password);
                if (credentials.size() != m_keystore.size()) {
                    throw new IllegalStateException("The keystore contains entries that are not credentials.");
                }

                final KeyStore newKeystore = KeyStore.getInstance(m_keyStoreType);
                newKeystore.load(null, newPassword);
                final KeyStore.PasswordProtection newKeyStorePP = new KeyStore.PasswordProtection(newPassword);
                for (Map.Entry<String, Credentials> entry : credentials.entrySet()) {
                    newKeystore.setEntry(entry.getKey(), toSecretKeyEntry(entry.getValue()), newKeyStorePP);
                }
                try (OutputStream os = Files.newOutputStream(temporaryKeystore)) {
                    newKeystore.store(os, newPassword);
                }

                final KeyStore writtenKeystore = KeyStore.getInstance(m_keyStoreType);
                try (InputStream is = Files.newInputStream(temporaryKeystore)) {
                    writtenKeystore.load(is, newPassword);
                }
                if (!credentials.equals(readCredentials(writtenKeystore, newPassword))) {
                    throw new IllegalStateException("The new keystore does not contain the same credentials.");
                }
                copyPermissions(keystorePath, temporaryKeystore);

                ScvKeyResolver.writeKeyFile(m_keyFile, new String(newPassword));
                keyFileWritten = true;
                try {
                    Files.move(temporaryKeystore, keystorePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    restoreKeyFile(previousKeyFile);
                    keyFileWritten = false;
                    throw e;
                }

                loadKeystoreFile(newPassword);
            } catch (IOException | KeyStoreException | NoSuchAlgorithmException | CertificateException
                     | UnrecoverableEntryException | InvalidKeySpecException | ClassNotFoundException | RuntimeException e) {
                try {
                    Files.deleteIfExists(temporaryKeystore);
                } catch (IOException deleteException) {
                    LOG.warn("Cannot delete the temporary keystore {}.", temporaryKeystore, deleteException);
                }
                if (keyFileWritten) {
                    // The keystore file has the new key. The key file must keep it.
                    throw new IllegalStateException("The keystore " + m_keystoreFile + " has a new key, but the vault cannot load it.", e);
                }
                throw new IllegalStateException("Cannot give a new key to the keystore " + m_keystoreFile + ".", e);
            }

            m_password = newPassword;
            m_keySource = m_keySource == ScvKeyResolver.Source.CONFIGURED_KEY_FILE
                    ? ScvKeyResolver.Source.CONFIGURED_KEY_FILE : ScvKeyResolver.Source.KEY_FILE;
            m_lastModified = m_keystoreFile.lastModified();
            m_credentialsCache.clear();
            LOG.info("The keystore {} has a new key in the file {}.", m_keystoreFile, m_keyFile);
        }
    }

    private void restoreKeyFile(byte[] previousKeyFile) {
        try {
            if (previousKeyFile == null) {
                Files.deleteIfExists(m_keyFile);
            } else {
                ScvKeyResolver.writeKeyFile(m_keyFile, new String(previousKeyFile, StandardCharsets.UTF_8).trim());
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("Cannot restore the key file {}.", m_keyFile, e);
        }
    }

    private static void copyPermissions(Path from, Path to) throws IOException {
        if (Files.getFileStore(from).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(to, Files.getPosixFilePermissions(from));
        }
    }

    private static byte[] toBase64EncodedByteArray(Serializable o) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ObjectOutputStream out = new ObjectOutputStream(baos);
        out.writeObject(o);
        out.close();

        return Base64.encodeBase64(baos.toByteArray());
    }

    private static <T extends Serializable> T fromBase64EncodedByteArray(byte[] bytes) throws IOException, ClassNotFoundException {
        byte decodedBytes[] = Base64.decodeBase64(bytes);
        ByteArrayInputStream bais = new ByteArrayInputStream(decodedBytes);
        ObjectInputStream in = new ObjectInputStream(bais);

        @SuppressWarnings("unchecked")
        T o = (T) in.readObject();
        in.close();
        return o;
    }

    @Override
    public Set<String> getAliases() {
        try {
            return Sets.newHashSet(Collections.list(m_keystore.aliases()));
        } catch (KeyStoreException e) {
            throw Throwables.propagate(e);
        }
    }

    private static String getKeystoreFilename() {
        String opennmsHome = System.getProperty("opennms.home");

        if (opennmsHome == null) {
            try {
                System.err.println("opennms.home is not set; using a temporary directory for scv keystore. This is very likely not what you want.");
                opennmsHome = Files.createTempDirectory("opennms-home-").toString();
            } catch (final IOException e) {
                throw new IllegalStateException("Unable to create a temporary scv keystore home!", e);
            }
        }
        return Paths.get(opennmsHome, "etc", "scv.jce").toString();
    }

    /*
       This instantiates scv indirectly, not from spring/karaf container.
       Should be mostly used for read-only access, short-lived and instantiate for each access.
     */
    public static JCEKSSecureCredentialsVault defaultScv() {
        return open(getKeystoreFilename(), false);
    }

    @Override
    public void reload() {
        synchronized (m_credentialsCache) {
            // If the keystore file got updated by us, no need to reload
            if (m_keystoreFile.lastModified() == m_lastModified) {
                return;
            }

            // Reload the keystore file when file gets updated.
            if (m_keystoreFile.isFile()) {
                try {
                    openKeystore();
                } catch (NoSuchAlgorithmException | CertificateException | IOException | RuntimeException e) {
                    LOG.error("Exception while loading keystore file {}", m_keystoreFile, e);
                }
            } else {
                LOG.error("The keystore file {} does not exist.", m_keystoreFile);
            }
            m_fileUpdated.set(true);
        }
    }

    /**
     * Returns a valid KeyStore type based on the provided input string.
     * <p>
     * This method checks if the given {@code keystoreType} matches any of the defined values
     * in the {@link KeyStoreType} enum. If it matches, the corresponding enum name is returned.
     * If the input is {@code null}, empty, or does not match any enum value,
     * the method returns the default keystore type {@code "JCEKS"}.
     * </p>
     *
     * @param keystoreType the input keystore type string to validate
     * @return a valid keystore type name (either from the enum or default "JCEKS")
     */
    private String getValidKeyStoreType(String keystoreType) {
        try {
            return KeyStoreType.valueOf(keystoreType.toUpperCase()).toString();
        } catch (IllegalArgumentException | NullPointerException e) {
            return KeyStoreType.JCEKS.toString();
        }
    }
}
