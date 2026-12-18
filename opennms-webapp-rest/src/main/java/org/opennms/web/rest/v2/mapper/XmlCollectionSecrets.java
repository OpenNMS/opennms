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
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.opennms.protocols.xml.config.Request;
import org.opennms.protocols.xml.config.XmlDataCollection;
import org.opennms.protocols.xml.config.XmlSource;
import org.opennms.web.rest.v2.model.ParameterDto;
import org.opennms.web.rest.v2.model.XmlCollectionDto;
import org.opennms.web.rest.v2.model.XmlRequestDto;
import org.opennms.web.rest.v2.model.XmlSourceDto;

/**
 * Masks the credentials of the sources of an XML collection in the JSON the REST API returns, and puts the stored
 * values back when a client sends the mask unchanged.
 *
 * <p>A credential is the value of a request parameter or header whose name looks like one (e.g. {@code Authorization},
 * {@code key-store-password}), and the password of the user-info of a source URL ({@code http://user:password@host/}).
 * A value that refers to the secure credentials vault ({@code ${scv:alias:password}}) holds no secret and is returned
 * as it is. The download and the upload of the whole configuration are not masked: they are meant to move it.</p>
 */
public final class XmlCollectionSecrets {

    /** the names of the parameters and headers whose values are credentials */
    private static final Pattern SECRET_KEY = Pattern.compile(
            "(?i).*(password|passwd|pwd|secret|token|authorization|api[-_]?key|cookie|credential).*");

    private static final Pattern SCV_REFERENCE = Pattern.compile("\\$\\{scv:[^}]+}");

    /** scheme://user:password@ ; group 1 is everything up to the password, group 2 the password */
    private static final Pattern URL_PASSWORD = Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*://[^/?#@:]*:)([^/?#@]*)@");

    private XmlCollectionSecrets() {
    }

    /**
     * @return true if the value of a parameter or header with this name is a credential
     */
    public static boolean isSecretKey(final String key) {
        return key != null && SECRET_KEY.matcher(key).matches();
    }

    /**
     * Replaces every credential of the collection's sources with {@link org.opennms.web.rest.support.SecurityHelper#MASKED_PASSWORD}.
     */
    public static void mask(final XmlCollectionDto collection) {
        for (final XmlSourceDto source : sources(collection)) {
            source.setUrl(maskUrl(source.getUrl()));
            forEachEntry(source.getRequest(), (entry, isHeader) -> {
                if (isSecretKey(entry.getKey()) && isLiteralSecret(entry.getValue())) {
                    entry.setValue(MASKED_PASSWORD);
                }
            });
        }
    }

    /**
     * @return true if the collection carries a masked value anywhere
     */
    public static boolean containsMask(final XmlCollectionDto collection) {
        return sources(collection).stream().anyMatch(XmlCollectionSecrets::containsMask);
    }

    private static boolean containsMask(final XmlSourceDto source) {
        if (isMaskedPassword(urlPassword(source.getUrl()))) {
            return true;
        }
        final boolean[] found = {false};
        forEachEntry(source.getRequest(), (entry, isHeader) -> found[0] |= isMaskedPassword(entry.getValue()));
        return found[0];
    }

    /**
     * Puts the stored value back wherever {@code incoming} carries the mask. A source is matched to the stored source
     * with the same URL (passwords aside), preferring the one at the same position; a parameter or header to the stored
     * one with the same name. A mask for a credential that has no stored counterpart can't be resolved: the URL changed,
     * or the entry is new.
     *
     * @throws IllegalArgumentException if a mask can't be resolved
     */
    public static void unmask(final XmlCollectionDto incoming, final XmlDataCollection stored) {
        final List<XmlSourceDto> sources = sources(incoming);
        for (int i = 0; i < sources.size(); i++) {
            final XmlSourceDto source = sources.get(i);
            if (!containsMask(source)) {
                continue;
            }
            final XmlSource storedSource = findStoredSource(source.getUrl(), i, stored)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Source %s carries a masked credential (%s), but there is no stored source with that URL to keep it from: enter the credential.",
                            source.getUrl(), MASKED_PASSWORD)));
            if (isMaskedPassword(urlPassword(source.getUrl()))) {
                final String password = urlPassword(storedSource.getUrl());
                if (password == null || isMaskedPassword(password)) {
                    throw new IllegalArgumentException(String.format("Source %s carries a masked URL password, but the stored source has none: enter the password.",
                            source.getUrl()));
                }
                source.setUrl(withUrlPassword(source.getUrl(), password));
            }
            final Request storedRequest = storedSource.getRequest();
            forEachEntry(source.getRequest(), (entry, isHeader) -> {
                if (!isMaskedPassword(entry.getValue())) {
                    return;
                }
                final Optional<String> value = storedRequest == null ? Optional.empty() : isHeader
                        ? storedRequest.getHeaders().stream().filter(h -> h.getName() != null && h.getName().equalsIgnoreCase(trim(entry.getKey()))).map(h -> h.getValue()).findFirst()
                        : storedRequest.getParameters().stream().filter(p -> Objects.equals(p.getName(), trim(entry.getKey()))).map(p -> p.getValue()).findFirst();
                entry.setValue(value.orElseThrow(() -> new IllegalArgumentException(String.format(
                        "The %s '%s' of source %s is masked (%s), but the stored source has no such %s to keep it from: enter the value.",
                        isHeader ? "header" : "parameter", entry.getKey(), source.getUrl(), MASKED_PASSWORD, isHeader ? "header" : "parameter"))));
            });
        }
    }

    private static Optional<XmlSource> findStoredSource(final String url, final int index, final XmlDataCollection stored) {
        if (stored == null) {
            return Optional.empty();
        }
        final List<XmlSource> storedSources = stored.getXmlSources();
        final Function<XmlSource, Boolean> sameUrl = candidate -> Objects.equals(trim(maskUrl(candidate.getUrl())), trim(maskUrl(url)));
        if (index < storedSources.size() && sameUrl.apply(storedSources.get(index))) {
            return Optional.of(storedSources.get(index));
        }
        return storedSources.stream().filter(sameUrl::apply).findFirst();
    }

    static String maskUrl(final String url) {
        final String password = urlPassword(url);
        return password == null || password.isEmpty() || !isLiteralSecret(password) ? url : withUrlPassword(url, MASKED_PASSWORD);
    }

    /**
     * @return the password of the user-info of the URL, null if it has none
     */
    static String urlPassword(final String url) {
        if (url == null) {
            return null;
        }
        final Matcher matcher = URL_PASSWORD.matcher(url.trim());
        return matcher.find() ? matcher.group(2) : null;
    }

    private static String withUrlPassword(final String url, final String password) {
        final Matcher matcher = URL_PASSWORD.matcher(url.trim());
        return matcher.find() ? matcher.group(1) + password + "@" + url.trim().substring(matcher.end()) : url;
    }

    private static boolean isLiteralSecret(final String value) {
        return value != null && !value.isEmpty() && !isMaskedPassword(value) && !SCV_REFERENCE.matcher(value).find();
    }

    private static List<XmlSourceDto> sources(final XmlCollectionDto collection) {
        return collection == null || collection.getSources() == null ? List.of() : collection.getSources();
    }

    private interface EntryVisitor {
        void visit(ParameterDto entry, boolean isHeader);
    }

    private static void forEachEntry(final XmlRequestDto request, final EntryVisitor visitor) {
        if (request == null) {
            return;
        }
        if (request.getParameters() != null) {
            request.getParameters().stream().filter(Objects::nonNull).forEach(entry -> visitor.visit(entry, false));
        }
        if (request.getHeaders() != null) {
            request.getHeaders().stream().filter(Objects::nonNull).forEach(entry -> visitor.visit(entry, true));
        }
    }

    private static String trim(final String value) {
        return value == null ? null : value.trim();
    }
}
