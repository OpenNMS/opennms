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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.servlet.AsyncContext;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.eclipse.jetty.ee8.websocket.api.Session;
import org.eclipse.jetty.ee8.websocket.api.WebSocketAdapter;
import org.eclipse.jetty.ee8.websocket.server.JettyWebSocketServlet;
import org.eclipse.jetty.ee8.websocket.server.JettyWebSocketServletFactory;
import org.eclipse.jetty.server.Server;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.core.logging.Logging;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;

/**
 * Web application code must log with the "web" prefix (to web.log), also when it runs outside of
 * the request thread's handler call: Jetty 12 does not send async work and dispatches through the
 * server's handler chain, so {@link MDCHandler} does not cover them.
 */
public class MDCScopeListenerTest {

    private static final String DISPATCHED = "dispatched";

    @Rule
    public TemporaryFolder home = new TemporaryFolder();

    private Properties savedProperties;

    private MDCAdapter savedMdcAdapter;

    private JettyServer jettyServer;

    @Before
    public void setUp() throws Exception {
        savedProperties = (Properties) System.getProperties().clone();
        // the tests have no SLF4J binding with an MDC; use one without inheritable thread locals,
        // so that threads created while a request is handled don't inherit its prefix
        savedMdcAdapter = setMdcAdapter(new ThreadLocalMdcAdapter());

        home.newFolder("etc");
        final File webInf = home.newFolder("jetty-webapps", "mdc", "WEB-INF");
        Files.writeString(new File(webInf, "web.xml").toPath(), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<web-app xmlns=\"http://xmlns.jcp.org/xml/ns/javaee\" version=\"4.0\">\n"
                + "  <servlet>\n"
                + "    <servlet-name>prefix</servlet-name>\n"
                + "    <servlet-class>" + PrefixServlet.class.getName() + "</servlet-class>\n"
                + "    <async-supported>true</async-supported>\n"
                + "  </servlet>\n"
                + "  <servlet-mapping>\n"
                + "    <servlet-name>prefix</servlet-name>\n"
                + "    <url-pattern>/prefix</url-pattern>\n"
                + "  </servlet-mapping>\n"
                + "  <servlet>\n"
                + "    <servlet-name>socket</servlet-name>\n"
                + "    <servlet-class>" + PrefixWebSocketServlet.class.getName() + "</servlet-class>\n"
                + "  </servlet>\n"
                + "  <servlet-mapping>\n"
                + "    <servlet-name>socket</servlet-name>\n"
                + "    <url-pattern>/socket</url-pattern>\n"
                + "  </servlet-mapping>\n"
                + "</web-app>\n");

        System.setProperty("opennms.home", home.getRoot().getAbsolutePath());
        System.setProperty("org.opennms.netmgt.jetty.host", "127.0.0.1");
        System.setProperty("org.opennms.netmgt.jetty.port", "0");
        jettyServer = new JettyServer();
    }

    @After
    public void tearDown() throws Exception {
        try {
            jettyServer.onStop();
        } finally {
            System.setProperties(savedProperties);
            setMdcAdapter(savedMdcAdapter);
        }
    }

    @Test
    public void asyncWorkAndDispatchesLogWithTheWebPrefix() throws Exception {
        jettyServer.onInit();
        jettyServer.onStart();

        assertEquals("request=web,start=web,dispatch=web", get("/mdc/prefix"));
    }

    /** The notification WebSocket (NotificationStreamServlet) logs from its callbacks. */
    @Test
    public void webSocketCallbacksLogWithTheWebPrefix() throws Exception {
        jettyServer.onInit();
        jettyServer.onStart();

        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + getPort() + "/mdc/socket"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(final WebSocket webSocket, final CharSequence data, final boolean last) {
                        messages.add(data.toString());
                        webSocket.request(1);
                        return null;
                    }
                }).get(10, TimeUnit.SECONDS);
        try {
            assertEquals("connect=web", messages.poll(10, TimeUnit.SECONDS));
            socket.sendText("hello", true).get(10, TimeUnit.SECONDS);
            assertEquals("text=web", messages.poll(10, TimeUnit.SECONDS));
        } finally {
            socket.abort();
        }
    }

    private int getPort() throws Exception {
        return ((org.eclipse.jetty.server.ServerConnector) getServer().getConnectors()[0]).getLocalPort();
    }

    private String get(final String path) throws Exception {
        final Server server = getServer();
        final int port = ((org.eclipse.jetty.server.ServerConnector) server.getConnectors()[0]).getLocalPort();
        final HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        try {
            assertEquals(200, connection.getResponseCode());
            return new String(connection.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    private Server getServer() throws Exception {
        final Field field = JettyServer.class.getDeclaredField("m_server");
        field.setAccessible(true);
        return (Server) field.get(jettyServer);
    }

    private static MDCAdapter setMdcAdapter(final MDCAdapter adapter) throws Exception {
        final Field field = MDC.class.getDeclaredField("mdcAdapter");
        field.setAccessible(true);
        final MDCAdapter previous = (MDCAdapter) field.get(null);
        field.set(null, adapter);
        return previous;
    }

    /** Records the logging prefix on the request thread, in async work, and after an async dispatch. */
    public static class PrefixServlet extends HttpServlet {
        private static final long serialVersionUID = 1L;

        @Override
        protected void doGet(final HttpServletRequest req, final HttpServletResponse resp) throws IOException {
            if (req.getAttribute(DISPATCHED) != null) {
                resp.setContentType("text/plain");
                resp.getWriter().print("request=" + req.getAttribute("request")
                        + ",start=" + req.getAttribute("start")
                        + ",dispatch=" + MDC.get(Logging.PREFIX_KEY));
                return;
            }
            req.setAttribute("request", MDC.get(Logging.PREFIX_KEY));
            final AsyncContext async = req.startAsync();
            async.start(() -> {
                req.setAttribute("start", MDC.get(Logging.PREFIX_KEY));
                req.setAttribute(DISPATCHED, Boolean.TRUE);
                async.dispatch();
            });
        }
    }

    /** A WebSocket that sends back the logging prefix of its callbacks. */
    public static class PrefixWebSocketServlet extends JettyWebSocketServlet {
        private static final long serialVersionUID = 1L;

        @Override
        protected void configure(final JettyWebSocketServletFactory factory) {
            factory.setCreator((req, resp) -> new WebSocketAdapter() {
                @Override
                public void onWebSocketConnect(final Session session) {
                    super.onWebSocketConnect(session);
                    getRemote().sendString("connect=" + MDC.get(Logging.PREFIX_KEY), null);
                }

                @Override
                public void onWebSocketText(final String message) {
                    getRemote().sendString("text=" + MDC.get(Logging.PREFIX_KEY), null);
                }
            });
        }
    }

    /** An MDC that is not inherited by child threads. */
    private static class ThreadLocalMdcAdapter implements MDCAdapter {
        private final ThreadLocal<Map<String, String>> map = ThreadLocal.withInitial(HashMap::new);

        @Override public void put(final String key, final String val) { map.get().put(key, val); }
        @Override public String get(final String key) { return map.get().get(key); }
        @Override public void remove(final String key) { map.get().remove(key); }
        @Override public void clear() { map.get().clear(); }
        @Override public Map<String, String> getCopyOfContextMap() { return new HashMap<>(map.get()); }
        @SuppressWarnings({ "rawtypes", "unchecked" })
        @Override public void setContextMap(final Map contextMap) { map.set(new HashMap<>(contextMap)); }
    }
}
