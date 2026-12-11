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

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Checks that the current process (the installer runs as $RUNAS) can read everything OpenNMS reads
 * and write what OpenNMS writes. Ownership is not checked: any owner or mode that grants the access passes.
 * Writers that an operator must opt into (the REST file editor, Karaf config:edit, HA config sync) are not covered.
 */
public class FilesystemPermissionValidator {
    public static boolean VERBOSE = false;
    private static final Random RAND = new Random();
    private static final int MAX_PROBLEMS = 1000;
    private static final int MAX_SPOT_DEPTH = 64;

    public static String OPENNMS_HOME = System.getProperty("opennms.home", null);
    public static String DEFAULT_USER = System.getProperty("user.name");

    enum Access { READ, WRITE }

    // must exist; reported as a warning when missing
    private static final Set<String> EXPECTED_DIRS = Set.of("etc", "logs");

    // read by OpenNMS, never written: every file must be readable, every directory listable
    public static final String[] READ_DIRS = { "lib", "system", "deploy", "jetty-webapps" };

    // written throughout: every file and directory must be writable
    public static final String[] WRITE_DIRS = { "logs" };

    // written throughout, but could hold loads of user data: spot-check one random path
    public static final String[] SPOTDIRS = { "data", "instances", "share" };

    // where the configuration migrations move retired files; created in $OPENNMS_HOME when missing
    static final String ARCHIVE_DIR = "etc_archive";

    // etc/ must be readable throughout; only the entries below must be writable

    // directories (relative to etc) whose entries OpenNMS creates, deletes or renames
    static final Set<String> ETC_WRITABLE_DIRS = Set.of(
            "",                                  // etc itself: new configs, installer output, upgrade archiving
            "datacollection",                    // emptied by the SNMP data collection migration
            "report-templates/subreports");      // compiled .jasper files are saved next to the sources

    // directories (relative to etc) whose contents are rewritten as well
    static final Set<String> ETC_WRITABLE_TREES = Set.of(
            "foreign-sources",
            "graphml",
            "imports",
            "snmp-graph.properties.d",
            "snmptrap-northbounder-mappings.d",
            "wsman-datacollection.d");

    // files (relative to etc) that OpenNMS rewrites in place
    static final Set<String> ETC_WRITABLE_FILES = Set.of(
            "collectd-configuration.xml",
            "configured",
            "default-foreign-source.xml",
            "destinationPaths.xml",
            "discovery-configuration.xml",
            "email-northbounder-configuration.xml",
            "ha-configuration.xml",
            "host.key",
            "javamail-configuration.xml",
            "ksc-performance-reports.xml",
            "libraries.properties",
            "notifd-configuration.xml",
            "notifications.xml",
            "opennms-upgrade-status.properties",
            "org.opennms.features.topology.plugins.topo.asset.xml",
            "poll-outages.xml",
            "poller-configuration.xml",
            "profile.cfg",
            "scv.jce",
            "scv.pk12",
            "snmptrap-northbounder-configuration.xml",
            "surveillance-views.xml",
            "syslog-northbounder-configuration.xml",
            "wsman-config.xml",
            "wsman-datacollection-config.xml");

    static final List<Pattern> ETC_WRITABLE_PATTERNS = List.of(
            // updated through ConfigAdmin and written back by Felix fileinstall
            Pattern.compile("org\\.opennms\\.features\\.topology\\.app\\.icons\\.[^/]+\\.cfg"),
            Pattern.compile("org\\.opennms\\.features\\.topology\\.plugins\\.topo\\.graphml-[^/]+\\.cfg"),
            Pattern.compile("org\\.opennms\\.netmgt\\.graph\\.provider\\.graphml-[^/]+\\.cfg"),
            Pattern.compile("org\\.opennms\\.features\\.geocoder(\\.[^/]+)?\\.cfg"),
            // restored from share/etc-pristine by fix-karaf-setup.sh, which bin/install runs first
            Pattern.compile("(jmx|org\\.apache|org\\.ops4j\\.pax)\\.[^/]+\\.cfg"),
            Pattern.compile("report-templates/subreports/[^/]+\\.jasper"));

    // the paths (and their contents) that should be skipped
    private static final List<Path> SKIP_PATHS = Arrays.asList(Path.of(".git"), Path.of("lost+found"));

    private final List<FilesystemPermissionException.Problem> warnings = new ArrayList<>();

    /** Findings that do not fail the validation, such as broken symlinks, from the last {@link #validate} call. */
    public List<FilesystemPermissionException.Problem> getWarnings() {
        return Collections.unmodifiableList(warnings);
    }

    public boolean validate(final String user, Path path) throws FilesystemPermissionException {
        if (path == null) {
            path = Paths.get(OPENNMS_HOME);
        }

        if (VERBOSE) {
            System.out.println("Validating: user " + user + " can access " + path + "\n");
        }

        warnings.clear();
        final List<FilesystemPermissionException.Problem> problems = new ArrayList<>();

        if (check(path, Access.READ, problems) != FileVisitResult.CONTINUE) {
            throw new FilesystemPermissionException(user, problems);
        }

        final Path etc = path.resolve("etc");
        walk(etc, problems, p -> etcAccess(etc.relativize(p)));
        for (final String dir : READ_DIRS) {
            walk(path.resolve(dir), problems, p -> Access.READ);
        }
        for (final String dir : WRITE_DIRS) {
            walk(path.resolve(dir), problems, p -> Access.WRITE);
        }
        for (final String dir : SPOTDIRS) {
            spotCheck(path.resolve(dir), problems);
        }

        final Path archive = path.resolve(ARCHIVE_DIR);
        if (Files.isDirectory(archive)) {
            check(archive, Access.WRITE, problems);
        } else {
            // the migrations have yet to run and must create it
            check(path, Access.WRITE, problems);
        }

        if (!problems.isEmpty()) {
            throw new FilesystemPermissionException(user, problems);
        }
        return true;
    }

    static Access etcAccess(final Path relative) {
        final String rel = relative.toString().replace(File.separatorChar, '/');
        if (ETC_WRITABLE_DIRS.contains(rel) || ETC_WRITABLE_FILES.contains(rel)) {
            return Access.WRITE;
        }
        for (final String tree : ETC_WRITABLE_TREES) {
            if (rel.equals(tree) || rel.startsWith(tree + "/")) {
                return Access.WRITE;
            }
        }
        if (ETC_WRITABLE_PATTERNS.stream().anyMatch(p -> p.matcher(rel).matches())) {
            return Access.WRITE;
        }
        return Access.READ;
    }

    private void walk(final Path root, final List<FilesystemPermissionException.Problem> problems, final Function<Path, Access> required) {
        if (!Files.exists(root)) {
            if (EXPECTED_DIRS.contains(root.getFileName().toString())) {
                warnings.add(new FilesystemPermissionException.Problem(root, "expected directory not found"));
            } else if (VERBOSE) {
                System.out.println("! directory " + root + " was not found. Skipping.");
            }
            return;
        }
        if (VERBOSE) {
            System.out.println("- checking " + root);
        }

        try {
            Files.walkFileTree(root, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
                    if (isSkipped(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return check(dir, required.apply(dir), problems);
                }

                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                    if (attrs.isSymbolicLink()) {
                        // FOLLOW_LINKS only reports the link itself when its target cannot be reached
                        warnings.add(new FilesystemPermissionException.Problem(file, "broken symlink"));
                        return FileVisitResult.CONTINUE;
                    }
                    return check(file, required.apply(file), problems);
                }

                @Override
                public FileVisitResult visitFileFailed(final Path file, final IOException exc) {
                    // FileSystemLoopException: a symlink back into the tree, already visited
                    if (!isSkipped(file) && !(exc instanceof FileSystemLoopException)) {
                        // e.g. a directory that cannot be listed, so preVisitDirectory never saw it
                        problems.add(new FilesystemPermissionException.Problem(file,
                                describe(required.apply(file), Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS))));
                    }
                    return problems.size() >= MAX_PROBLEMS ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }
            });
        } catch (final IOException e) {
            problems.add(new FilesystemPermissionException.Problem(root, "cannot be read: " + e.getMessage()));
        }
    }

    private void spotCheck(final Path dirPath, final List<FilesystemPermissionException.Problem> problems) {
        if (!Files.exists(dirPath)) {
            if (VERBOSE) {
                System.out.println("! directory " + dirPath + " was not found. Skipping.");
            }
            return;
        }
        if (VERBOSE) {
            System.out.println("- spot-checking " + dirPath);
        }
        if (check(dirPath, Access.WRITE, problems) != FileVisitResult.CONTINUE) {
            return;
        }

        // report paths below dirPath as found, not canonicalized; the depth cap stops symlink loops
        File deepest = dirPath.toFile();
        for (int depth = 0; depth < MAX_SPOT_DEPTH && deepest.isDirectory(); depth++) {
            File[] files = deepest.listFiles(File::isDirectory);
            if (files == null) {
                problems.add(new FilesystemPermissionException.Problem(deepest.toPath(), describe(Access.WRITE, true)));
                return;
            }
            if (files.length == 0) {
                // no more subdirectories, pick one of the files in the current directory
                files = deepest.listFiles();
            }
            final List<File> remainders = files == null ? List.of() : Arrays.stream(files)
                    .filter(file -> !isSkipped(file.toPath()))
                    .collect(Collectors.toList());
            if (remainders.isEmpty()) {
                break;
            }
            deepest = remainders.get(RAND.nextInt(remainders.size()));
            if (check(deepest.toPath(), Access.WRITE, problems) != FileVisitResult.CONTINUE) {
                return;
            }
        }
    }

    private static boolean isSkipped(final Path path) {
        return SKIP_PATHS.stream().anyMatch(path::endsWith);
    }

    private static FileVisitResult check(final Path path, final Access required, final List<FilesystemPermissionException.Problem> problems) {
        final File file = path.toFile();
        final boolean directory = file.isDirectory();
        boolean ok = file.canRead() && (!directory || file.canExecute());
        if (required == Access.WRITE) {
            ok = ok && file.canWrite();
        }
        if (VERBOSE) {
            System.out.println("  - " + (ok ? "ok " : "BAD") + " " + required + " " + path);
        }
        if (ok) {
            return FileVisitResult.CONTINUE;
        }
        problems.add(new FilesystemPermissionException.Problem(path, describe(required, directory)));
        if (problems.size() >= MAX_PROBLEMS) {
            return FileVisitResult.TERMINATE;
        }
        // nothing below an unreadable directory can be checked
        return directory && !(file.canRead() && file.canExecute()) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
    }

    private static String describe(final Access required, final boolean directory) {
        if (required == Access.WRITE) {
            return directory ? "needs read, write and execute" : "needs read and write";
        }
        return directory ? "needs read and execute" : "needs read";
    }

    public static void main(final String[] args) throws Exception {
        String user = DEFAULT_USER;
        Path path;
        if (args.length >= 1 && args[0] != null) {
            user = args[0];
        }
        if (args.length >= 2 && args[1] != null) {
            path = Paths.get(args[1]);
        } else {
            path = Paths.get(OPENNMS_HOME);
        }
        if (args.length >= 3 && (Objects.equals(args[2], "-v") || Objects.equals(args[2], "--verbose"))) {
            FilesystemPermissionValidator.VERBOSE = true;
        }

        final FilesystemPermissionValidator validator = new FilesystemPermissionValidator();
        try {
            validator.validate(user, path);
        } catch (final FilesystemPermissionException e) {
            System.err.println("\nERROR: " + user + " lacks access OpenNMS needs in " + path + ":");
            e.problems.forEach(p -> System.err.println("  " + p));
            System.err.println();
        } finally {
            validator.getWarnings().forEach(w -> System.err.println("WARNING: " + w));
        }
    }
}
