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

import static org.opennms.web.rest.support.SecurityHelper.MASKED_PASSWORD;
import static org.opennms.web.rest.support.SecurityHelper.isMaskedPassword;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import org.opennms.netmgt.config.httpdatacollection.HttpCollection;
import org.opennms.netmgt.config.httpdatacollection.Uri;
import org.opennms.netmgt.config.httpdatacollection.Url;
import org.opennms.web.rest.v2.model.HttpCollectionDto;
import org.opennms.web.rest.v2.model.HttpHeaderDto;
import org.opennms.web.rest.v2.model.HttpUriDto;
import org.opennms.web.rest.v2.model.HttpUrlDto;
import org.opennms.web.rest.v2.model.ParameterDto;

/**
 * Masks the credentials of an HTTP collection in the JSON the REST API returns, and puts the stored values back when
 * a client sends the mask unchanged.
 *
 * <p>A credential is the password of a URL's user-info ({@code user:password}), and the value of a header or a
 * parameter whose name looks like one (e.g. {@code Authorization}, {@code X-API-Key}, {@code password}).
 * A value that refers to the secure credentials vault ({@code ${scv:alias:password}}) holds no secret and is returned
 * as it is. The download and the upload of the whole configuration are not masked: they are meant to move it.</p>
 */
public final class HttpCollectionSecrets {

    /** the names of the headers and parameters whose values are credentials */
    private static final Pattern SECRET_KEY = Pattern.compile(
            "(?i).*(password|passwd|pwd|secret|token|authorization|api[-_]?key|cookie|credential).*");

    private static final Pattern SCV_REFERENCE = Pattern.compile("\\$\\{scv:[^}]+}");

    private HttpCollectionSecrets() {
    }

    /**
     * @return true if the value of a header or parameter with this name is a credential
     */
    public static boolean isSecretKey(final String key) {
        return key != null && SECRET_KEY.matcher(key).matches();
    }

    /**
     * Replaces every credential of the collection with {@link org.opennms.web.rest.support.SecurityHelper#MASKED_PASSWORD}.
     */
    public static void mask(final HttpCollectionDto collection) {
        for (final HttpUrlDto url : urls(collection)) {
            final UserInfo userInfo = UserInfo.parse(url.getUserInfo());
            if (userInfo != null && isLiteralSecret(userInfo.password)) {
                url.setUserInfo(userInfo.withPassword(MASKED_PASSWORD));
            }
            for (final HttpHeaderDto header : headers(url)) {
                if (isSecretKey(header.getName()) && isLiteralSecret(header.getValue())) {
                    header.setValue(MASKED_PASSWORD);
                }
            }
            for (final ParameterDto parameter : parameters(url)) {
                if (isSecretKey(parameter.getKey()) && isLiteralSecret(parameter.getValue())) {
                    parameter.setValue(MASKED_PASSWORD);
                }
            }
        }
    }

    /**
     * Puts the stored value back wherever {@code incoming} carries the mask. A URI is matched to the stored URI with the
     * same name, preferring the one at the same position; a header to the stored one with the same name (ignoring case),
     * a parameter to the stored one with the same key. A mask with no stored counterpart can't be resolved: the URI or
     * the entry is new, or was renamed.
     *
     * @param stored the stored collection the client edited, null if there is none
     * @throws MaskedCredentialException if a mask can't be resolved
     */
    public static void unmask(final HttpCollectionDto incoming, final HttpCollection stored) {
        final List<HttpUriDto> uris = incoming == null || incoming.getUris() == null ? List.of() : incoming.getUris();
        for (int i = 0; i < uris.size(); i++) {
            final HttpUriDto uri = uris.get(i);
            if (uri == null || uri.getUrl() == null || !containsMask(uri.getUrl())) {
                continue;
            }
            final String uriName = trim(uri.getName());
            final Url storedUrl = findStoredUri(uriName, i, stored).map(Uri::getUrl)
                    .orElseThrow(() -> new MaskedCredentialException(String.format(
                            "URI '%s' carries a masked credential (%s), but there is no stored URI with that name to keep it from: enter the credential.",
                            uriName, MASKED_PASSWORD)));
            final HttpUrlDto url = uri.getUrl();

            final UserInfo userInfo = UserInfo.parse(url.getUserInfo());
            if (userInfo != null && isMaskedPassword(userInfo.password)) {
                final UserInfo storedUserInfo = UserInfo.parse(storedUrl.getUserInfo().orElse(null));
                if (storedUserInfo == null || storedUserInfo.password == null || storedUserInfo.password.isEmpty()) {
                    throw new MaskedCredentialException(String.format(
                            "The user info of URI '%s' carries a masked password, but the stored URI has none: enter the password.", uriName));
                }
                url.setUserInfo(userInfo.withPassword(storedUserInfo.password));
            }
            for (final HttpHeaderDto header : headers(url)) {
                if (isMaskedPassword(header.getValue())) {
                    header.setValue(storedUrl.getHeaders().stream()
                            .filter(h -> h.getName() != null && h.getName().equalsIgnoreCase(trim(header.getName())))
                            .map(h -> h.getValue())
                            .findFirst()
                            .orElseThrow(() -> unresolved("header", header.getName(), uriName)));
                }
            }
            for (final ParameterDto parameter : parameters(url)) {
                if (isMaskedPassword(parameter.getValue())) {
                    parameter.setValue(storedUrl.getParameters().stream()
                            .filter(p -> Objects.equals(p.getKey(), trim(parameter.getKey())))
                            .map(p -> p.getValue())
                            .findFirst()
                            .orElseThrow(() -> unresolved("parameter", parameter.getKey(), uriName)));
                }
            }
        }
    }

    /** A masked credential that has no stored value to keep. */
    public static final class MaskedCredentialException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        MaskedCredentialException(final String message) {
            super(message);
        }
    }

    private static MaskedCredentialException unresolved(final String kind, final String name, final String uriName) {
        return new MaskedCredentialException(String.format(
                "The %s '%s' of URI '%s' is masked (%s), but the stored URI has no such %s to keep it from: enter the value.",
                kind, name, uriName, MASKED_PASSWORD, kind));
    }

    private static boolean containsMask(final HttpUrlDto url) {
        final UserInfo userInfo = UserInfo.parse(url.getUserInfo());
        return (userInfo != null && isMaskedPassword(userInfo.password))
                || headers(url).stream().anyMatch(h -> isMaskedPassword(h.getValue()))
                || parameters(url).stream().anyMatch(p -> isMaskedPassword(p.getValue()));
    }

    private static Optional<Uri> findStoredUri(final String name, final int index, final HttpCollection stored) {
        if (stored == null) {
            return Optional.empty();
        }
        final List<Uri> storedUris = stored.getUris();
        if (index < storedUris.size() && Objects.equals(trim(storedUris.get(index).getName()), name)) {
            return Optional.of(storedUris.get(index));
        }
        return storedUris.stream().filter(candidate -> Objects.equals(trim(candidate.getName()), name)).findFirst();
    }

    private static boolean isLiteralSecret(final String value) {
        return value != null && !value.isEmpty() && !isMaskedPassword(value) && !SCV_REFERENCE.matcher(value).find();
    }

    private static List<HttpUrlDto> urls(final HttpCollectionDto collection) {
        if (collection == null || collection.getUris() == null) {
            return List.of();
        }
        return collection.getUris().stream().filter(Objects::nonNull).map(HttpUriDto::getUrl).filter(Objects::nonNull).toList();
    }

    private static List<HttpHeaderDto> headers(final HttpUrlDto url) {
        return url.getHeaders() == null ? List.of() : url.getHeaders().stream().filter(Objects::nonNull).toList();
    }

    private static List<ParameterDto> parameters(final HttpUrlDto url) {
        return url.getParameters() == null ? List.of() : url.getParameters().stream().filter(Objects::nonNull).toList();
    }

    private static String trim(final String value) {
        return value == null ? null : value.trim();
    }

    /**
     * The user-info of a URL, {@code user:password}. The password starts after the first colon that is not part of a
     * placeholder such as {@code ${scv:alias:username}}.
     */
    static final class UserInfo {
        final String user;
        /** null if the user-info has no colon */
        final String password;

        private UserInfo(final String user, final String password) {
            this.user = user;
            this.password = password;
        }

        /**
         * @return the parts of the user-info, null for null
         */
        static UserInfo parse(final String userInfo) {
            if (userInfo == null) {
                return null;
            }
            int depth = 0;
            for (int i = 0; i < userInfo.length(); i++) {
                final char c = userInfo.charAt(i);
                if (c == '$' && i + 1 < userInfo.length() && userInfo.charAt(i + 1) == '{') {
                    depth++;
                    i++;
                } else if (c == '}' && depth > 0) {
                    depth--;
                } else if (c == ':' && depth == 0) {
                    return new UserInfo(userInfo.substring(0, i), userInfo.substring(i + 1));
                }
            }
            return new UserInfo(userInfo, null);
        }

        String withPassword(final String newPassword) {
            return user + ":" + newPassword;
        }
    }
}
