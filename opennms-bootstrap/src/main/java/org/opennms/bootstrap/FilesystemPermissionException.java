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
package org.opennms.bootstrap;

import java.nio.file.Path;
import java.util.List;

public class FilesystemPermissionException extends Exception {
    private static final long serialVersionUID = 2L;

    /** A path and what is wrong with it, e.g. "needs read and write". */
    public static final class Problem {
        public final Path path;
        public final String description;

        public Problem(final Path path, final String description) {
            this.path = path;
            this.description = description;
        }

        @Override
        public String toString() {
            return path + " (" + description + ")";
        }
    }

    public final Path path;
    public final String user;
    public final List<Problem> problems;

    public FilesystemPermissionException(final Path path, final String user, final Exception e) {
        super("Failed to validate " + path + " for access by " + user, e);
        this.path = path;
        this.user = user;
        this.problems = List.of(new Problem(path, "cannot be read"));
    }

    public FilesystemPermissionException(final String user, final List<Problem> problems) {
        super(problems.size() + " path(s) lack the access OpenNMS needs as " + user + ", first: " + problems.get(0));
        this.path = problems.get(0).path;
        this.user = user;
        this.problems = List.copyOf(problems);
    }
}
