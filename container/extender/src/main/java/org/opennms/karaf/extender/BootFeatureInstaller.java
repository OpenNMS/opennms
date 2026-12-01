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
 * after skipping (and reporting) any feature that no feature repository provides.
 * <p>
 * Without the check, Karaf rejects the whole call at the first name it can't find,
 * so one stale entry in {@code etc/featuresBoot.d} would stop every boot feature from installing.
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
     * Installs the given features, skipping the ones that can't be found.
     *
     * @param features the features to install, in order; the same feature may be listed by several sources
     * @param kind describes the features in messages, for example "non-KAR"
     * @return the number of distinct features that were installed
     */
    public int install(Collection<Feature> features, String kind) {
        // Group by install string, keeping every source that listed the feature
        final Map<String, List<String>> sourcesByInstallString = new LinkedHashMap<>();
        for (Feature feature : features) {
            sourcesByInstallString.computeIfAbsent(feature.toInstallString(), k -> new ArrayList<>())
                    .add(feature.getSource() != null ? feature.getSource() : "an unknown file");
        }

        final Set<String> featuresToInstall = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> entry : sourcesByInstallString.entrySet()) {
            final String installString = entry.getKey();
            if (isAvailable(installString)) {
                featuresToInstall.add(installString);
            } else {
                final List<String> sources = entry.getValue();
                extenderStatus.error("Feature '{}' listed in {} was not found and was skipped. Remove it from {}.",
                        installString, String.join(", ", sources), sources.size() == 1 ? "that file" : "those files");
            }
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
            extenderStatus.error("Failed to install {} features {}. None of them were installed", kind, featuresToInstall, e);
            return 0;
        }
    }

    /**
     * {@link FeaturesService#getFeatures(String)} parses the name and version range the same way
     * {@link FeaturesService#installFeatures(Set, EnumSet)} does, so it finds exactly the features
     * the install would accept.
     */
    private boolean isAvailable(String installString) {
        try {
            final org.apache.karaf.features.Feature[] matching = featuresService.getFeatures(installString);
            return matching != null && matching.length > 0;
        } catch (Exception e) {
            // Leave the decision to installFeatures(), which reports its own failure
            LOG.warn("Could not look up feature '{}'. Trying to install it anyway.", installString, e);
            return true;
        }
    }
}
