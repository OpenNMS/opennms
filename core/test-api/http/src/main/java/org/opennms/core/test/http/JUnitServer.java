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
package org.opennms.core.test.http;

import java.util.Arrays;

import org.eclipse.jetty.ee8.webapp.WebAppContext;
import org.eclipse.jetty.http.HttpVersion;
import org.eclipse.jetty.security.Constraint;
import org.eclipse.jetty.security.HashLoginService;
import org.eclipse.jetty.security.SecurityHandler;
import org.eclipse.jetty.security.authentication.BasicAuthenticator;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.SecureRequestCustomizer;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.server.handler.DefaultHandler;
import org.eclipse.jetty.server.handler.ResourceHandler;
import org.eclipse.jetty.util.resource.ResourceFactory;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.opennms.core.test.http.annotations.JUnitHttpServer;
import org.opennms.core.test.http.annotations.Webapp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JUnitServer {
    private static final Logger LOG = LoggerFactory.getLogger(JUnitServer.class);

    private Server m_server;
    private JUnitHttpServer m_config;

    public JUnitServer(final JUnitHttpServer config) {
        initializeServerWithConfig(config);
        m_config = config;
    }

    protected void initializeServerWithConfig(final JUnitHttpServer config) {
        Server server = null;
        if (config.https()) {
            server = new Server();

            // SSL context configuration
            SslContextFactory.Server sslContextFactory = new SslContextFactory.Server();
            sslContextFactory.setKeyStorePath(config.keystore());
            sslContextFactory.setKeyStorePassword(config.keystorePassword());
            sslContextFactory.setKeyManagerPassword(config.keyPassword());
            sslContextFactory.setTrustStorePath(config.keystore());
            sslContextFactory.setTrustStorePassword(config.keystorePassword());

            // HTTP Configuration
            HttpConfiguration http_config = new HttpConfiguration();
            http_config.setSecureScheme("https");
            http_config.setSecurePort(config.port());
            http_config.setOutputBufferSize(32768);
            http_config.setRequestHeaderSize(8192);
            http_config.setResponseHeaderSize(8192);
            http_config.setSendServerVersion(true);
            http_config.setSendDateHeader(false);

            // SSL HTTP Configuration
            HttpConfiguration https_config = new HttpConfiguration(http_config);
            final SecureRequestCustomizer secureRequestCustomizer = new SecureRequestCustomizer();
            // The test keystores are not issued for the host names the tests connect to
            secureRequestCustomizer.setSniHostCheck(false);
            https_config.addCustomizer(secureRequestCustomizer);

            // SSL Connector
            ServerConnector sslConnector = new ServerConnector(server,
                new SslConnectionFactory(sslContextFactory, HttpVersion.HTTP_1_1.asString()),
                new HttpConnectionFactory(https_config));
            sslConnector.setPort(config.port());
            server.addConnector(sslConnector);
        } else {
            server = new Server(config.port());
        }
        m_server = server;

        final ContextHandlerCollection contexts = new ContextHandlerCollection();

        // Web applications, each in their own (EE8) context
        final Webapp[] webapps = config.webapps();
        if (webapps != null) {
            for (final Webapp webapp : webapps) {
                final WebAppContext wac = new WebAppContext();
                String path = null;
                if (!"".equals(webapp.pathSystemProperty()) && System.getProperty(webapp.pathSystemProperty()) != null) {
                    path = System.getProperty(webapp.pathSystemProperty());
                } else {
                    path = webapp.path();
                }
                if (path == null || "".equals(path)) {
                    throw new IllegalArgumentException("path or pathSystemProperty of @Webapp points to a null or blank value");
                }
                wac.setWar(path);
                wac.setContextPath(webapp.context());
                contexts.addHandler(wac.getCoreContextHandler());
            }
        }

        // Static resources at the root context
        final ResourceHandler rh = new ResourceHandler();
        rh.setWelcomeFiles("index.html");
        rh.setBaseResource(ResourceFactory.of(rh).newResource(config.resource()));
        rh.setDirAllowed(false);

        final ContextHandler rootContext = new ContextHandler("/");
        rootContext.setClassLoader(Thread.currentThread().getContextClassLoader());
        rootContext.setVirtualHosts(Arrays.asList(config.vhosts()));
        rootContext.setHandler(rh);
        contexts.addHandler(rootContext);

        final Handler topLevelHandler;
        if (config.basicAuth()) {
            // check for basic auth if we're configured to do so
            LOG.debug("configuring basic auth");

            final HashLoginService loginService = new HashLoginService("MyRealm",
                    ResourceFactory.of(m_server).newResource(config.basicAuthFile()));
            loginService.setHotReload(true);
            m_server.addBean(loginService);

            final SecurityHandler.PathMapped security = new SecurityHandler.PathMapped();
            security.put("/*", Constraint.from("user", "admin", "moderator"));
            security.setAuthenticator(new BasicAuthenticator());
            security.setLoginService(loginService);
            security.setRealmName("MyRealm");
            security.setHandler(contexts);
            topLevelHandler = security;
        } else {
            topLevelHandler = contexts;
        }

        m_server.setHandler(topLevelHandler);
        // fall through to default
        m_server.setDefaultHandler(new DefaultHandler());
    }

    public synchronized void start() throws Exception {
        LOG.debug("starting jetty on port {}", m_config.port());
        m_server.start();
    }

    // NOTE: we retry server stop because of a concurrency issue inside Jetty that is not
    // easily solvable.
    public synchronized void stop() throws Exception {
        LOG.debug("shutting down jetty on port {}", m_config.port());
        try {
            m_server.stop();
        } catch (final InterruptedException e) {
            LOG.debug("Interrupted while attempting to shut down Jetty, propagating interrupt and trying again.", e);
            Thread.currentThread().interrupt();
            m_server.stop();
        } catch (final RuntimeException e) {
            LOG.debug("An exception occurred while attempting to shut down Jetty.", e);
            m_server.stop();
            throw e;
        }
    }

    public synchronized int getPort() {
        if (m_server == null) return -1;

        for (final Connector conn : m_server.getConnectors()) {
            if (conn instanceof ServerConnector) {
                return ((ServerConnector)conn).getLocalPort();
            }
        }

        return -1;
    }
}
