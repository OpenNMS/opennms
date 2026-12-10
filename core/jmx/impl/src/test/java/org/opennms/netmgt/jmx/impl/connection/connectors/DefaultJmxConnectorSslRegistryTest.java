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
package org.opennms.netmgt.jmx.impl.connection.connectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Paths;
import java.rmi.ConnectIOException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.security.KeyStore;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.management.ObjectName;
import javax.management.remote.JMXServiceURL;
import javax.management.remote.rmi.RMIConnectorServer;
import javax.management.remote.rmi.RMIJRMPServerImpl;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.rmi.ssl.SslRMIClientSocketFactory;
import javax.rmi.ssl.SslRMIServerSocketFactory;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.jmx.connection.JmxServerConnectionException;
import org.opennms.netmgt.jmx.connection.JmxServerConnectionWrapper;

/**
 * Connects to a JMX agent whose RMI registry and connector server both require SSL, as with
 * {@code com.sun.management.jmxremote.registry.ssl=true} and {@code com.sun.management.jmxremote.ssl=true}.
 */
public class DefaultJmxConnectorSslRegistryTest {

    private static final char[] PASSWORD = "changeit".toCharArray();

    @ClassRule
    public static final TemporaryFolder TEMP = new TemporaryFolder();

    private static SSLContext serverContext;
    private static SSLContext previousDefaultContext;

    private Registry registry;
    private RMIConnectorServer connectorServer;
    private int registryPort;

    @BeforeClass
    public static void setUpSsl() throws Exception {
        // The connector stub advertises java.rmi.server.hostname, or else this host's address, not the
        // address the client used, and recent JDKs (25, unlike 21) check that address against the certificate.
        final String stubHost = System.getProperty("java.rmi.server.hostname", InetAddress.getLocalHost().getHostAddress());
        final String stubSan = (stubHost.matches("[0-9.]+") || stubHost.contains(":") ? "ip:" : "dns:") + stubHost;

        final File keyStoreFile = new File(TEMP.getRoot(), "jmx-ssl-test.p12");
        final Process keytool = new ProcessBuilder(
                Paths.get(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "jmx", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                "-dname", "CN=localhost", "-ext", "san=ip:127.0.0.1,dns:localhost," + stubSan,
                "-storetype", "PKCS12", "-keystore", keyStoreFile.getAbsolutePath(),
                "-storepass", new String(PASSWORD), "-keypass", new String(PASSWORD))
                .redirectErrorStream(true)
                .redirectOutput(new File(TEMP.getRoot(), "keytool.log"))
                .start();
        assertTrue("keytool timed out", keytool.waitFor(60, TimeUnit.SECONDS));
        assertEquals("keytool exit code", 0, keytool.exitValue());

        final KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keyStoreFile)) {
            keyStore.load(in, PASSWORD);
        }
        final KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, PASSWORD);
        serverContext = SSLContext.getInstance("TLS");
        serverContext.init(kmf.getKeyManagers(), null, null);

        final KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("jmx", keyStore.getCertificate("jmx"));
        final TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        final SSLContext clientContext = SSLContext.getInstance("TLS");
        clientContext.init(null, tmf.getTrustManagers(), null);

        // SslRMIClientSocketFactory always uses SSLSocketFactory.getDefault(), which is cached the first time
        // anything in the JVM asks for it. No other test in this module touches SSL, so installing the default
        // context here, before any SSL use in the surefire fork, is enough to make the client trust the agent.
        previousDefaultContext = SSLContext.getDefault();
        SSLContext.setDefault(clientContext);
    }

    @AfterClass
    public static void restoreSsl() {
        if (previousDefaultContext != null) {
            SSLContext.setDefault(previousDefaultContext);
        }
    }

    @Before
    public void startAgent() throws Exception {
        final SslRMIClientSocketFactory csf = new SslRMIClientSocketFactory();
        final SslRMIServerSocketFactory ssf = new SslRMIServerSocketFactory(serverContext, null, null, false);
        try (ServerSocket probe = new ServerSocket(0)) {
            registryPort = probe.getLocalPort();
        }
        registry = LocateRegistry.createRegistry(registryPort, csf, ssf);

        final Map<String, Object> env = new HashMap<>();
        final RMIJRMPServerImpl rmiServer = new RMIJRMPServerImpl(0, csf, ssf, env);
        connectorServer = new RMIConnectorServer(new JMXServiceURL("rmi", "127.0.0.1", 0), env, rmiServer, ManagementFactory.getPlatformMBeanServer());
        connectorServer.start();
        registry.bind("jmxrmi", rmiServer.toStub());
    }

    @After
    public void stopAgent() throws Exception {
        if (connectorServer != null) {
            connectorServer.stop();
        }
        if (registry != null) {
            UnicastRemoteObject.unexportObject(registry, true);
        }
    }

    private Map<String, String> properties(final boolean rmiRegistrySsl) {
        final Map<String, String> properties = new HashMap<>();
        properties.put("factory", "STANDARD");
        properties.put("port", Integer.toString(registryPort));
        properties.put("rmiRegistrySsl", Boolean.toString(rmiRegistrySsl));
        return properties;
    }

    @Test
    public void canConnectThroughSslRegistry() throws Exception {
        try (JmxServerConnectionWrapper connection = new DefaultJmxConnector().createConnection(
                InetAddressUtils.getInetAddress("127.0.0.1"), properties(true))) {
            assertEquals(System.getProperty("java.vm.name"),
                    connection.getMBeanServerConnection().getAttribute(new ObjectName("java.lang:type=Runtime"), "VmName"));
        }
    }

    @Test
    public void cannotConnectThroughSslRegistryWithoutRmiRegistrySsl() {
        try (JmxServerConnectionWrapper connection = new DefaultJmxConnector().createConnection(
                InetAddressUtils.getInetAddress("127.0.0.1"), properties(false))) {
            fail("A plain JRMP lookup against an SSL registry should fail");
        } catch (JmxServerConnectionException e) {
            Throwable cause = e;
            while (cause != null && !(cause instanceof ConnectIOException)) {
                cause = cause.getCause();
            }
            assertTrue("Expected a ConnectIOException in the cause chain of " + e, cause != null);
        }
    }
}
