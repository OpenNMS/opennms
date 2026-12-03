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
package org.opennms.karaf.extender;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.karaf.features.FeaturesService;
import org.apache.karaf.features.FeaturesService.Option;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Installs boot features in a single {@link FeaturesService#installFeatures(Set, EnumSet)} call,
 * after checking that a feature repository provides each of them.
 * <p>
 * If any entry is missing or invalid, nothing is installed: the container must not run with only
 * part of its configured features. Every bad entry is reported, with the files that list it,
 * so that the operator can fix all of them before the restart. Without the check, Karaf would
 * reject the call at the first name it can't find and report only that name.
 */
public class BootFeatureInstaller {
    private static final Logger LOG = LoggerFactory.getLogger(BootFeatureInstaller.class);

    private final FeaturesService featuresService;
    private final KarafExtender.ExtenderStatus extenderStatus;

    public BootFeatureInstaller(FeaturesService featuresService, KarafExtender.ExtenderStatus extenderStatus) {
        this.featuresService = Objects.requireNonNull(featuresService);
        this.extenderStatus = Objects.requireNonNull(extenderStatus);
    }

    /**
     * Installs the given features, or none of them if any can't be found or Karaf can't parse it.
     *
     * @param features the features to install, in order; the same feature may be listed by several sources
     * @param kind describes the features in messages, for example "non-KAR"
     * @return the number of distinct features that were installed, 0 if any of them is missing or invalid
     */
    public int install(Collection<Feature> features, String kind) {
        // Group by install string, keeping every source that listed the feature
        final Map<String, Entry> entries = new LinkedHashMap<>();
        for (Feature feature : features) {
            entries.computeIfAbsent(feature.toInstallString(), Entry::new).add(feature);
        }

        final Set<String> featuresToInstall = new LinkedHashSet<>();
        int invalid = 0;
        boolean lookupWorks = true;
        for (Entry entry : entries.values()) {
            if (!lookupWorks) {
                featuresToInstall.add(entry.installString);
                continue;
            }
            try {
                final org.apache.karaf.features.Feature[] matching = featuresService.getFeatures(entry.installString);
                if (matching != null && matching.length > 0) {
                    featuresToInstall.add(entry.installString);
                } else {
                    invalid++;
                    extenderStatus.error("Feature '{}' listed in {} was not found.{}",
                            entry.installString, entry.sources(), entry.notFoundAdvice());
                }
            } catch (IllegalArgumentException e) {
                // Karaf could not parse the name (a regular expression) or the version range
                invalid++;
                extenderStatus.error("Feature '{}' listed in {} is not a valid feature name or version ({}).{}",
                        entry.installString, entry.sources(), e.getMessage(), entry.advice());
            } catch (Exception e) {
                // For example, a feature repository failed to load. The same problem would happen for every
                // feature, so leave the decision to installFeatures(), which reports its own failure.
                LOG.warn("Could not look up feature '{}'. Installing the remaining {} features without checking them.",
                        entry.installString, kind, e);
                lookupWorks = false;
                featuresToInstall.add(entry.installString);
            }
        }

        if (invalid > 0) {
            extenderStatus.error(invalid == 1
                            ? "No {} features were installed, because {} of them is missing or invalid. Fix or exclude it, then restart."
                            : "No {} features were installed, because {} of them are missing or invalid. Fix or exclude them, then restart.",
                    kind, invalid);
            return 0;
        }

        if (featuresToInstall.isEmpty()) {
            LOG.info("No {} features to install.", kind);
            return 0;
        }

        try {
            LOG.info("Installing {} features: {}", kind, featuresToInstall);
            featuresService.installFeatures(featuresToInstall, EnumSet.noneOf(Option.class));
            return featuresToInstall.size();
        } catch (Exception e) {
            // Karaf installs the bundles before it starts them, so if a bundle fails to start, it has installed some
            extenderStatus.error("Failed to install the {} features. Some or all of them were not installed", kind, e);
            return 0;
        }
    }

    /** One install string and every file that listed it. */
    private static class Entry {
        private static final String FEATURES_BOOT_D = "etc/featuresBoot.d/";

        private final String installString;
        private final List<String> sources = new ArrayList<>();
        private boolean waitsForKar = false;

        private Entry(String installString) {
            this.installString = installString;
        }

        private void add(Feature feature) {
            sources.add(feature.getSource() != null ? feature.getSource() : "an unknown file");
            waitsForKar |= feature.getKarDependency() != null;
        }

        private String sources() {
            return String.join(", ", sources);
        }

        /**
         * Like {@link #advice()}. An operator may also have listed a feature from a {@code .kar} file without
         * {@code wait-for-kar}: its feature repository is then not added yet when the extender checks it.
         */
        private String notFoundAdvice() {
            if (!waitsForKar && sources.stream().allMatch(s -> s.startsWith(FEATURES_BOOT_D))) {
                return (sources.size() == 1 ? " Remove it from that file" : " Remove it from those files")
                        + ", or add 'wait-for-kar=<kar-name>' if a .kar file provides it.";
            }
            return advice();
        }

        /**
         * Tells the operator how to fix the error. Files outside etc/featuresBoot.d, such as
         * repositories/core/features.boot, belong to a package or plugin and should not be edited:
         * a '!' line in etc/featuresBoot.d removes the entry from every file. A '!' line cannot
         * remove a wait-for-kar entry, so there is no advice for that case.
         */
        private String advice() {
            if (sources.stream().allMatch(s -> s.startsWith(FEATURES_BOOT_D))) {
                return sources.size() == 1 ? " Remove it from that file." : " Remove it from those files.";
            }
            if (waitsForKar) {
                return "";
            }
            return " To exclude it, add the line '!" + installString + "' to a file in etc/featuresBoot.d.";
        }
    }
}
