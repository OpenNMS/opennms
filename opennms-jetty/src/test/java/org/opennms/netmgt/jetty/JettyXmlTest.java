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
package org.opennms.netmgt.jetty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Properties;

import org.eclipse.jetty.http.HttpCompliance;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Applies the jetty.xml shipped in opennms-jetty to a Jetty server through
 * {@link JettyServer}, the way OpenNMS does at startup. A jetty.xml that only fits
 * another Jetty version (a missing constructor or setter) otherwise only fails
 * when the OpenNMS webapp starts.
 */
public class JettyXmlTest {

    private static final String HTTPS_START = "<!-- Add HTTPS support -->";

    @Rule
    public TemporaryFolder home = new TemporaryFolder();

    private Properties savedProperties;

    private JettyServer jettyServer;

    @Before
    public void setUp() throws Exception {
        savedProperties = (Properties) System.getProperties().clone();
        home.newFolder("etc");
        home.newFolder("jetty-webapps");
        System.setProperty("opennms.home", home.getRoot().getAbsolutePath());
        System.setProperty("org.opennms.netmgt.jetty.host", "127.0.0.1");
        System.setProperty("org.opennms.netmgt.jetty.port", "0");
        jettyServer = new JettyServer();
    }

    @After
    public void tearDown() throws Exception {
        try {
            if (getServer() != null && getServer().isStarted()) {
                jettyServer.onStop();
            }
        } finally {
            System.setProperties(savedProperties);
        }
    }

    @Test
    public void shippedJettyXmlStartsTheServer() throws Exception {
        jettyServer.onInit();

        final Connector[] connectors = getServer().getConnectors();
        assertEquals(1, connectors.length);
        final HttpConnectionFactory http = connectors[0].getConnectionFactory(HttpConnectionFactory.class);
        assertNotNull(http);
        assertEquals(HttpCompliance.RFC7230, http.getHttpConfiguration().getHttpCompliance());

        jettyServer.onStart();
        assertTrue(getServer().isStarted());
        assertTrue(((ServerConnector) connectors[0]).getLocalPort() > 0);
        assertEquals(0L, jettyServer.getHttpsConnectionsTotal());
    }

    @Test
    public void shippedJettyXmlWithHttpsEnabledIsValid() throws Exception {
        final String shipped = readShippedJettyXml();
        final int start = shipped.indexOf(HTTPS_START);
        assertTrue("jetty.xml has no '" + HTTPS_START + "' section", start >= 0);
        final int open = shipped.indexOf("<!--", start + HTTPS_START.length());
        final int close = shipped.indexOf("-->", open);
        // uncomment the section, as the HTTPS documentation tells operators to do
        final String https = shipped.substring(0, open)
                + shipped.substring(open + "<!--".length(), close)
                + shipped.substring(close + "-->".length());
        Files.writeString(new File(home.getRoot(), "etc/jetty.xml").toPath(), https);
        final File keystore = new File(home.getRoot(), "etc/keystore");
        final KeyStore emptyKeyStore = KeyStore.getInstance("JKS");
        emptyKeyStore.load(null, null);
        try (OutputStream out = new FileOutputStream(keystore)) {
            emptyKeyStore.store(out, "changeit".toCharArray());
        }
        System.setProperty("org.opennms.netmgt.jetty.https-keystore", keystore.getAbsolutePath());

        // only configured: starting the SSL connector would need a keystore
        jettyServer.onInit();

        final Connector[] connectors = getServer().getConnectors();
        assertEquals(2, connectors.length);
        final Connector ssl = Arrays.stream(connectors)
                .filter(c -> c.getConnectionFactory(SslConnectionFactory.class) != null)
                .findFirst().orElseThrow();
        assertEquals(HttpCompliance.RFC7230, ssl.getConnectionFactory(HttpConnectionFactory.class).getHttpConfiguration().getHttpCompliance());
    }

    private Server getServer() throws Exception {
        final java.lang.reflect.Field field = JettyServer.class.getDeclaredField("m_server");
        field.setAccessible(true);
        return (Server) field.get(jettyServer);
    }

    private static String readShippedJettyXml() throws Exception {
        try (InputStream in = JettyServer.class.getResourceAsStream("jetty.xml")) {
            assertNotNull(in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
