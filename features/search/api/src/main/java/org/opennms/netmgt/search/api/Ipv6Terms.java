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
package org.opennms.netmgt.search.api;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.common.base.Strings;
import com.google.common.net.InetAddresses;

/**
 * IPv6 addresses are stored with all eight groups and all leading zeros (<code>2001:0db8:0000:...</code>),
 * whereas they are usually entered in a shorter notation. This translates a search term to the stored notation.
 */
public abstract class Ipv6Terms {

    private static final Pattern NOTATION = Pattern.compile("[0-9a-f]{0,4}(?::[0-9a-f]{0,4})+");
    private static final String COMPRESSION = "::";
    private static final String ZERO_GROUP = "0000";

    private Ipv6Terms() {}

    /**
     * @return the texts a stored address contains if it matches the term, without the term itself.
     *         Empty if the term is not written in IPv6 notation.
     */
    public static List<String> expand(final String term) {
        final String input = term.toLowerCase(Locale.ROOT);
        final int compression = input.indexOf(COMPRESSION);
        if (!NOTATION.matcher(input).matches() || input.contains(":::") || compression != input.lastIndexOf(COMPRESSION)) {
            return List.of();
        }
        final Set<String> expanded = new LinkedHashSet<>();
        if (compression >= 0) {
            if (InetAddresses.isInetAddress(input)) {
                final InetAddress address = InetAddresses.forString(input);
                if (address instanceof Inet6Address) {
                    expanded.add(format(address.getAddress()));
                }
            }
            // While the address is being entered, the groups before the compression are all that is known
            final String[] leadingGroups = input.substring(0, compression).split(":", -1);
            if (compression > 0 && allComplete(leadingGroups)) {
                expanded.add(String.join(":", pad(leadingGroups)) + ":" + ZERO_GROUP);
            }
        } else {
            final String[] groups = input.split(":", -1);
            final int last = groups.length - 1;
            if (groups.length > 8 || !allComplete(Arrays.copyOfRange(groups, Math.min(1, last), last))) {
                return List.of();
            }
            final String[] padded = pad(groups);
            final String lastGroup = groups[last];
            if (lastGroup.isEmpty() || groups.length == 8) {
                expanded.add(String.join(":", padded));
            } else {
                // The last group may still be incomplete, so any number of leading zeros may be missing
                for (int length = lastGroup.length(); length <= 4; length++) {
                    padded[last] = Strings.padStart(lastGroup, length, '0');
                    expanded.add(String.join(":", padded));
                }
            }
        }
        expanded.remove(input);
        return new ArrayList<>(expanded);
    }

    private static boolean allComplete(final String[] groups) {
        for (String group : groups) {
            if (group.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    // Empty groups mark a leading or trailing colon and are kept
    private static String[] pad(final String[] groups) {
        final String[] padded = new String[groups.length];
        for (int i = 0; i < groups.length; i++) {
            padded[i] = groups[i].isEmpty() ? "" : Strings.padStart(groups[i], 4, '0');
        }
        return padded;
    }

    private static String format(final byte[] address) {
        final StringBuilder formatted = new StringBuilder(39);
        for (int i = 0; i < address.length; i += 2) {
            if (i > 0) {
                formatted.append(':');
            }
            formatted.append(String.format("%02x%02x", address[i], address[i + 1]));
        }
        return formatted.toString();
    }
}
