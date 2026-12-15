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
package org.opennms.netmgt.snmp.commands.config;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.opennms.netmgt.config.snmp.Configuration;

/**
 * The attributes that the defaults, a definition and a profile have in common.
 *
 * <p>The names are the XML attribute names. The value that {@link #stored} gives is the value in the
 * configuration, or {@code null} if the attribute is not set. Some getters of {@link Configuration}
 * give a default value for an attribute that is not set; this class does not use them for that reason.</p>
 */
enum ConfigField {
    VERSION("version", false, Configuration::getVersion, (c, v) -> c.setVersion(lowerCase(v))),
    READ_COMMUNITY("read-community", true, Configuration::getReadCommunity, Configuration::setReadCommunity),
    WRITE_COMMUNITY("write-community", true, Configuration::getWriteCommunity, Configuration::setWriteCommunity),
    PORT("port", false, c -> c.hasPort() ? c.getPort().toString() : null, (c, v) -> c.setPort(integer("port", v))),
    TIMEOUT("timeout", false, c -> c.hasTimeout() ? c.getTimeout().toString() : null,
            (c, v) -> c.setTimeout(notNegative("timeout", v))),
    RETRY("retry", false, c -> c.hasRetry() ? c.getRetry().toString() : null, (c, v) -> c.setRetry(notNegative("retry", v))),
    MAX_VARS_PER_PDU("max-vars-per-pdu", false, c -> c.hasMaxVarsPerPdu() ? c.getMaxVarsPerPdu().toString() : null,
            (c, v) -> c.setMaxVarsPerPdu(notNegative("max-vars-per-pdu", v))),
    MAX_REPETITIONS("max-repetitions", false, c -> c.hasMaxRepetitions() ? c.getMaxRepetitions().toString() : null,
            (c, v) -> c.setMaxRepetitions(notNegative("max-repetitions", v))),
    MAX_REQUEST_SIZE("max-request-size", false, c -> c.hasMaxRequestSize() ? c.getMaxRequestSize().toString() : null,
            (c, v) -> c.setMaxRequestSize(integer("max-request-size", v))),
    PROXY_HOST("proxy-host", false, Configuration::getProxyHost, Configuration::setProxyHost),
    TTL("ttl", false, c -> c.hasTTL() ? c.getTTL().toString() : null, (c, v) -> c.setTTL(notNegativeLong("ttl", v))),
    SECURITY_NAME("security-name", false, Configuration::getSecurityName, Configuration::setSecurityName),
    SECURITY_LEVEL("security-level", false, c -> c.hasSecurityLevel() ? c.getSecurityLevel().toString() : null,
            ConfigField::setSecurityLevel),
    AUTH_PROTOCOL("auth-protocol", false, Configuration::getAuthProtocol, (c, v) -> c.setAuthProtocol(upperCase(v))),
    AUTH_PASSPHRASE("auth-passphrase", true, Configuration::getAuthPassphrase, Configuration::setAuthPassphrase),
    PRIVACY_PROTOCOL("privacy-protocol", false, Configuration::getPrivacyProtocol, (c, v) -> c.setPrivacyProtocol(upperCase(v))),
    PRIVACY_PASSPHRASE("privacy-passphrase", true, Configuration::getPrivacyPassphrase, Configuration::setPrivacyPassphrase),
    ENGINE_ID("engine-id", false, Configuration::getEngineId, Configuration::setEngineId),
    CONTEXT_ENGINE_ID("context-engine-id", false, Configuration::getContextEngineId, Configuration::setContextEngineId),
    CONTEXT_NAME("context-name", false, Configuration::getContextName, Configuration::setContextName),
    ENTERPRISE_ID("enterprise-id", false, Configuration::getEnterpriseId, Configuration::setEnterpriseId);

    private final String attribute;
    private final boolean secret;
    private final Function<Configuration, String> reader;
    private final BiConsumer<Configuration, String> writer;

    ConfigField(final String attribute, final boolean secret, final Function<Configuration, String> reader,
            final BiConsumer<Configuration, String> writer) {
        this.attribute = attribute;
        this.secret = secret;
        this.reader = reader;
        this.writer = writer;
    }

    /** The XML attribute name, which is also the name of the option without the two hyphens. */
    String attribute() {
        return attribute;
    }

    /** Tells if the value is a community string or a passphrase. */
    boolean isSecret() {
        return secret;
    }

    /** Gives the value in the configuration, or {@code null} if the attribute is not set. */
    String stored(final Configuration config) {
        final String value = reader.apply(config);
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * Sets the attribute from the text that the operator gave. A {@code null} or empty text removes the attribute.
     *
     * @throws RefusedChangeException if the text is not a permitted value
     */
    void store(final Configuration config, final String text) {
        if (secret && text != null) {
            if (ConfigShellSupport.MASKED.equals(text)) {
                throw new RefusedChangeException(ConfigShellSupport.maskedMessage(this));
            }
            // An empty value removes the attribute. A value of only spaces is almost always an error in the
            // command line, and it must not remove a stored secret.
            if (!text.isEmpty() && text.trim().isEmpty()) {
                throw new RefusedChangeException("The value of " + attribute + " has only spaces. To remove the attribute, give an "
                        + "empty value.");
            }
        }
        writer.accept(config, text == null || text.trim().isEmpty() ? null : (secret ? text : text.trim()));
    }

    static ConfigField named(final String attribute) {
        final String wanted = attribute == null ? "" : attribute.trim().toLowerCase(Locale.ROOT);
        for (final ConfigField field : values()) {
            if (field.attribute.equals(wanted)) {
                return field;
            }
        }
        throw new RefusedChangeException("'" + attribute + "' is not the name of an attribute. The names are: " + names() + ".");
    }

    static String names() {
        final StringBuilder names = new StringBuilder();
        for (final ConfigField field : values()) {
            names.append(names.length() == 0 ? "" : ", ").append(field.attribute);
        }
        return names.toString();
    }

    private static void setSecurityLevel(final Configuration config, final String text) {
        final Integer level = integer("security-level", text);
        // The setter replaces a level that is not permitted with level 1 and gives no error.
        if (level != null && (level < 1 || level > 3)) {
            throw new RefusedChangeException("The value of security-level must be 1 (noAuthNoPriv), 2 (authNoPriv) or 3 (authPriv), but was '"
                    + text.trim() + "'.");
        }
        config.setSecurityLevel(level);
    }

    private static Integer integer(final String attribute, final String text) {
        final Long value = number(attribute, text);
        if (value != null && (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)) {
            throw new RefusedChangeException("The value of " + attribute + " is too large: '" + text.trim() + "'.");
        }
        return value == null ? null : Integer.valueOf(value.intValue());
    }

    private static Integer notNegative(final String attribute, final String text) {
        final Integer value = integer(attribute, text);
        if (value != null && value < 0) {
            throw new RefusedChangeException("The value of " + attribute + " must be 0 or more, but was '" + text.trim() + "'.");
        }
        return value;
    }

    private static Long notNegativeLong(final String attribute, final String text) {
        final Long value = number(attribute, text);
        if (value != null && value < 0) {
            throw new RefusedChangeException("The value of " + attribute + " must be 0 or more, but was '" + text.trim() + "'.");
        }
        return value;
    }

    private static Long number(final String attribute, final String text) {
        if (text == null) {
            return null;
        }
        try {
            return Long.valueOf(text.trim());
        } catch (final NumberFormatException e) {
            throw new RefusedChangeException("The value of " + attribute + " must be a whole number, but was '" + text.trim() + "'.");
        }
    }

    /** The version names in the schema are lower case. This lets the operator type V2C. */
    private static String lowerCase(final String text) {
        return text == null ? null : text.toLowerCase(Locale.ROOT);
    }

    /** The protocol names in the schema are upper case. This lets the operator type them in lower case. */
    private static String upperCase(final String text) {
        return text == null ? null : text.toUpperCase(Locale.ROOT);
    }
}
