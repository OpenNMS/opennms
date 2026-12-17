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

import java.util.HashMap;
import java.util.Map;

import javax.rmi.ssl.SslRMIClientSocketFactory;

import org.junit.Assert;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.jmx.connection.JmxConnectionConfig;
import org.opennms.netmgt.jmx.connection.JmxConnectionConfigBuilder;

public class DefaultJmxConnectorEnvironmentTest {

    private static JmxConnectionConfig buildConfig(final Map<String, String> properties) {
        return JmxConnectionConfigBuilder.buildFrom(InetAddressUtils.getInetAddress("192.0.2.1"), properties).build();
    }

    @Test
    public void verifyRegistrySocketFactoryNotSetByDefault() {
        final Map<String, Object> env = DefaultJmxConnector.createEnvironment(buildConfig(new HashMap<>()));

        Assert.assertFalse(env.containsKey(DefaultJmxConnector.RMI_REGISTRY_SOCKET_FACTORY));
    }

    @Test
    public void verifyRegistrySocketFactoryNotSetWhenDisabled() {
        final Map<String, String> properties = new HashMap<>();
        properties.put("rmiRegistrySsl", "false");

        final Map<String, Object> env = DefaultJmxConnector.createEnvironment(buildConfig(properties));

        Assert.assertFalse(env.containsKey(DefaultJmxConnector.RMI_REGISTRY_SOCKET_FACTORY));
    }

    @Test
    public void verifyRegistrySocketFactorySetWhenEnabled() {
        final Map<String, String> properties = new HashMap<>();
        properties.put("rmiRegistrySsl", "true");
        properties.put("username", "admin");
        properties.put("password", "admin");

        final Map<String, Object> env = DefaultJmxConnector.createEnvironment(buildConfig(properties));

        Assert.assertTrue(env.get("com.sun.jndi.rmi.factory.socket") instanceof SslRMIClientSocketFactory);
        Assert.assertArrayEquals(new String[]{"admin", "admin"}, (String[]) env.get("jmx.remote.credentials"));
    }
}
