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
package liquibase.ext2.cm.change;

import static liquibase.ext2.cm.change.ConfigFileUtil.checkFileType;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.opennms.features.config.service.util.Substring;
import org.springframework.core.io.Resource;

import liquibase.change.ChangeMetaData;
import liquibase.change.DatabaseChange;
import liquibase.exception.ValidationErrors;

/**
 * Imports existing configurations for the same schema. They can either live in  {opennms.home}/etc (user defined) or in the class path (default).
 * The configuration id is the part of the file name after the last {@code -}, e.g. {@code org.opennms.foo-bar.cfg} becomes {@code bar}.
 */
@DatabaseChange(name = "importConfigs", description = "Imports configurations. Only osgi (.cfg) files are supported.", priority = ChangeMetaData.PRIORITY_DATABASE)
public class ImportConfigurations extends AbstractImportConfigs {

    private final static Set<String> ALLOWED_EXTENSIONS = Set.of("cfg");

    private String filePath;

    @Override
    protected boolean validateSource(ValidationErrors validationErrors) {
        validationErrors.checkRequiredField("filePath", this.filePath);
        checkFileType(validationErrors, ALLOWED_EXTENSIONS, this.filePath);
        checkForWildcard(validationErrors);
        return this.filePath != null;
    }

    void checkForWildcard(ValidationErrors validationErrors) {

        if (this.filePath == null) {
            return; // nothing to do
        }
        if (!this.filePath.endsWith("-*.cfg")) {
            validationErrors.addError(String.format("filePath doesn't end in '-*.cfg', check your filePath: %s", filePath));
        }
    }

    @Override
    protected Map<String, Resource> findConfigResources() {
        final Map<String, Resource> resources = new TreeMap<>();
        for (Resource config : ConfigFileUtil.findConfigFiles(this.filePath)) {
            final String configId = new Substring(ConfigFileUtil.stripArchiveTimestamp(config.getFilename()))
                    .getAfterLast("-")
                    .getBeforeLast(".cfg")
                    .toString();
            // of several archived versions of a file, the newest wins
            resources.merge(configId, config, (a, b) -> a.getFilename().compareTo(b.getFilename()) >= 0 ? a : b);
        }
        return resources;
    }

    @Override
    protected String toEtcRelativePath(final Resource resource) {
        return resource.getFilename();
    }

    @Override
    protected String describeSource() {
        return this.filePath;
    }

    @Override
    protected boolean skipFailedConfigs() {
        return false;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }
}
