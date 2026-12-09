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
package org.opennms.bootstrap;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.file.Files;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BootstrapSystemPropertiesTest {
    private static final String ACTIVEMQ = "org.apache.activemq.broker.BouncyCastleNotAdded";
    private static final String SSHD = "org.apache.sshd.security.provider.BC.useNamed";

    @Rule
    public TemporaryFolder home = new TemporaryFolder();

    private File opennmsProperties;

    @Before
    public void setUp() throws Exception {
        // Bootstrap resolves the home directory when the class loads and needs this file to exist
        opennmsProperties = new File(home.newFolder("etc"), "opennms.properties");
        Files.writeString(opennmsProperties.toPath(), "");
        System.setProperty("opennms.home", home.getRoot().getAbsolutePath());
        clear();
    }

    @After
    public void clear() {
        Bootstrap.DEFAULT_SYSTEM_PROPERTIES.keySet().forEach(System::clearProperty);
    }

    @Test
    public void defaultsApplyWhenNothingSetsThem() throws Exception {
        Bootstrap.loadSystemProperties(home.getRoot());

        assertEquals("true", System.getProperty(ACTIVEMQ));
        assertEquals("false", System.getProperty(SSHD));
    }

    @Test
    public void propertiesFileOverridesDefault() throws Exception {
        Files.writeString(opennmsProperties.toPath(), ACTIVEMQ + "=false\n");

        Bootstrap.loadSystemProperties(home.getRoot());

        assertEquals("false", System.getProperty(ACTIVEMQ));
        assertEquals("false", System.getProperty(SSHD));
    }

    @Test
    public void commandLineOverridesDefault() throws Exception {
        System.setProperty(SSHD, "true");

        Bootstrap.loadSystemProperties(home.getRoot());

        assertEquals("true", System.getProperty(SSHD));
    }
}
