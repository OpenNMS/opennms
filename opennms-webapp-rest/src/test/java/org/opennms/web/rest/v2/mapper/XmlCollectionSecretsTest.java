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
package org.opennms.web.rest.v2.mapper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class XmlCollectionSecretsTest {

    @Test
    public void recognizesCredentialNames() {
        for (final String key : new String[]{"Authorization", "Proxy-Authorization", "key-store-password", "key-password",
                "trust-store-password", "X-Api-Key", "api_key", "X-Auth-Token", "Cookie", "client-secret", "passwd"}) {
            assertTrue(key, XmlCollectionSecrets.isSecretKey(key));
        }
        for (final String key : new String[]{"timeout", "retries", "disable-ssl-verification", "use-system-proxy", "Accept",
                "Content-Type", "key-store", "xslt-source-file", "pre-parse-html"}) {
            assertFalse(key, XmlCollectionSecrets.isSecretKey(key));
        }
        assertFalse(XmlCollectionSecrets.isSecretKey(null));
    }

    @Test
    public void masksOnlyTheUrlPassword() {
        assertEquals("http://admin:******@{ipaddr}:8080/status?x=1", XmlCollectionSecrets.maskUrl("http://admin:secret@{ipaddr}:8080/status?x=1"));
        assertEquals("sftp://user:******@host/file.xml", XmlCollectionSecrets.maskUrl("sftp://user:p4ss@host/file.xml"));
        assertEquals("no password", "http://admin@host/", XmlCollectionSecrets.maskUrl("http://admin@host/"));
        assertEquals("a port is no password", "http://{ipaddr}:8080/a@b", XmlCollectionSecrets.maskUrl("http://{ipaddr}:8080/a@b"));
        assertEquals("vault reference", "http://admin:${scv:web:password}@host/", XmlCollectionSecrets.maskUrl("http://admin:${scv:web:password}@host/"));
        assertNull(XmlCollectionSecrets.maskUrl(null));
    }
}
