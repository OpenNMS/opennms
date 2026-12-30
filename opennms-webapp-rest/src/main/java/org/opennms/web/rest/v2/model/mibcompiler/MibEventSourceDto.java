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
package org.opennms.web.rest.v2.model.mibcompiler;

import java.util.Objects;

/**
 * An event source with a definition that conflicts with a generated one: it defines the same UEI, or
 * it matches the same traps under another UEI.
 */
public class MibEventSourceDto {

    private String name;
    /**
     * Whether the source has an enabled definition of the UEI in the database. Disabled definitions are not
     * loaded; a trap match is listed only while the database still has its definition enabled.
     */
    private boolean enabled;
    /** The UEI of the existing definition: the generated UEI itself, or another UEI that matches the same traps. */
    private String uei;
    /**
     * Whether the existing definition matches only some instances of the traps, because it also requires
     * varbinds, a host or a community, for example.
     */
    private boolean partial;
    /**
     * The priority of the existing definition, 0 for none. OpenNMS tries a definition with a priority before
     * the definitions of all sources, whatever the position of its source.
     */
    private int priority;

    public MibEventSourceDto() {
    }

    public MibEventSourceDto(String name, boolean enabled, String uei, boolean partial) {
        this(name, enabled, uei, partial, 0);
    }

    public MibEventSourceDto(String name, boolean enabled, String uei, boolean partial, int priority) {
        this.name = name;
        this.enabled = enabled;
        this.uei = uei;
        this.partial = partial;
        this.priority = priority;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUei() {
        return uei;
    }

    public void setUei(String uei) {
        this.uei = uei;
    }

    public boolean isPartial() {
        return partial;
    }

    public void setPartial(boolean partial) {
        this.partial = partial;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MibEventSourceDto)) {
            return false;
        }
        final MibEventSourceDto that = (MibEventSourceDto) o;
        return enabled == that.enabled && partial == that.partial && priority == that.priority
                && Objects.equals(name, that.name) && Objects.equals(uei, that.uei);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, enabled, uei, partial, priority);
    }

    @Override
    public String toString() {
        return name + ": " + uei + (enabled ? "" : " (disabled)") + (partial ? " (partial)" : "")
                + (priority > 0 ? " (priority " + priority + ")" : "");
    }
}
