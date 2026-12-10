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
package org.opennms.netmgt.threshd.shell.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.threshd.ThreshdConfiguration;
import org.opennms.netmgt.config.threshd.ThresholdingConfig;

@Command(scope = "opennms", name = "threshold-config-export", description = "Prints the stored threshold groups or threshd packages as XML",
        detailedDescription = "The XML has the format of the former thresholds.xml and threshd-configuration.xml files, "
                + "and of the XML download of the REST API. The threshold-config-import command reads it. "
                + "Groups that a plugin supplies are not part of the stored configuration and are not exported.")
@Service
public class ConfigExport extends AbstractThresholdConfigCommand {

    @Argument(index = 0, name = "document", description = ConfigDocument.DESCRIPTION, required = true)
    @Completion(ConfigDocumentCompleter.class)
    String document;

    @Option(name = "-f", aliases = "--file", description = "Write the XML to this file on the OpenNMS server and do not print it. "
            + "The OpenNMS process writes the file, so it can write to each path that this process can write to.")
    String file;

    @Option(name = "--overwrite", description = "Replace the file if it exists")
    boolean overwrite;

    @Override
    protected void doExecute() throws Exception {
        final String xml;
        final String summary;
        if (ConfigDocument.parse(document) == ConfigDocument.GROUPS) {
            final ThresholdingConfig config = groupService.getStoredConfig();
            xml = JaxbUtils.marshal(config);
            summary = config.getGroups().size() + " threshold groups";
        } else {
            final ThreshdConfiguration config = packageService.getStoredConfig();
            xml = JaxbUtils.marshal(config);
            summary = config.getPackages().size() + " threshd packages";
        }

        if (file == null) {
            println(xml);
            return;
        }
        final Path path = Paths.get(file).toAbsolutePath();
        if (Files.exists(path) && !overwrite) {
            throw new IllegalArgumentException("The file " + path + " exists. Give --overwrite to replace it.");
        }
        write(path, xml.getBytes(StandardCharsets.UTF_8));
        println("Wrote " + summary + " to " + path + ".");
    }

    /**
     * Writes a temporary file in the directory of the target, then moves it to the target. A write that
     * fails thus does not damage a file that is there from an earlier export.
     */
    private static void write(final Path path, final byte[] content) {
        final Path directory = path.getParent();
        if (directory == null || !Files.isDirectory(directory)) {
            throw new IllegalArgumentException("The directory " + directory + " does not exist.");
        }
        // Not Files.createTempFile: that file can be read only by its owner, and the move keeps the permissions.
        final Path temporary = directory.resolve("." + path.getFileName() + "." + System.nanoTime() + ".tmp");
        try {
            Files.write(temporary, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException e) {
            throw new IllegalArgumentException("Cannot write the file " + path + ": " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " (" + e.getMessage() + ")") + ".");
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (final IOException e) {
                // The temporary file stays; the result of the export is not affected.
            }
        }
    }
}
