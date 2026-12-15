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
package org.opennms.netmgt.threshd.api.config;

import java.util.Objects;

/**
 * A change to the threshold configuration was refused. The message is written for the person who made the
 * change, and the reason tells a caller which kind of refusal it is.
 */
public class ThresholdConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** The supplied configuration breaks a rule. */
        INVALID,
        /** The addressed item, or the configuration itself, does not exist. */
        NOT_FOUND,
        /** The addressed item comes from an extension and cannot be changed. */
        READ_ONLY,
        /** The change collides with other configuration, for example a name that is in use. */
        CONFLICT,
        /** The addressed item changed after the caller read it. */
        STALE
    }

    private final Reason reason;

    public ThresholdConfigException(final Reason reason, final String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason);
    }

    public Reason getReason() {
        return reason;
    }
}
