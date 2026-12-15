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
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.opennms.netmgt.config.threshd.Package;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;

/**
 * Reads and changes the stored threshd packages, formerly {@code threshd-configuration.xml}. Packages that
 * extensions provide are not visible here.
 *
 * <p>Every method that changes the configuration applies the same rules, stores the result and tells the
 * thresholding service that the configuration changed. A refused change throws a
 * {@link ThresholdConfigException}; a failure to store the configuration throws the exception of the
 * configuration store.</p>
 *
 * <p>The {@code unchanged} tests and the {@code origin} work as in {@link ThresholdGroupService}.</p>
 *
 * <p>Each change has a cost that does not depend on its size. The configuration is stored as one document,
 * and the notification makes the thresholding service build all its thresholding sets again. A caller that
 * makes many changes in a loop pays this cost for each change. To change many packages in one step, use
 * {@link #replacePackages}.</p>
 */
public interface ThreshdPackageService {

    /** @return the stored packages, sorted by name */
    List<Package> getPackages();

    /** @return the stored package with the given name */
    Optional<Package> getPackage(String packageName);

    /**
     * @return the stored configuration. It is shared with other readers and must not be modified.
     * @throws ThresholdConfigException when there is no stored configuration
     */
    ThreshdConfiguration getStoredConfig();

    /** Adds a package. */
    void createPackage(String origin, Package pkg);

    /** Replaces the package with the given name. The replacement can have a different name. */
    void updatePackage(String origin, String packageName, Package pkg, Predicate<Package> unchanged);

    /**
     * Changes the package with the given name in place. The modifier receives a private copy of the stored
     * package while the configuration is locked and edits it; the result is then handled as in
     * {@link #updatePackage}. The modifier can throw a {@link ThresholdConfigException} to refuse the change.
     *
     * <p>The rules are applied only to what the modifier added or edited, as in
     * {@link ThresholdGroupService#modifyGroup}.</p>
     */
    void modifyPackage(String origin, String packageName, Predicate<Package> unchanged, Consumer<Package> modifier);

    /** Removes the package with the given name. The last package cannot be removed. */
    void deletePackage(String origin, String packageName, Predicate<Package> unchanged);

    /**
     * Replaces all stored packages. Each package name can occur one time only. A missing list entry and a
     * name that is blank or that starts or ends with white space are refused. The other rules for the
     * content of a package are not applied: the caller checks the packages before it calls this, in the way
     * that fits their source.
     */
    void replacePackages(String origin, List<Package> packages, Predicate<ThreshdConfiguration> unchanged);
}
