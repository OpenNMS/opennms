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
package org.opennms.features.scv.cli.commands;

import java.util.function.Function;

import org.opennms.features.scv.cli.ScvCli;
import org.opennms.features.scv.jceks.JCEKSSecureCredentialsVault;
import org.opennms.features.scv.utils.ScvUtils;

/**
 * Encrypts the keystore with a new random key and stores the key in the key file.
 * Only a vault that reads the key file can use the result, thus the command needs {@code OPENNMS_HOME}.
 */
public class RekeyCommand implements Function<ScvCli, Integer> {

    @Override
    public Integer apply(ScvCli scvCli) {
        final String opennmsHome = System.getenv("OPENNMS_HOME");
        if (opennmsHome == null || opennmsHome.isEmpty()) {
            System.err.println("Error: OPENNMS_HOME is not set. The rekey command is available on OpenNMS Core only.");
            return 1;
        }

        final JCEKSSecureCredentialsVault vault;
        try {
            vault = scvCli.getSecureCredentialsVault();
            vault.rekey();
        } catch (IllegalStateException e) {
            System.err.println("Error: " + e.getMessage());
            if (e.getCause() != null) {
                System.err.println("Cause: " + e.getCause());
            }
            return 1;
        }

        System.out.printf("The keystore %s has a new key. The key is in the file %s.%n", vault.getKeystoreFile(), vault.getKeyFile());
        System.out.println("Back up the key file together with the keystore.");

        final String propertyKey = ScvUtils.loadScvProperties(opennmsHome).getProperty(ScvUtils.KEYSTORE_KEY_PROPERTY);
        if (propertyKey != null && !propertyKey.isEmpty()) {
            System.out.printf("The property %s has no effect now. Remove it from the configuration.%n", ScvUtils.KEYSTORE_KEY_PROPERTY);
        }
        return 0;
    }
}
