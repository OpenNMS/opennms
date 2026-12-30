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
package org.opennms.netmgt.threshd.config;

import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.conflict;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.invalid;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.notFound;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.readOnly;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.requireOrigin;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.requireUsableName;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.stale;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.dao.thresholding.api.WriteableThreshdDao;
import org.opennms.netmgt.config.dao.thresholding.api.WriteableThresholdingDao;
import org.opennms.netmgt.config.threshd.Basethresholddef;
import org.opennms.netmgt.config.threshd.Group;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.Parameter;
import org.opennms.netmgt.config.threshd.Service;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigRules;
import org.opennms.netmgt.threshd.api.config.ThresholdEventDefinitionService;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupInfo;
import org.opennms.netmgt.threshd.api.config.ThresholdGroupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Changes the threshold groups through {@link WriteableThresholdingDao}.
 *
 * <p>The threshold group is the unit of change. That is not only a preference: a threshold has no identity
 * in the schema and can only be addressed by its index, and every {@code saveConfig()} triggers a
 * synchronous reload that replaces the whole object graph. An index is therefore only good while the
 * configuration is locked.</p>
 */
public class DefaultThresholdGroupService implements ThresholdGroupService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultThresholdGroupService.class);

    private static final String NO_CONFIG_MESSAGE = "Thresholding configuration not found.";

    private final WriteableThresholdingDao thresholdingDao;

    private final WriteableThreshdDao threshdDao;

    private final ThresholdEventDefinitionService eventDefinitionService;

    private final EventForwarder eventForwarder;

    public DefaultThresholdGroupService(final WriteableThresholdingDao thresholdingDao,
                                        final WriteableThreshdDao threshdDao,
                                        final ThresholdEventDefinitionService eventDefinitionService,
                                        final EventForwarder eventForwarder) {
        this.thresholdingDao = Objects.requireNonNull(thresholdingDao);
        this.threshdDao = Objects.requireNonNull(threshdDao);
        this.eventDefinitionService = Objects.requireNonNull(eventDefinitionService);
        this.eventForwarder = Objects.requireNonNull(eventForwarder);
    }

    // ------------------------------------------------------------------- reads

    @Override
    public List<ThresholdGroupInfo> getGroups() {
        final ThresholdingConfig merged = thresholdingDao.getReadOnlyConfig();
        if (merged == null) {
            return new ArrayList<>();
        }

        final Set<String> writeableNames = writeableGroupNames();
        return merged.getGroups().stream()
                .sorted(Comparator.comparing(Group::getName, Comparator.nullsLast(String::compareTo)))
                .map(group -> new ThresholdGroupInfo(group, !writeableNames.contains(group.getName())))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<ThresholdGroupInfo> getGroup(final String groupName) {
        return findGroup(thresholdingDao.getReadOnlyConfig(), groupName)
                .map(group -> new ThresholdGroupInfo(group, !writeableGroupNames().contains(groupName)));
    }

    @Override
    public ThresholdingConfig getStoredConfig() {
        final ThresholdingConfig config = thresholdingDao.getWriteableConfig();
        if (config == null) {
            throw notFound(NO_CONFIG_MESSAGE);
        }
        return config;
    }

    @Override
    public Set<String> getPackagesUsing(final String groupName) {
        return packagesReferencing(threshdDao.getReadOnlyConfig(), groupName);
    }

    // ------------------------------------------------------------------ writes

    @Override
    public void createGroup(final String origin, final Group group) {
        requireOrigin(origin);
        requireValid(group);
        final String groupName = group.getName();
        final AtomicBoolean eventsCreated = new AtomicBoolean();

        try {
            thresholdingDao.withWriteLock(config -> {
                requireConfig(config);
                requireNameFree(config, groupName);

                eventsCreated.set(eventDefinitionService.ensureEventDefinitions(group.getThresholdsAndExpressions(), origin));

                final List<Group> groups = new ArrayList<>(config.getGroups());
                groups.add(group);
                // setGroups rebuilds the name index; mutating the list in place would leave it stale.
                config.setGroups(groups);

                thresholdingDao.saveConfig();
            });
        } finally {
            reloadEventDefinitionsIf(eventsCreated.get());
        }

        sendConfigChanged(origin);
    }

    @Override
    public void updateGroup(final String origin, final String groupName, final Group group,
                            final Predicate<Group> unchanged) {
        requireOrigin(origin);
        requireValid(group);
        final AtomicBoolean eventsCreated = new AtomicBoolean();

        try {
            thresholdingDao.withWriteLock(config -> {
                requireConfig(config);
                final Group existing = requireStoredGroup(config, groupName);
                requireRenamePossible(config, groupName, group.getName());
                requireUnchanged(groupName, existing, unchanged);
                store(origin, config, groupName, group, eventsCreated);
            });
        } finally {
            reloadEventDefinitionsIf(eventsCreated.get());
        }

        // One notification covers both documents: the thresholding sets are rebuilt from both either way.
        sendConfigChanged(origin);
    }

    @Override
    public void modifyGroup(final String origin, final String groupName, final Predicate<Group> unchanged,
                            final Consumer<Group> modifier) {
        requireOrigin(origin);
        Objects.requireNonNull(modifier);
        final AtomicBoolean eventsCreated = new AtomicBoolean();

        try {
            thresholdingDao.withWriteLock(config -> {
                requireConfig(config);
                final Group existing = requireStoredGroup(config, groupName);
                // Before the modifier runs: it can address a threshold by index, and the index is only
                // right for the group that the caller read.
                requireUnchanged(groupName, existing, unchanged);

                // The modifier gets a copy of this one group, not the group in the draft. The checks and
                // the store step below compare the new group with the draft as it was: a modifier that
                // changed the name in the draft would be refused as a duplicate of itself. The copy also keeps
                // a refused change out of the configuration when a DAO uses the default withWriteLock of its
                // interface, which hands out the configuration that readers see.
                final Group group = JaxbUtils.unmarshal(Group.class, JaxbUtils.marshal(existing), false);
                modifier.accept(group);

                // Only what the modifier changed: the stored group can have content that an upload put
                // there without a check, and that content must not make this change fail.
                final String message = ThresholdConfigRules.validateGroupChange(existing, group);
                if (message != null) {
                    throw invalid(message);
                }
                requireRenamePossible(config, groupName, group.getName());
                store(origin, config, groupName, group, eventsCreated);
            });
        } finally {
            reloadEventDefinitionsIf(eventsCreated.get());
        }

        sendConfigChanged(origin);
    }

    @Override
    public void deleteGroup(final String origin, final String groupName, final Predicate<Group> unchanged) {
        requireOrigin(origin);
        thresholdingDao.withWriteLock(config -> {
            requireConfig(config);
            final Group existing = requireStoredGroup(config, groupName);
            requireUnchanged(groupName, existing, unchanged);

            final Set<String> users = packagesReferencing(threshdDao.getReadOnlyConfig(), groupName);
            if (!users.isEmpty()) {
                throw conflict("Threshold group '" + groupName + "' is used by threshd packages: "
                        + String.join(", ", users) + ".");
            }

            final List<Group> groups = config.getGroups().stream()
                    .filter(candidate -> !groupName.equals(candidate.getName()))
                    .collect(Collectors.toList());
            config.setGroups(groups);

            thresholdingDao.saveConfig();
        });

        sendConfigChanged(origin);
    }

    @Override
    public void replaceGroups(final String origin, final List<Group> groups) {
        requireOrigin(origin);
        Objects.requireNonNull(groups);

        final Set<String> newNames = new HashSet<>();
        for (final Group group : groups) {
            requireUsableName("threshold group", group == null ? null : group.getName());
            if (!newNames.add(group.getName())) {
                throw invalid("The uploaded configuration contains threshold group '" + group.getName()
                        + "' more than once.");
            }
        }

        final AtomicBoolean eventsCreated = new AtomicBoolean();

        try {
            thresholdingDao.withWriteLock(config -> {
                requireConfig(config);

                final Set<String> extensionGroups = extensionGroupNames(config);
                for (final String name : newNames) {
                    if (extensionGroups.contains(name)) {
                        throw extensionConflict(name);
                    }
                }

                // The same rule as for a delete: a group a package still uses must not disappear.
                final Map<String, Set<String>> missing = new LinkedHashMap<>();
                final ThreshdConfiguration threshd = threshdDao.getReadOnlyConfig();
                if (threshd != null) {
                    for (final Package pkg : threshd.getPackages()) {
                        for (final String name : groupsReferencedBy(pkg)) {
                            if (!newNames.contains(name) && !extensionGroups.contains(name)) {
                                missing.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(pkg.getName());
                            }
                        }
                    }
                }
                if (!missing.isEmpty()) {
                    throw conflict("The uploaded configuration drops threshold groups that threshd packages still use: "
                            + missing.entrySet().stream()
                                    .map(e -> "'" + e.getKey() + "' (used by " + String.join(", ", e.getValue()) + ")")
                                    .collect(Collectors.joining(", ")) + ".");
                }

                final List<Basethresholddef> defs = new ArrayList<>();
                groups.forEach(group -> defs.addAll(group.getThresholdsAndExpressions()));
                eventsCreated.set(eventDefinitionService.ensureEventDefinitions(defs, origin));

                config.setGroups(groups);
                thresholdingDao.saveConfig();
            });
        } finally {
            reloadEventDefinitionsIf(eventsCreated.get());
        }

        sendConfigChanged(origin);
    }

    // ----------------------------------------------------------------- helpers

    /**
     * Puts {@code replacement} in the place of the stored group {@code groupName} and saves. When the name
     * changes, the stored threshd packages that use the group are changed with it.
     */
    private void store(final String origin, final ThresholdingConfig config, final String groupName, final Group replacement,
                       final AtomicBoolean eventsCreated) {
        final String newName = replacement.getName();

        eventsCreated.set(eventDefinitionService.ensureEventDefinitions(replacement.getThresholdsAndExpressions(), origin));

        final List<Group> previousGroups = new ArrayList<>(config.getGroups());
        final List<Group> groups = new ArrayList<>();
        for (final Group candidate : previousGroups) {
            groups.add(groupName.equals(candidate.getName()) ? replacement : candidate);
        }
        config.setGroups(groups);

        if (newName.equals(groupName)) {
            thresholdingDao.saveConfig();
            return;
        }

        // Lock order: thresholding, then threshd. Nothing takes them the other way round.
        threshdDao.withWriteLock(threshd -> {
            final boolean referenced = renameReferences(threshd, groupName, newName);
            thresholdingDao.saveConfig();
            if (!referenced) {
                return;
            }
            try {
                threshdDao.saveConfig();
            } catch (final RuntimeException e) {
                // The group is already stored under its new name; put the old one back so the
                // packages that still use it keep working.
                restoreGroups(config, previousGroups, e);
                throw e;
            }
        });
    }

    /**
     * Reloads eventconf into memory one time per change, and only when the change created event definitions.
     * Also after a failed save: the definitions are committed either way, and until the reload eventconf
     * would neither use them nor know not to create them again. Done here and not per event: the reload is
     * asynchronous and reads every event from the database.
     */
    private void reloadEventDefinitionsIf(final boolean eventsCreated) {
        if (eventsCreated) {
            eventDefinitionService.reloadEventDefinitions();
        }
    }

    private static void requireValid(final Group group) {
        final String message = ThresholdConfigRules.validateGroup(group);
        if (message != null) {
            throw invalid(message);
        }
    }

    private static void requireConfig(final ThresholdingConfig config) {
        if (config == null) {
            throw notFound(NO_CONFIG_MESSAGE);
        }
    }

    /**
     * Distinguishes "there is no such group" from "the group exists but is contributed by an extension", so
     * the caller is not told to create something that is already there.
     */
    private Group requireStoredGroup(final ThresholdingConfig config, final String groupName) {
        final Optional<Group> existing = findGroup(config, groupName);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (findGroup(thresholdingDao.getReadOnlyConfig(), groupName).isPresent()) {
            throw readOnly("Threshold group '" + groupName + "' is provided by an extension and cannot be modified.");
        }
        throw notFound("Threshold group '" + groupName + "' does not exist.");
    }

    /**
     * Refuses a name that is taken, either by a stored group or by one an extension provides. The merged
     * view keeps whichever duplicate comes last, so a clash with an extension group would silently shadow
     * one of the two definitions.
     */
    private void requireNameFree(final ThresholdingConfig draft, final String name) {
        if (findGroup(draft, name).isPresent()) {
            throw conflict("Threshold group '" + name + "' already exists.");
        }
        if (extensionGroupNames(draft).contains(name)) {
            throw extensionConflict(name);
        }
    }

    private void requireRenamePossible(final ThresholdingConfig draft, final String groupName, final String newName) {
        if (newName.equals(groupName)) {
            return;
        }
        requireNameFree(draft, newName);
        // Packages contributed by extensions cannot be rewritten, so they would be left pointing
        // at a group that no longer exists.
        final Set<String> extensionUsers = extensionPackagesReferencing(groupName);
        if (!extensionUsers.isEmpty()) {
            throw conflict("Threshold group '" + groupName + "' cannot be renamed: it is used by threshd "
                    + "packages provided by an extension: " + String.join(", ", extensionUsers) + ".");
        }
    }

    private static void requireUnchanged(final String groupName, final Group existing, final Predicate<Group> unchanged) {
        if (unchanged != null && !unchanged.test(existing)) {
            throw stale("Threshold group '" + groupName + "' has changed since it was read.");
        }
    }

    private static RuntimeException extensionConflict(final String name) {
        return conflict("Threshold group '" + name + "' already exists and is provided by an extension.");
    }

    private Set<String> writeableGroupNames() {
        final ThresholdingConfig writeable = thresholdingDao.getWriteableConfig();
        if (writeable == null) {
            return Set.of();
        }
        return writeable.getGroups().stream()
                .map(Group::getName)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * {@code ThresholdingConfig.getGroup} throws on an unknown name and does not return null, which would
     * turn every typing error into a failure.
     */
    private static Optional<Group> findGroup(final ThresholdingConfig config, final String groupName) {
        if (config == null || groupName == null) {
            return Optional.empty();
        }
        return config.getGroups().stream()
                .filter(group -> groupName.equals(group.getName()))
                .findFirst();
    }

    /** Names of the groups only extensions provide: in the merged view, but not stored. */
    private Set<String> extensionGroupNames(final ThresholdingConfig draft) {
        final ThresholdingConfig merged = thresholdingDao.getReadOnlyConfig();
        if (merged == null) {
            return Set.of();
        }
        final Set<String> stored = new HashSet<>();
        final ThresholdingConfig writeable = thresholdingDao.getWriteableConfig();
        if (writeable != null) {
            writeable.getGroups().forEach(group -> stored.add(group.getName()));
        }
        if (draft != null) {
            draft.getGroups().forEach(group -> stored.add(group.getName()));
        }
        return merged.getGroups().stream()
                .map(Group::getName)
                .filter(name -> name != null && !stored.contains(name))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Names of the threshd packages, stored or provided by an extension, whose services use {@code groupName}. */
    static Set<String> packagesReferencing(final ThreshdConfiguration threshd, final String groupName) {
        if (threshd == null) {
            return Set.of();
        }
        return threshd.getPackages().stream()
                .filter(pkg -> groupsReferencedBy(pkg).contains(groupName))
                .map(Package::getName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<String> extensionPackagesReferencing(final String groupName) {
        final Set<String> users = new LinkedHashSet<>(packagesReferencing(threshdDao.getReadOnlyConfig(), groupName));
        users.removeAll(packagesReferencing(threshdDao.getWriteableConfig(), groupName));
        return users;
    }

    private static Set<String> groupsReferencedBy(final Package pkg) {
        final Set<String> names = new LinkedHashSet<>();
        for (final Service service : pkg.getServices()) {
            for (final Parameter parameter : service.getParameters()) {
                if (THRESHOLDING_GROUP_PARAMETER.equals(parameter.getKey()) && parameter.getValue() != null) {
                    names.add(parameter.getValue());
                }
            }
        }
        return names;
    }

    /**
     * Points every {@code thresholding-group} parameter in the threshd draft that names {@code oldName} at
     * {@code newName}. The draft is a private copy, so editing it in place is safe.
     *
     * @return whether any parameter was changed
     */
    private static boolean renameReferences(final ThreshdConfiguration threshd, final String oldName, final String newName) {
        if (threshd == null) {
            return false;
        }
        boolean changed = false;
        for (final Package pkg : threshd.getPackages()) {
            for (final Service service : pkg.getServices()) {
                for (final Parameter parameter : service.getParameters()) {
                    if (THRESHOLDING_GROUP_PARAMETER.equals(parameter.getKey()) && oldName.equals(parameter.getValue())) {
                        parameter.setValue(newName);
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    private void restoreGroups(final ThresholdingConfig config, final List<Group> previousGroups, final RuntimeException cause) {
        try {
            config.setGroups(previousGroups);
            thresholdingDao.saveConfig();
        } catch (final RuntimeException e) {
            LOG.error("Could not restore the thresholding configuration after the threshd save failed; threshd "
                    + "packages may now reference a threshold group that no longer exists.", e);
            cause.addSuppressed(e);
        }
    }

    private void sendConfigChanged(final String origin) {
        ThresholdConfigSupport.sendConfigChanged(eventForwarder, LOG, "thresholding", origin);
    }
}
