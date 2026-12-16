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
package org.opennms.netmgt.snmp.commands.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.config.snmp.SnmpConfig;

@Command(scope = "opennms", name = "snmp-config-export", description = "Prints the stored SNMP configuration as XML",
        detailedDescription = "The XML has the format of the former snmp-config.xml file and of the XML download of the REST API. "
                + "The snmp-config-import command reads it. "
                + "WARNING: the XML contains the community strings and the passphrases as they are stored, not hidden. On a file "
                + "system with POSIX permissions, only the user of the OpenNMS process can read a file that this command writes.")
@Service
public class ConfigExport extends AbstractSnmpConfigCommand {

    @Option(name = "-f", aliases = "--file", description = "Write the XML to this file on the OpenNMS server and do not print it. "
            + "The OpenNMS process writes the file, so it can write to each path that this process can write to.")
    String file;

    @Option(name = "--overwrite", description = "Replace the file if it exists")
    boolean overwrite;

    @Override
    protected void doExecute() {
        final SnmpConfig config = read();
        final String xml = JaxbUtils.marshal(config);
        if (file == null) {
            println(xml);
            return;
        }
        final Path path = Paths.get(file).toAbsolutePath();
        if (Files.isDirectory(path)) {
            throw new RefusedChangeException(path + " is a directory. Give the path of a file.");
        }
        if (Files.exists(path) && !overwrite) {
            throw new RefusedChangeException("The file " + path + " exists. Give --overwrite to replace it.");
        }
        write(path, xml.getBytes(StandardCharsets.UTF_8));
        println("Wrote the SNMP configuration with " + ConfigShellSupport.plural(config.getDefinitions().size(), "definition") + " and "
                + ConfigShellSupport.plural(config.getSnmpProfiles().getSnmpProfiles().size(), "profile") + " to " + path + ".");
        println("The file contains the community strings and the passphrases. Keep it in a safe location.");
    }

    private static void write(final Path path, final byte[] content) {
        final Path directory = path.getParent();
        if (directory == null || !Files.isDirectory(directory)) {
            throw new RefusedChangeException("The directory " + directory + " does not exist.");
        }
        Path temporary = null;
        try {
            // The file contains secrets. Files.createTempFile makes a file that only its owner can read,
            // and the move keeps the permissions.
            temporary = Files.createTempFile(directory, "." + path.getFileName() + ".", ".tmp");
            Files.write(temporary, content, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException e) {
            throw new RefusedChangeException("Cannot write the file " + path + ": " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " (" + e.getMessage() + ")") + ".");
        } finally {
            try {
                if (temporary != null) {
                    Files.deleteIfExists(temporary);
                }
            } catch (final IOException e) {
                // The temporary file stays; the result of the export is not affected.
            }
        }
    }
}
