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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.eclipse.jetty.ee8.servlet.ServletContextHandler;
import org.eclipse.jetty.ee8.servlet.ServletHolder;
import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.http.HttpCompliance;
import org.eclipse.jetty.plus.jndi.EnvEntry;
import org.eclipse.jetty.plus.jndi.NamingEntry;
import org.eclipse.jetty.plus.jndi.NamingEntryUtil;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.SecureRequestCustomizer;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.eclipse.jetty.xml.XmlConfiguration;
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

    /** A REST path with the scoped IPv6 address fe80::1%5, whose '%' is sent as '%25'. */
    private static final String SCOPED_IPV6_PATH = "/opennms/api/v2/nodes/1/ipinterfaces/fe80::1%255";

    private static final String HAWTIO_AUTHENTICATION_ENABLED = "hawtio/authenticationEnabled";

    private static final String KARAF_ROLE_PRINCIPAL_CLASSES = "org.apache.karaf.jaas.boot.principal.RolePrincipal,"
            + "org.apache.karaf.jaas.modules.RolePrincipal,org.apache.karaf.jaas.boot.principal.GroupPrincipal";

    private static final String SPRING_SECURITY_CLASS = "org.springframework.security.core.SpringSecurityCoreVersion";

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

    /**
     * Jetty 12 rejects URIs with empty path segments ("//") by default, but Jetty 9 served them,
     * and the web UI builds some of them, for example /opennms//assets/Critical.png.
     */
    @Test
    public void shippedJettyXmlAcceptsEmptyPathSegments() throws Exception {
        jettyServer.onInit();
        jettyServer.onStart();

        // no web application is deployed, so the default handler answers
        assertEquals("HTTP/1.1 404 Not Found", requestStatusLine("/opennms//login.jsp"));
    }

    /**
     * A scoped IPv6 address (fe80::1%5) is sent in a URL path with its '%' as '%25'. Jetty 12
     * rejects an encoded '%' in a path by default, but Jetty 9 accepted it, and the REST API and
     * the IP interface page need it.
     */
    @Test
    public void shippedJettyXmlAcceptsAnEncodedPercentInThePath() throws Exception {
        jettyServer.onInit();
        jettyServer.onStart();

        // No web application is deployed, so the default handler answers 404. A 404, not a 400,
        // means that Jetty did not refuse the URI.
        assertEquals("HTTP/1.1 404 Not Found", requestStatusLine(SCOPED_IPV6_PATH));
    }

    /** Only the encoded '%' is allowed: an encoded '/' and an encoded traversal are still refused. */
    @Test
    public void shippedJettyXmlRejectsOtherAmbiguousPaths() throws Exception {
        jettyServer.onInit();
        jettyServer.onStart();

        assertEquals("HTTP/1.1 400 Bad Request", requestStatusLine("/opennms/api/v2/nodes/1/ipinterfaces/a%2Fb"));
        assertEquals("HTTP/1.1 400 Bad Request", requestStatusLine("/opennms/api/v2/..%2F..%2FWEB-INF/web.xml"));
        assertEquals("HTTP/1.1 400 Bad Request", requestStatusLine("/opennms/%2e%2e/WEB-INF/web.xml"));
    }

    /** The system property replaces the default, as the system properties reference says. */
    @Test
    public void uriComplianceCanBeSetWithTheSystemProperty() throws Exception {
        System.setProperty("org.opennms.netmgt.jetty.uriCompliance", "DEFAULT,AMBIGUOUS_EMPTY_SEGMENT");
        jettyServer.onInit();
        jettyServer.onStart();

        assertEquals("HTTP/1.1 400 Bad Request", requestStatusLine(SCOPED_IPV6_PATH));
        assertEquals("HTTP/1.1 404 Not Found", requestStatusLine("/opennms//login.jsp"));
    }

    /**
     * Allowing an encoded '%' is safe only if the path is decoded one time. A servlet must get
     * '%25' as a literal '%', so that '%252F' does not become a '/' and '%2557EB-INF' does not
     * become 'WEB-INF'. Jetty 12's EE8 servlet layer does this. Its EE10 layer would refuse these
     * paths unless the ServletHandler decodes ambiguous URIs.
     */
    @Test
    public void servletGetsAnEncodedPercentDecodedOneTime() throws Exception {
        jettyServer.onInit();
        final ServletContextHandler context = new ServletContextHandler();
        context.setContextPath("/opennms");
        context.addServlet(new ServletHolder(new PathInfoServlet()), "/echo/*");
        getServer().getDescendant(ContextHandlerCollection.class).addHandler(context.get());
        jettyServer.onStart();

        assertEquals("/fe80::1%5", requestBody("/opennms/echo/fe80::1%255"));
        assertEquals("/x%2Fy", requestBody("/opennms/echo/x%252Fy"));
        assertEquals("/%57EB-INF/web.xml", requestBody("/opennms/echo/%2557EB-INF/web.xml"));
        assertEquals("/x/%2e%2e/y", requestBody("/opennms/echo/x/%252e%252e/y"));
    }

    /** Answers with the request's path info. */
    private static class PathInfoServlet extends HttpServlet {
        private static final long serialVersionUID = 1L;

        @Override
        protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
            final byte[] body = request.getPathInfo().getBytes(StandardCharsets.UTF_8);
            response.setContentType("text/plain;charset=utf-8");
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        }
    }

    private String requestStatusLine(final String path) throws Exception {
        final int port = ((ServerConnector) getServer().getConnectors()[0]).getLocalPort();
        try (Socket socket = new Socket("127.0.0.1", port)) {
            return requestStatusLine(socket, path);
        }
    }

    /** Sends a GET request, checks that the answer is 200, and returns the body. */
    private String requestBody(final String path) throws Exception {
        final int port = ((ServerConnector) getServer().getConnectors()[0]).getLocalPort();
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10000);
            final OutputStream out = socket.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            final String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(path + ": " + response, response.startsWith("HTTP/1.1 200 OK\r\n"));
            return response.substring(response.indexOf("\r\n\r\n") + 4);
        }
    }

    private static String requestStatusLine(final Socket socket, final String path) throws Exception {
        socket.setSoTimeout(10000);
        final OutputStream out = socket.getOutputStream();
        out.write(("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).readLine();
    }

    /** Writes the shipped jetty.xml to etc/ with the HTTPS section uncommented, as the HTTPS documentation tells operators to do. */
    private void writeJettyXmlWithHttps() throws Exception {
        final String shipped = readShippedJettyXml();
        final int start = shipped.indexOf(HTTPS_START);
        assertTrue("jetty.xml has no '" + HTTPS_START + "' section", start >= 0);
        final int open = shipped.indexOf("<!--", start + HTTPS_START.length());
        final int close = shipped.indexOf("-->", open);
        final String https = shipped.substring(0, open)
                + shipped.substring(open + "<!--".length(), close)
                + shipped.substring(close + "-->".length());
        Files.writeString(new File(home.getRoot(), "etc/jetty.xml").toPath(), https);
    }

    @Test
    public void shippedJettyXmlWithHttpsEnabledIsValid() throws Exception {
        writeJettyXmlWithHttps();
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
        // Jetty 9 served requests whose Host header does not match the certificate (https://127.0.0.1:8443)
        final SecureRequestCustomizer customizer = ssl.getConnectionFactory(HttpConnectionFactory.class).getHttpConfiguration()
                .getCustomizer(SecureRequestCustomizer.class);
        assertNotNull(customizer);
        assertFalse(customizer.isSniHostCheck());
    }

    /**
     * JettyHttpsIT runs OpenNMS with a copy of the shipped jetty.xml that has HTTPS enabled. Make sure
     * that the copy follows the shipped file, so that the smoke test covers what OpenNMS ships.
     */
    @Test
    public void smokeTestJettyXmlIsTheShippedJettyXmlWithHttps() throws Exception {
        final Path smokeCopy = Paths.get("..", "smoke-test", "src", "test", "resources", "https-server", "jetty.xml");
        assertTrue(smokeCopy + " does not exist", Files.isRegularFile(smokeCopy));
        final String copy = Files.readString(smokeCopy).replaceFirst("(?s)<!-- Copy of the shipped jetty.xml.*?-->", "");

        writeJettyXmlWithHttps();
        final String expected = Files.readString(new File(home.getRoot(), "etc/jetty.xml").toPath());
        assertEquals("Apply the changes of the shipped jetty.xml to " + smokeCopy, nonBlankLines(expected), nonBlankLines(copy));
    }

    private static List<String> nonBlankLines(final String text) {
        return text.lines().map(String::stripTrailing).filter(line -> !line.isEmpty()).collect(Collectors.toList());
    }

    /**
     * The JettyServer MBean reports HTTP and HTTPS connections separately, so each connector needs
     * its own statistics, and an HTTPS connection (an SSL connection wrapping an HTTP connection)
     * must count once.
     */
    @Test
    public void connectionStatisticsAreCountedPerConnector() throws Exception {
        writeJettyXmlWithHttps();
        final File keystore = new File(home.getRoot(), "etc/keystore");
        final Process keytool = new ProcessBuilder(Paths.get(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "jetty", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost",
                "-validity", "1", "-storetype", "JKS", "-keystore", keystore.getAbsolutePath(),
                "-storepass", "changeit", "-keypass", "changeit")
                .redirectErrorStream(true).start();
        final String keytoolOutput = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(keytoolOutput, 0, keytool.waitFor());
        System.setProperty("org.opennms.netmgt.jetty.https-keystore", keystore.getAbsolutePath());
        System.setProperty("org.opennms.netmgt.jetty.https-host", "127.0.0.1");
        System.setProperty("org.opennms.netmgt.jetty.https-port", "0");

        jettyServer.onInit();
        jettyServer.onStart();

        final ServerConnector http = (ServerConnector) Arrays.stream(getServer().getConnectors())
                .filter(c -> c.getConnectionFactory(SslConnectionFactory.class) == null).findFirst().orElseThrow();
        final ServerConnector https = (ServerConnector) Arrays.stream(getServer().getConnectors())
                .filter(c -> c.getConnectionFactory(SslConnectionFactory.class) != null).findFirst().orElseThrow();

        for (int i = 0; i < 3; i++) {
            try (Socket socket = new Socket("127.0.0.1", http.getLocalPort())) {
                assertEquals("HTTP/1.1 404 Not Found", requestStatusLine(socket, "/"));
            }
        }
        final SSLContext trustAll = SSLContext.getInstance("TLS");
        trustAll.init(null, new TrustManager[] { new X509TrustManager() {
            @Override public void checkClientTrusted(final X509Certificate[] chain, final String authType) {}
            @Override public void checkServerTrusted(final X509Certificate[] chain, final String authType) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        } }, null);
        try (Socket socket = trustAll.getSocketFactory().createSocket("127.0.0.1", https.getLocalPort())) {
            assertEquals("HTTP/1.1 404 Not Found", requestStatusLine(socket, "/"));
        }

        assertEquals(3L, jettyServer.getHttpConnectionsTotal());
        assertEquals(1L, jettyServer.getHttpsConnectionsTotal());
    }

    /**
     * The Hawtio web application ships a WEB-INF/jetty-web.xml from opennms-full-assembly. Jetty
     * applies it while deploying, and a failure there stops the whole server, so make sure it
     * still matches the Jetty API.
     */
    @Test
    public void shippedHawtioJettyWebXmlConfiguresTheWebApp() throws Exception {
        final Path shipped = Paths.get("..", "opennms-full-assembly", "src", "main", "hawtio", "WEB-INF", "jetty-web.xml");
        assertTrue(shipped + " does not exist", Files.isRegularFile(shipped));

        final WebAppContext hawtio = new WebAppContext();
        assertFalse(hawtio.getServerClassMatcher().match(SPRING_SECURITY_CLASS));
        new XmlConfiguration(ResourceFactory.root().newResource(shipped)).configure(hawtio);
        assertTrue(hawtio.getServerClassMatcher().match(SPRING_SECURITY_CLASS));
    }

    /**
     * Hawtio reads its settings from JNDI before system properties. Jetty 12 enables JNDI for EE8
     * web applications, so the env-entries in Hawtio's web.xml apply. The shipped
     * WEB-INF/jetty-env.xml must override them: authenticationEnabled=false lets anonymous
     * requests into Jolokia, and realm=*, role="" and rolePrincipalClasses="" reject every login.
     */
    @Test
    public void shippedHawtioJettyEnvXmlEnablesAuthentication() throws Exception {
        final Path shipped = Paths.get("..", "opennms-full-assembly", "src", "main", "hawtio", "WEB-INF", "jetty-env.xml");
        assertTrue(shipped + " does not exist", Files.isRegularFile(shipped));

        final WebAppContext hawtio = new WebAppContext();
        try {
            new XmlConfiguration(ResourceFactory.root().newResource(shipped)).configure(hawtio);
            assertHawtioEnvEntry(hawtio, HAWTIO_AUTHENTICATION_ENABLED, "true");
            assertHawtioEnvEntry(hawtio, "hawtio/realm", "karaf");
            assertHawtioEnvEntry(hawtio, "hawtio/role", "admin,manager,viewer");
            assertHawtioEnvEntry(hawtio, "hawtio/rolePrincipalClasses", KARAF_ROLE_PRINCIPAL_CLASSES);
        } finally {
            NamingEntryUtil.destroyContextForScope(hawtio);
        }
    }

    private static void assertHawtioEnvEntry(final WebAppContext hawtio, final String name, final String value) throws Exception {
        final NamingEntry entry = NamingEntryUtil.lookupNamingEntry(hawtio, name);
        assertTrue(name + " is not an EnvEntry", entry instanceof EnvEntry);
        assertTrue(name + " must override the value in Hawtio's web.xml", ((EnvEntry) entry).isOverrideWebXml());
        assertEquals(name, value, NamingEntryUtil.lookup(hawtio, name));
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
