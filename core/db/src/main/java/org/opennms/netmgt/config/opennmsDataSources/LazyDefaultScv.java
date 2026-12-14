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
package org.opennms.netmgt.config.opennmsDataSources;

import java.util.Map;
import java.util.Set;

import org.opennms.features.scv.api.Credentials;
import org.opennms.features.scv.api.SecureCredentialsVault;
import org.opennms.features.scv.jceks.JCEKSSecureCredentialsVault;

/**
 * The default vault, opened at the first access.
 * A datasource value without an SCV expression does not open the keystore.
 */
class LazyDefaultScv implements SecureCredentialsVault {

    private SecureCredentialsVault delegate;

    private synchronized SecureCredentialsVault delegate() {
        if (delegate == null) {
            delegate = JCEKSSecureCredentialsVault.defaultScv();
        }
        return delegate;
    }

    @Override
    public Set<String> getAliases() {
        return delegate().getAliases();
    }

    @Override
    public Credentials getCredentials(final String alias) {
        return delegate().getCredentials(alias);
    }

    @Override
    public Map<String, Credentials> getAllCredentials() {
        return delegate().getAllCredentials();
    }

    @Override
    public void setCredentials(final String alias, final Credentials credentials) {
        delegate().setCredentials(alias, credentials);
    }

    @Override
    public void deleteCredentials(final String alias) {
        delegate().deleteCredentials(alias);
    }
}
