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

import java.util.Collection;
import java.util.Objects;

public class Matcher {
    private final String label;
    private final String valueToMatch;

    public Matcher(String label, String valueToMatch) {
        this.label = Objects.requireNonNull(label);
        this.valueToMatch = valueToMatch;
    }

    public boolean matches(String input) {
        return QueryUtils.matches(valueToMatch, input);
    }

    public boolean matchesAny(Collection<String> tokens) {
        return QueryUtils.matchesAny(valueToMatch, tokens);
    }

    public String getLabel() {
        return label;
    }

    public String getValue() {
        return valueToMatch;
    }
}