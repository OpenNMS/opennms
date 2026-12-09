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
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.requireOrigin;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.requireUsableName;
import static org.opennms.netmgt.threshd.config.ThresholdConfigSupport.stale;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.dao.thresholding.api.WriteableThreshdDao;
import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.threshd.api.config.ThreshdPackageService;
import org.opennms.netmgt.threshd.api.config.ThresholdConfigRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Changes the threshd packages through {@link WriteableThreshdDao}.
 *
 * <p>Every change runs inside {@link WriteableThreshdDao#withWriteLock}, because the scheduled outages
 * service writes the same document to maintain the outage calendars of the packages.</p>
 */
public class DefaultThreshdPackageService implements ThreshdPackageService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultThreshdPackageService.class);

    private static final String NO_CONFIG_MESSAGE = "Threshd configuration not found.";

    private final WriteableThreshdDao threshdDao;

    private final EventForwarder eventForwarder;

    public DefaultThreshdPackageService(final WriteableThreshdDao threshdDao, final EventForwarder eventForwarder) {
        this.threshdDao = Objects.requireNonNull(threshdDao);
        this.eventForwarder = Objects.requireNonNull(eventForwarder);
    }

    // ------------------------------------------------------------------- reads

    @Override
    public List<Package> getPackages() {
        final ThreshdConfiguration config = threshdDao.getWriteableConfig();
        if (config == null) {
            return new ArrayList<>();
        }
        return config.getPackages().stream()
                .sorted(Comparator.comparing(Package::getName, Comparator.nullsLast(String::compareTo)))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<Package> getPackage(final String packageName) {
        return findPackage(threshdDao.getWriteableConfig(), packageName);
    }

    @Override
    public ThreshdConfiguration getStoredConfig() {
        final ThreshdConfiguration config = threshdDao.getWriteableConfig();
        if (config == null) {
            throw notFound(NO_CONFIG_MESSAGE);
        }
        return config;
    }

    // ------------------------------------------------------------------ writes

    @Override
    public void createPackage(final String origin, final Package pkg) {
        requireOrigin(origin);
        requireValid(pkg);
        final String packageName = pkg.getName();

        threshdDao.withWriteLock(config -> {
            requireConfig(config);
            if (findPackage(config, packageName).isPresent()) {
                throw conflict("Threshd package '" + packageName + "' already exists.");
            }

            final List<Package> packages = new ArrayList<>(config.getPackages());
            packages.add(pkg);
            config.setPackages(packages);

            threshdDao.saveConfig();
        });

        sendConfigChanged(origin);
    }

    @Override
    public void updatePackage(final String origin, final String packageName, final Package pkg,
                              final Predicate<Package> unchanged) {
        requireOrigin(origin);
        requireValid(pkg);

        threshdDao.withWriteLock(config -> {
            requireConfig(config);
            final Package existing = requirePackage(config, packageName);
            requireNameFree(config, packageName, pkg.getName());
            requireUnchanged(packageName, existing, unchanged);
            store(config, packageName, pkg);
        });

        sendConfigChanged(origin);
    }

    @Override
    public void modifyPackage(final String origin, final String packageName, final Predicate<Package> unchanged,
                              final Consumer<Package> modifier) {
        requireOrigin(origin);
        Objects.requireNonNull(modifier);

        threshdDao.withWriteLock(config -> {
            requireConfig(config);
            final Package existing = requirePackage(config, packageName);
            requireUnchanged(packageName, existing, unchanged);

            // The modifier gets a copy of this one package, not the package in the draft. The checks and
            // the store step below compare the new package with the draft as it was: a modifier that
            // changed the name in the draft would be refused as a duplicate of itself. The copy also keeps
            // a refused change out of the configuration when a DAO uses the default withWriteLock of its
            // interface, which hands out the configuration that readers see.
            final Package pkg = JaxbUtils.unmarshal(Package.class, JaxbUtils.marshal(existing), false);
            modifier.accept(pkg);

            // Only what the modifier changed: the stored package can have content that an upload put
            // there without a check, and that content must not make this change fail.
            final String message = ThresholdConfigRules.validatePackageChange(existing, pkg);
            if (message != null) {
                throw invalid(message);
            }
            requireNameFree(config, packageName, pkg.getName());
            store(config, packageName, pkg);
        });

        sendConfigChanged(origin);
    }

    @Override
    public void deletePackage(final String origin, final String packageName, final Predicate<Package> unchanged) {
        requireOrigin(origin);
        threshdDao.withWriteLock(config -> {
            requireConfig(config);
            final Package existing = requirePackage(config, packageName);
            // thresholding.xsd declares package with minOccurs=1, so an empty list would not validate.
            if (config.getPackages().size() == 1) {
                throw invalid("At least one threshd package is required; '" + packageName + "' cannot be deleted.");
            }
            requireUnchanged(packageName, existing, unchanged);

            config.setPackages(config.getPackages().stream()
                    .filter(candidate -> !packageName.equals(candidate.getName()))
                    .collect(Collectors.toList()));

            threshdDao.saveConfig();
        });

        sendConfigChanged(origin);
    }

    @Override
    public void replacePackages(final String origin, final List<Package> packages,
                                final Predicate<ThreshdConfiguration> unchanged) {
        requireOrigin(origin);
        Objects.requireNonNull(packages);

        final Set<String> names = new HashSet<>();
        for (final Package pkg : packages) {
            requireUsableName("threshd package", pkg == null ? null : pkg.getName());
            if (!names.add(pkg.getName())) {
                throw invalid("Duplicate package name '" + pkg.getName() + "'.");
            }
        }

        threshdDao.withWriteLock(config -> {
            requireConfig(config);
            if (unchanged != null && !unchanged.test(config)) {
                throw stale("The threshd configuration has changed since it was read.");
            }
            // config is the draft of the DAO for this write: saveConfig() persists it, not an argument.
            config.setPackages(packages);
            threshdDao.saveConfig();
        });

        sendConfigChanged(origin);
    }

    // ----------------------------------------------------------------- helpers

    private void store(final ThreshdConfiguration config, final String packageName, final Package replacement) {
        final List<Package> packages = new ArrayList<>();
        for (final Package candidate : config.getPackages()) {
            packages.add(packageName.equals(candidate.getName()) ? replacement : candidate);
        }
        config.setPackages(packages);

        threshdDao.saveConfig();
    }

    private static void requireValid(final Package pkg) {
        final String message = ThresholdConfigRules.validatePackage(pkg);
        if (message != null) {
            throw invalid(message);
        }
    }

    private static void requireConfig(final ThreshdConfiguration config) {
        if (config == null) {
            throw notFound(NO_CONFIG_MESSAGE);
        }
    }

    private static Package requirePackage(final ThreshdConfiguration config, final String packageName) {
        return findPackage(config, packageName)
                .orElseThrow(() -> notFound("Threshd package '" + packageName + "' does not exist."));
    }

    private static void requireNameFree(final ThreshdConfiguration config, final String packageName, final String newName) {
        if (!newName.equals(packageName) && findPackage(config, newName).isPresent()) {
            throw conflict("Threshd package '" + newName + "' already exists.");
        }
    }

    private static void requireUnchanged(final String packageName, final Package existing, final Predicate<Package> unchanged) {
        if (unchanged != null && !unchanged.test(existing)) {
            throw stale("Threshd package '" + packageName + "' has changed since it was read.");
        }
    }

    private static Optional<Package> findPackage(final ThreshdConfiguration config, final String packageName) {
        if (config == null || packageName == null) {
            return Optional.empty();
        }
        return config.getPackages().stream()
                .filter(pkg -> packageName.equals(pkg.getName()))
                .findFirst();
    }

    private void sendConfigChanged(final String origin) {
        ThresholdConfigSupport.sendConfigChanged(eventForwarder, LOG, "threshd", origin);
    }
}
