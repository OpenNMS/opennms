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

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;

/**
 * Reads and changes the threshold groups, formerly {@code thresholds.xml}.
 *
 * <p>The group is the unit of change. A threshold or an expression has no identity of its own, so a change
 * to one of them is a change to its group; use {@link #modifyGroup} for that.</p>
 *
 * <p>Every method that changes the configuration applies the same rules, stores the result, creates the
 * event definitions that user-defined UEIs need and tells the thresholding service that the configuration
 * changed. A refused change throws a {@link ThresholdConfigException}; a failure to store the configuration
 * throws the exception of the configuration store.</p>
 *
 * <p>Some methods accept an {@code unchanged} test. It receives the stored item while the configuration is
 * locked and returns false when the item is not the one the caller read; the change is then refused as
 * {@link ThresholdConfigException.Reason#STALE}. Pass null to change the item whatever its state.</p>
 *
 * <p>Every method that changes the configuration takes an {@code origin}: a short name for the interface
 * that the change came through, for example {@code "Web UI"}. It becomes the source of the notification to
 * the thresholding service and the author of the event definitions that the change creates.</p>
 *
 * <p>Each change has a cost that does not depend on its size. The configuration is stored as one document.
 * The notification makes the thresholding service build all its thresholding sets again. When the change
 * creates an event definition, the full event configuration is loaded again. A caller that makes many
 * changes in a loop pays this cost for each change. To change many groups in one step, use
 * {@link #replaceGroups}.</p>
 */
public interface ThresholdGroupService {

    /** Service parameter through which a threshd package binds a service to a threshold group. */
    String THRESHOLDING_GROUP_PARAMETER = "thresholding-group";

    /** @return all groups, stored or provided by an extension, sorted by name */
    List<ThresholdGroupInfo> getGroups();

    /** @return the group with the given name, stored or provided by an extension */
    Optional<ThresholdGroupInfo> getGroup(String groupName);

    /**
     * @return the stored configuration, without the groups that extensions provide. It is shared with other
     *         readers and must not be modified.
     * @throws ThresholdConfigException when there is no stored configuration
     */
    ThresholdingConfig getStoredConfig();

    /** @return the names of the threshd packages, stored or provided by an extension, that use the group */
    Set<String> getPackagesUsing(String groupName);

    /** Adds a group. */
    void createGroup(String origin, Group group);

    /**
     * Replaces the group with the given name. When the replacement has a different name, the group is renamed
     * and the stored threshd packages that use it are updated.
     */
    void updateGroup(String origin, String groupName, Group group, Predicate<Group> unchanged);

    /**
     * Changes the group with the given name in place. The modifier receives a private copy of the stored
     * group while the configuration is locked and edits it; the result is then handled as in
     * {@link #updateGroup}. The modifier can throw a {@link ThresholdConfigException} to refuse the change.
     *
     * <p>The rules are applied only to what the modifier added or edited. A stored threshold that does not
     * obey the rules, for example from {@link #replaceGroups}, does not make a change to a different part
     * of the group fail.</p>
     */
    void modifyGroup(String origin, String groupName, Predicate<Group> unchanged, Consumer<Group> modifier);

    /**
     * Removes the group with the given name. A group that a threshd package uses is not removed. The
     * packages are read when the group is removed, without a lock on them: a package that starts to use the
     * group at the same moment is not seen.
     */
    void deleteGroup(String origin, String groupName, Predicate<Group> unchanged);

    /**
     * Replaces all stored groups. Each group name can occur one time only, a name must not collide with a
     * group that an extension provides, and a group that a threshd package uses must stay. As in
     * {@link #deleteGroup}, the packages are read without a lock on them. A missing list entry and a name
     * that is blank or that starts or ends with white space are refused. The other rules for the content of
     * a group are not applied: the caller checks the groups before it calls this, in the way that fits their
     * source.
     */
    void replaceGroups(String origin, List<Group> groups);
}
