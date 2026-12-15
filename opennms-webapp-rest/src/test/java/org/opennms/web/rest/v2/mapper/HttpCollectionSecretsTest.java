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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.opennms.netmgt.config.httpdatacollection.Header;
import org.opennms.netmgt.config.httpdatacollection.HttpCollection;
import org.opennms.netmgt.config.httpdatacollection.Uri;
import org.opennms.netmgt.config.httpdatacollection.Url;
import org.opennms.web.rest.v2.mapper.HttpCollectionSecrets.MaskedCredentialException;
import org.opennms.web.rest.v2.mapper.HttpCollectionSecrets.UserInfo;
import org.opennms.web.rest.v2.model.HttpCollectionDto;
import org.opennms.web.rest.v2.model.HttpHeaderDto;
import org.opennms.web.rest.v2.model.HttpUriDto;
import org.opennms.web.rest.v2.model.HttpUrlDto;

public class HttpCollectionSecretsTest {

    @Test
    public void recognizesSecretKeys() {
        assertTrue(HttpCollectionSecrets.isSecretKey("Authorization"));
        assertTrue(HttpCollectionSecrets.isSecretKey("X-API-Key"));
        assertTrue(HttpCollectionSecrets.isSecretKey("password"));
        assertTrue(HttpCollectionSecrets.isSecretKey("Cookie"));
        assertFalse(HttpCollectionSecrets.isSecretKey("Accept"));
        assertFalse(HttpCollectionSecrets.isSecretKey(null));
    }

    @Test
    public void splitsTheUserInfoOutsidePlaceholders() {
        final UserInfo plain = UserInfo.parse("admin:pa:ss");
        assertEquals("admin", plain.user);
        assertEquals("pa:ss", plain.password);

        final UserInfo vault = UserInfo.parse("${scv:web:username}:${scv:web:password}");
        assertEquals("${scv:web:username}", vault.user);
        assertEquals("${scv:web:password}", vault.password);

        final UserInfo userOnly = UserInfo.parse("${scv:web:username}");
        assertEquals("${scv:web:username}", userOnly.user);
        assertNull(userOnly.password);
        assertNull(UserInfo.parse(null));
    }

    @Test
    public void masksLiteralPasswordsOnly() {
        assertEquals("admin:******", masked("admin:secret"));
        assertEquals("${scv:web:username}:${scv:web:password}", masked("${scv:web:username}:${scv:web:password}"));
        assertEquals("admin", masked("admin"));
        assertEquals("admin:", masked("admin:"));
        assertNull(masked(null));
    }

    @Test
    public void unmaskPutsTheStoredValuesBack() {
        final HttpCollectionDto incoming = collection("status", "root:******", "AUTHORIZATION", "******");
        HttpCollectionSecrets.unmask(incoming, stored("status", "admin:secret", "Authorization", "Bearer abc"));

        final HttpUrlDto url = incoming.getUris().get(0).getUrl();
        assertEquals("root:secret", url.getUserInfo());
        assertEquals("Bearer abc", url.getHeaders().get(0).getValue());
    }

    @Test
    public void unmaskLeavesNewValuesAlone() {
        final HttpCollectionDto incoming = collection("status", "admin:new", "Authorization", "Bearer new");
        HttpCollectionSecrets.unmask(incoming, null);

        assertEquals("admin:new", incoming.getUris().get(0).getUrl().getUserInfo());
        assertEquals("Bearer new", incoming.getUris().get(0).getUrl().getHeaders().get(0).getValue());
    }

    @Test
    public void unmaskRefusesAMaskWithoutAStoredValue() {
        assertThrows(MaskedCredentialException.class,
                () -> HttpCollectionSecrets.unmask(collection("status", "admin:******", "Accept", "text/plain"), null));
        assertThrows(MaskedCredentialException.class,
                () -> HttpCollectionSecrets.unmask(collection("other", "admin:******", "Accept", "text/plain"),
                        stored("status", "admin:secret", "Authorization", "Bearer abc")));
        assertThrows(MaskedCredentialException.class,
                () -> HttpCollectionSecrets.unmask(collection("status", "admin:secret", "Cookie", "******"),
                        stored("status", "admin:secret", "Authorization", "Bearer abc")));
        assertThrows(MaskedCredentialException.class,
                () -> HttpCollectionSecrets.unmask(collection("status", "admin:******", "Accept", "text/plain"),
                        stored("status", "admin", "Authorization", "Bearer abc")));
    }

    private static String masked(final String userInfo) {
        final HttpCollectionDto collection = collection("status", userInfo, "Accept", "text/plain");
        HttpCollectionSecrets.mask(collection);
        return collection.getUris().get(0).getUrl().getUserInfo();
    }

    private static HttpCollectionDto collection(final String uriName, final String userInfo, final String headerName, final String headerValue) {
        final HttpUrlDto url = new HttpUrlDto();
        url.setPath("/");
        url.setUserInfo(userInfo);
        final HttpHeaderDto header = new HttpHeaderDto();
        header.setName(headerName);
        header.setValue(headerValue);
        url.setHeaders(new ArrayList<>(List.of(header)));
        final HttpUriDto uri = new HttpUriDto();
        uri.setName(uriName);
        uri.setUrl(url);
        final HttpCollectionDto collection = new HttpCollectionDto();
        collection.setName("c");
        collection.setUris(new ArrayList<>(List.of(uri)));
        return collection;
    }

    private static HttpCollection stored(final String uriName, final String userInfo, final String headerName, final String headerValue) {
        final Url url = new Url();
        url.setPath("/");
        url.setUserInfo(userInfo);
        url.setHeaders(new ArrayList<>(List.of(new Header(headerName, headerValue))));
        final Uri uri = new Uri();
        uri.setName(uriName);
        uri.setUrl(url);
        final HttpCollection collection = new HttpCollection();
        collection.setName("c");
        collection.setUris(new ArrayList<>(List.of(uri)));
        return collection;
    }
}
