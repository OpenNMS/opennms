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
package org.opennms.core.grpc.common;

import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import org.opennms.core.utils.PropertiesUtils;
import org.osgi.service.cm.ConfigurationAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class GrpcIpcServerBuilder implements GrpcIpcServer {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcIpcServerBuilder.class);

    private final ConfigurationAdmin configAdmin;
    private Properties properties;
    private NettyServerBuilder serverBuilder;
    private IllegalStateException tlsSetupFailure;
    private Server server;
    private final int port;
    private final Duration delay;
    private boolean serverStartScheduled = false;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

    private Set<BindableService> services = new HashSet<>();

    public GrpcIpcServerBuilder(ConfigurationAdmin configAdmin, int port, String delay) {
        this.configAdmin = configAdmin;
        this.port = port;
        this.delay = Duration.parse(delay);
        this.properties = GrpcIpcUtils.getPropertiesFromConfig(configAdmin, GrpcIpcUtils.GRPC_SERVER_PID);
    }

    @Override
    public synchronized void startServer(BindableService bindableService) throws IOException {
        initializeServerFromConfig();
        if (!services.contains(bindableService)) {
            serverBuilder.addService(bindableService);
            services.add(bindableService);
        }
        if (!serverStartScheduled) {
            startServerWithDelay(delay.toMillis());
            serverStartScheduled = true;
        }
    }

    @Override
    public synchronized void stopServer() {
        if (server != null && !server.isShutdown()) {
            server.shutdownNow();
        }
        services.clear();
        serverStartScheduled = false;
    }

    /**
     * Creates the server builder once. With tls.enabled, the TLS settings are required: any problem
     * with them is thrown and the server is not created. The builder is only kept once it is
     * complete. The failure is logged once and kept, so a later startServer() call (RPC/Sink and
     * Twin both start this server) throws the same exception without logging it again.
     */
    private void initializeServerFromConfig() {
        if (serverBuilder != null) {
            return;
        }
        if (tlsSetupFailure != null) {
            throw tlsSetupFailure;
        }
        int maxInboundMessageSize = PropertiesUtils.getProperty(properties, GrpcIpcUtils.GRPC_MAX_INBOUND_SIZE, GrpcIpcUtils.DEFAULT_MESSAGE_SIZE);
        boolean tlsEnabled = PropertiesUtils.getProperty(properties, GrpcIpcUtils.TLS_ENABLED, false);
        NettyServerBuilder builder = NettyServerBuilder.forAddress(new InetSocketAddress(this.port))
                .maxInboundMessageSize(maxInboundMessageSize);
        if (tlsEnabled) {
            try {
                builder.sslContext(buildSslContext());
            } catch (IllegalStateException e) {
                tlsSetupFailure = e;
                LOG.error(e.getMessage(), e);
                throw e;
            }
            LOG.info("TLS enabled for Grpc IPC Server");
        }
        serverBuilder = builder;
    }

    private SslContext buildSslContext() {
        final SslContextBuilder sslContextBuilder;
        try {
            sslContextBuilder = GrpcIpcUtils.getSslContextBuilder(properties);
        } catch (RuntimeException e) {
            throw tlsFailure("cannot set up TLS: " + e.getMessage(), e);
        }
        if (sslContextBuilder == null) {
            throw tlsFailure(GrpcIpcUtils.SERVER_CERTIFICATE_FILE_PATH + " and "
                    + GrpcIpcUtils.PRIVATE_KEY_FILE_PATH + " must both be set", null);
        }
        try {
            return sslContextBuilder.build();
        } catch (SSLException | RuntimeException e) {
            throw tlsFailure("cannot set up TLS: " + e.getMessage(), e);
        }
    }

    private static IllegalStateException tlsFailure(String reason, Throwable cause) {
        return new IllegalStateException("Not starting the gRPC IPC server: " + GrpcIpcUtils.TLS_ENABLED
                + " is true, but " + reason + ".", cause);
    }

    @Override
    public Properties getProperties() {
        return properties;
    }

    private void startServerWithDelay(long delay) {
        executor.schedule(this::startServerNow, delay, TimeUnit.MILLISECONDS);
    }

    private void startServerNow() {
        server = serverBuilder.build();
        try {
            server.start();
            LOG.info("OpenNMS IPC gRPC server started with {} services", services.size());
        } catch (IOException e) {
            LOG.error("Exception while starting IPC Grpc Server", e);
        }
    }
}
