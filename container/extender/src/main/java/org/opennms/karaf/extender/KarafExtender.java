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

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Dictionary;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.karaf.features.FeaturesService;
import org.apache.karaf.kar.KarService;
import org.opennms.core.health.api.DefaultPassiveHealthCheck;
import org.opennms.core.health.api.Response;
import org.opennms.core.health.api.Status;
import org.ops4j.pax.url.mvn.MavenResolver;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;

import com.google.common.collect.Lists;

/**
 * Allows Maven repositories, feature repositories and features to boot
 * to be extended using a .d style configuration format.
 *
 * @author jwhite
 */
public class KarafExtender {
    private static final Logger LOG = LoggerFactory.getLogger(KarafExtender.class);
    private static final String PAX_MVN_PID = "org.ops4j.pax.url.mvn";
    private static final String PAX_MVN_REPOSITORIES = "org.ops4j.pax.url.mvn.repositories";

    public static final String WAIT_FOR_KAR_ATTRIBUTE = "wait-for-kar";

    /** Maximum time to wait until the feature repositories resolve. */
    private static final long REPOSITORY_WAIT_SECONDS = 30;
    /** Time to wait before the first check, after a change to the Maven repository list. */
    private static final long REPOSITORY_UPDATE_DELAY_MS = 2000;
    /** Interval between two checks of the feature repositories. */
    private static final long REPOSITORY_POLL_MS = 1000;

    public static final String FEATURES_URI = "features.uri";
    public static final String FEATURES_BOOT = "features.boot";
    private static final String COMMENT_REGEX = "^\\s*(#.*)?$";
    private static final Pattern FEATURE_VERSION_PATTERN = Pattern.compile("(?<name>.+?)(/(?<version>.*))?(\\s+(?<attributes>.*))?");

    private final Path m_karafHome = Paths.get(System.getProperty("karaf.home"));
    private final Path m_repositories = m_karafHome.resolve("repositories");
    private final Path m_system = m_karafHome.resolve("system");
    private final Path m_featuresBootDotD = m_karafHome.resolve(Paths.get("etc", "featuresBoot.d"));

    private ConfigurationAdmin m_configurationAdmin;
    private MavenResolver m_mavenResolver;
    private FeaturesService m_featuresService;
    private KarService m_karService;
    private DefaultPassiveHealthCheck m_defaultPassiveHealthCheck;
    private BundleContext m_bundleContext;
    private ServiceRegistration<?> m_bootFeatureStatusRegistration;

    private Thread m_installThread;
    private Thread m_karDependencyInstallThread;
    private ExtenderStatus m_extenderStatus = new ExtenderStatus();

    public void init() {
        Objects.requireNonNull(m_configurationAdmin, "configurationAdmin");
        Objects.requireNonNull(m_mavenResolver, "mavenResolver");
        Objects.requireNonNull(m_featuresService, "featuresService");
        Objects.requireNonNull(m_karService, "karService");
        Objects.requireNonNull(m_defaultPassiveHealthCheck, "healthCheckResponseCache");

        m_defaultPassiveHealthCheck.setResponse(new Response(Status.Starting), false);
        registerBootFeatureStatus();

        // KarafStartupMonitor waits until the non-KAR step is done, so every way out of it must mark it done
        try {
            installBootFeatures();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            abortInit("The Karaf extender was interrupted. Aborting", e);
        } catch (RuntimeException e) {
            abortInit("The Karaf extender failed. Aborting", e);
        }
    }

    private void abortInit(String message, Exception e) {
        m_extenderStatus.error(message, e);
        if (m_installThread == null) {
            // Otherwise the install thread marks the step done when it ends
            m_extenderStatus.featuresDone("");
        }
    }

    private void installBootFeatures() throws InterruptedException {
        List<Repository> repositories;
        try {
            repositories = getRepositories();
        } catch (IOException e) {
            m_extenderStatus.error("Failed to retrieve the list of repositories. Aborting", e);
            m_extenderStatus.featuresDone("");
            return;
        }

        // Prepend the featuresBoot from the repository definitions
        List<Feature> featuresBoot = repositories.stream()
                .flatMap(r -> r.getFeaturesBoot().stream())
                .collect(Collectors.toList());
        try {
            featuresBoot.addAll(getFeaturesBoot());
        } catch (IOException e) {
            m_extenderStatus.error("Failed to retrieve the list of features to boot. Aborting", e);
            m_extenderStatus.featuresDone("");
            return;
        }

        // Filter the list of features
        filterFeatures(featuresBoot);

        if (!repositories.isEmpty()) {
            final String mavenRepos = getMavenRepositories(repositories);

            boolean repositoriesChanged = false;
            try {
                final Configuration config = m_configurationAdmin.getConfiguration(PAX_MVN_PID);
                if (config == null) {
                    throw new IOException("The OSGi configuration (admin) registry was found for pid " + PAX_MVN_PID +
                            ", but a configuration could not be located/generated.  This shouldn't happen.");
                }
                final Dictionary<String, Object> props = config.getProperties();
                if (!mavenRepos.equals(props.get(PAX_MVN_REPOSITORIES))) {
                    LOG.info("Updating Maven repositories to: {}", mavenRepos);
                    props.put(PAX_MVN_REPOSITORIES, mavenRepos);
                    config.update(props);
                    repositoriesChanged = true;
                }
            } catch (IOException e) {
                m_extenderStatus.error("Failed to update the list of Maven repositories to '{}'. Aborting",
                        mavenRepos, e);
                m_extenderStatus.featuresDone("");
                return;
            }

            // The configuration update is asynchronous. Wait until the feature URLs resolve before we use them.
            // This code runs on the framework start thread and blocks all later bundles.
            // If the repository list is unchanged, no update is pending, and the first check usually succeeds.
            // If the list changed, wait before the first check. A check before the update applies fails,
            // and pax-url logs a warning with a stack trace for each failed check.
            LOG.info("Waiting up-to {} seconds for the Maven repositories to be updated...", REPOSITORY_WAIT_SECONDS);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(REPOSITORY_WAIT_SECONDS);
            if (repositoriesChanged) {
                Thread.sleep(REPOSITORY_UPDATE_DELAY_MS);
            }
            while (!canResolveAllFeatureUris(repositories) && System.nanoTime() < deadline) {
                Thread.sleep(REPOSITORY_POLL_MS);
            }

            for (Repository repository : repositories) {
                for (URI featureUri : repository.getFeatureUris()) {
                    try {
                        LOG.info("Adding feature repository: {}", featureUri);
                        m_featuresService.addRepository(featureUri);
                    } catch (Exception e) {
                        m_extenderStatus.error("Failed to add feature repository '{}'. Skipping", featureUri, e);
                    }
                }
            }
        } else {
            LOG.debug("No repositories to install.");
        }

        final List<Feature> featuresToInstall = featuresBoot.stream()
                .filter(f -> f.getKarDependency() == null) // Exclude any features depending on .kars
                .collect(Collectors.toList());

        if (!featuresToInstall.isEmpty()) {
            // Because of the fix for the following issue, we need to call the
            // feature installation in another thread since this method is invoked
            // during a feature installation itself and feature installations are
            // now single-threaded.
            //
            // https://issues.apache.org/jira/browse/KARAF-3798
            // https://github.com/apache/karaf/pull/138
            //
            m_installThread = new Thread(() -> {
                String done = "";
                try {
                    final int installed = new BootFeatureInstaller(m_featuresService, m_extenderStatus)
                            .install(featuresToInstall, "non-KAR");
                    done = String.format("%s non-KAR features installed", installed);
                } catch (Throwable t) {
                    m_extenderStatus.error("Failed to install the non-KAR features. Aborting", t);
                } finally {
                    m_extenderStatus.featuresDone(done);
                }
            });
            m_installThread.setName("Karaf-Extender-Feature-Install");
            m_installThread.start();
        } else {
            LOG.debug("No features to install.");
            m_extenderStatus.featuresDone("");
        }


        final List<Feature> featuresWithKarDependencies = featuresBoot.stream()
                .filter(f -> f.getKarDependency() != null)
                .collect(Collectors.toList());
        if (!featuresWithKarDependencies.isEmpty()) {
            final KarDependencyHandler karDependencyHandler = new KarDependencyHandler(featuresWithKarDependencies,
                    m_karService, m_featuresService, m_extenderStatus.forKarStep());
            m_karDependencyInstallThread = new Thread(karDependencyHandler);
            m_karDependencyInstallThread.setName("Karaf-Extender-Feature-Install-For-Kars");
            m_karDependencyInstallThread.start();
        } else {
            LOG.debug("No features with dependencies on .kar files to install.");
            m_extenderStatus.karsDone("");
        }
    }

    /**
     * Lets KarafStartupMonitor in OpenNMS core wait for the boot features and fail the startup on errors.
     * Minion and Sentinel have no startup monitor and do not export the package of the service interface.
     */
    void registerBootFeatureStatus() {
        if (m_bundleContext == null) {
            LOG.debug("No bundle context. The boot feature status is not registered.");
            return;
        }
        try {
            m_bootFeatureStatusRegistration = BootFeatureStatusService.register(m_bundleContext, m_extenderStatus);
        } catch (NoClassDefFoundError e) {
            // On OpenNMS core, KarafStartupMonitor then fails the startup: it cannot find the status
            LOG.info("The boot feature status is not registered, because this container does not export the package "
                    + "of its interface. This is expected on Minion and Sentinel. ({})", e.toString());
        }
    }

    public void destroy() {
        if (m_bootFeatureStatusRegistration != null) {
            try {
                m_bootFeatureStatusRegistration.unregister();
            } catch (IllegalStateException e) {
                // Already unregistered, for example because the bundle is stopping
            }
            m_bootFeatureStatusRegistration = null;
        }
        if (m_installThread != null) {
            m_installThread.interrupt();
        }
        if (m_karDependencyInstallThread != null) {
            m_karDependencyInstallThread.interrupt();
        }
    }

    private boolean canResolveAllFeatureUris(List<Repository> repositories) {
        for (Repository repository : repositories) {
            for (URI featureUri : repository.getFeatureUris()) {
                try {
                    if (m_mavenResolver.resolve(featureUri.toString()) == null) {
                        return false;
                    }
                } catch (Exception e) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The value for the Maven repositories configuration. The default Maven repositories contain system/,
     * and a change of this value replaces the FeaturesService, so system/ is not part of it.
     */
    public String getMavenRepositories(final List<Repository> repositories) {
        return repositories.stream()
                .filter(r -> !r.getPath().equals(m_system))
                .map(r -> r.toMavenUri().toString())
                .collect(Collectors.joining(","));
    }

    public List<Repository> getRepositories() throws IOException {
        final List<Path> repositoryPaths = getRepositoryFolders(m_repositories);

        if (isValidPath(m_system)) {
            repositoryPaths.add(m_system);
        } else {
            LOG.info("system folder {} does not exist.", m_system);
        }

        final List<Repository> repositories = Lists.newLinkedList();
        for (Path repositoryPath : repositoryPaths) {
            try {
                List<URI> featureUris = Lists.newLinkedList();
                Path featuresUriPath = repositoryPath.resolve(FEATURES_URI);
                if (featuresUriPath.toFile().isFile()) {
                    for (String line : getLinesIn(featuresUriPath)) {
                        featureUris.add(new URI(line));
                    }
                }

                List<Feature> featuresBoot;
                Path featuresBootPath = repositoryPath.resolve(FEATURES_BOOT);
                if (featuresBootPath.toFile().isFile()) {
                    featuresBoot = getFeaturesIn(featuresBootPath);
                } else {
                    featuresBoot = Collections.emptyList();
                }
                repositories.add(new Repository(repositoryPath, featureUris, featuresBoot));
            } catch (URISyntaxException e) {
                m_extenderStatus.error("Failed to generate one or more feature URIs for repository {}. Skipping",
                        repositoryPath, e);
            }
        }

        return repositories;
    }

    private static Map<String,String> parseAttributes(String attributes) {
        final Map<String,String> attributeMap = new LinkedHashMap<>();
        if (attributes == null) {
            return attributeMap;
        }

        for (String attributeKvp : attributes.split("\\s")) {
            String tokens[] = attributeKvp.split("=");
            if (tokens.length == 2) {
                attributeMap.put(tokens[0].trim(), tokens[1].trim());
            }
        }
        return attributeMap;
    }

    public List<Feature> getFeaturesIn(Path featuresBootFile) throws IOException {
        final String source = describe(featuresBootFile);
        final List<Feature> features = Lists.newLinkedList();
        for (String line : getLinesIn(featuresBootFile)) {
            final Matcher m = FEATURE_VERSION_PATTERN.matcher(line);
            if (!m.matches()) {
                continue;
            }
            final Map<String,String> attributes = parseAttributes(m.group("attributes"));
            final Feature feature = Feature.builder()
                    .withName(m.group("name"))
                    .withVersion(m.group("version"))
                    .withKarDependency(attributes.get(WAIT_FOR_KAR_ATTRIBUTE))
                    .withSource(source)
                    .build();
            features.add(feature);
        }
        return features;
    }

    /**
     * Names a file for log and health check messages: relative to Karaf home
     * (for example {@code etc/featuresBoot.d/kafka.boot}) when it is inside it.
     */
    private String describe(Path file) {
        final Path home = m_karafHome.toAbsolutePath().normalize();
        final Path absolute = file.toAbsolutePath().normalize();
        final Path path = absolute.startsWith(home) ? home.relativize(absolute) : absolute;
        return path.toString().replace(File.separatorChar, '/');
    }

    public List<Feature> getFeaturesBoot() throws IOException {
        final List<Feature> features = Lists.newLinkedList();
        for (Path featuresBootFile : getFilesIn(m_featuresBootDotD)) {
            features.addAll(getFeaturesIn(featuresBootFile));
        }
        return features;
    }

    /**
     * Any feature that starts with '!' will be removed
     * from the list, and will remove all other features
     * with the same name and version.
     *
     * i.e. if the feature list contains:
     * <pre>
     *   feature-a
     *   feature-b
     *   !feature-b
     *   !feature-c
     * </pre>
     *
     * after calling this function, the list will contain:
     * <pre>
     *   feature-a
     * </pre>
     *
     * @param features
     */
    public void filterFeatures(List<Feature> features) {
        // Determine the set of features to remove
        final Set<Feature> featuresToExclude = new HashSet<>();
        final Iterator<Feature> it = features.iterator();
        while (it.hasNext()) {
            final Feature feature = it.next();
            if (feature.getName().startsWith("!") && feature.getName().length() > 1) {
                featuresToExclude.add(Feature.builder()
                                .withName(feature.getName().substring(1))
                                .withVersion(feature.getVersion())
                                .build());
                it.remove();
            }
        }
        // Remove all matching features
        features.removeAll(featuresToExclude);
    }

    private static List<Path> getFilesIn(Path folder) throws IOException {
        final List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(folder)) {
            for (Path path : directoryStream) {
                if (path.toFile().isDirectory()) {
                    // Ignore directories
                    continue;
                }
                if (path.getFileName().toString().startsWith(".")) {
                    // Ignore dot files
                    continue;
                }
                files.add(path);
            }
        }
        Collections.sort(files);

        return files;
    }

    private static List<Path> getRepositoryFolders(final Path folder) throws IOException {
        final List<Path> paths = Lists.newLinkedList();

        if (!folder.toFile().exists()) {
            LOG.info("Repository folder {} does not exist. No sub-repositories will be added.", folder);
            return paths;
        }

        try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(folder)) {
            for (Path path : directoryStream) {
                if (isValidPath(path)) {
                    paths.add(path);
                }
            }
        }
        Collections.sort(paths);

        return paths;
    }

    private static boolean isValidPath(final Path path) {
        if (!path.toFile().isDirectory()) {
            // Ignore non-directories
            return false;
        }
        if (path.getFileName().toString().startsWith(".")) {
            // Ignore dot folders
            return false;
        }
        return true;
    }

    private static List<String> getLinesIn(Path file) throws IOException {
        return Files.readAllLines(file).stream()
            .map(String::strip)
            .filter(l -> !l.matches(COMMENT_REGEX))
            .collect(Collectors.toList());
    }

    public void setConfigurationAdmin(ConfigurationAdmin configurationAdmin) {
        m_configurationAdmin = configurationAdmin;
    }

    public void setMavenResolver(MavenResolver mavenResolver) {
        m_mavenResolver = mavenResolver;
    }

    public void setFeaturesService(FeaturesService featuresService) {
        m_featuresService = featuresService;
    }

    public void setKarService(KarService karService) {
        m_karService = karService;
    }

    public void setBundleContext(BundleContext bundleContext) {
        m_bundleContext = bundleContext;
    }

    ExtenderStatus getExtenderStatus() {
        return m_extenderStatus;
    }

    public void setDefaultPassiveHealthCheck(DefaultPassiveHealthCheck defaultPassiveHealthCheck) {
        m_defaultPassiveHealthCheck = defaultPassiveHealthCheck;
    }

    /** The state that all views of {@link ExtenderStatus} share. */
    private static class SharedStatus {
        private String featuresToInstallDone = null;
        private String karDependencyInstallDone = null;
        /** All errors, for the health check. */
        private final List<String> errors = new ArrayList<>();
        /** The errors that stop the startup of OpenNMS core: all errors except those of the .kar step. */
        private final List<String> startupErrors = new ArrayList<>();
    }

    /**
     * Reports progress to the "Karaf extender" health check, and the result of the non-KAR step
     * to KarafStartupMonitor through {@link BootFeatureStatusService}.
     * <p>
     * Errors are sticky: once one is reported, the health check stays at {@link Status#Failure}
     * and lists every error, even after both install threads are done. The errors also stop the
     * startup of OpenNMS core, except those reported through the {@link #forKarStep()} view.
     * The two install threads share the state, so all access to it is synchronized.
     */
    public class ExtenderStatus {
        private final SharedStatus shared;
        private final boolean blocksStartup;

        public ExtenderStatus() {
            this(new SharedStatus(), true);
        }

        private ExtenderStatus(SharedStatus shared, boolean blocksStartup) {
            this.shared = shared;
            this.blocksStartup = blocksStartup;
        }

        /**
         * A view for the features that wait for a {@code .kar} file. Its errors are in the health check,
         * like all errors, but they do not stop the startup: those features can install long after it.
         */
        public ExtenderStatus forKarStep() {
            return new ExtenderStatus(shared, false);
        }

        public void info(String messagePattern, Object... argArray) {
            LOG.info(messagePattern, argArray);
            setResponse(Status.Starting, format(messagePattern, argArray));
        }

        public void warn(String messagePattern, Object... argArray) {
            LOG.warn(messagePattern, argArray);
            setResponse(Status.Starting, format(messagePattern, argArray));
        }

        public void error(String messagePattern, Object... argArray) {
            LOG.error(messagePattern, argArray);
            final String message = format(messagePattern, argArray);
            synchronized (shared) {
                shared.errors.add(message);
                if (blocksStartup) {
                    shared.startupErrors.add(message);
                }
                setResponse(Status.Failure, null);
            }
        }

        private String format(String messagePattern, Object[] argArray) {
            var formattingTuple = MessageFormatter.arrayFormat(messagePattern, argArray);
            var message = new StringBuilder(formattingTuple.getMessage());
            var throwable = formattingTuple.getThrowable();
            if (throwable != null) {
                message.append(formattingTuple.getMessage().endsWith(".") ? " Cause: " : ": ");
                message.append(throwable.getMessage() != null ? throwable.getMessage() : throwable.toString());
            }
            return message.toString();
        }

        /**
         * Sets the health check response. When any error has been reported, the status is
         * {@link Status#Failure} and the message ends with the list of errors.
         */
        private void setResponse(Status status, String message) {
            synchronized (shared) {
                final StringBuilder sb = new StringBuilder(message == null ? "" : message.trim());
                if (!shared.errors.isEmpty()) {
                    status = Status.Failure;
                    if (sb.length() > 0) {
                        sb.append(sb.charAt(sb.length() - 1) == '.' ? " " : ". ");
                    }
                    sb.append(shared.errors.size() == 1 ? "Problem: " : shared.errors.size() + " problems: ");
                    sb.append(shared.errors.stream()
                            .map(e -> e.endsWith(".") ? e : e + ".")
                            .collect(Collectors.joining(" ")));
                }
                final Response response = sb.length() == 0 ? new Response(status) : new Response(status, sb.toString());
                m_defaultPassiveHealthCheck.setResponse(response, false);
            }
        }

        /**
         * Marks the end of the install of the features that do not wait for a {@code .kar} file,
         * also when it was aborted. KarafStartupMonitor waits for this.
         */
        public void featuresDone(String message) {
            synchronized (shared) {
                shared.featuresToInstallDone = Objects.requireNonNull(message);
                areWeCompletelyDone();
            }
        }

        public void karsDone(String message) {
            synchronized (shared) {
                shared.karDependencyInstallDone = Objects.requireNonNull(message);
                areWeCompletelyDone();
            }
        }

        /** @return true when the install of the features that do not wait for a .kar file has ended */
        public boolean isStartupDone() {
            synchronized (shared) {
                return shared.featuresToInstallDone != null;
            }
        }

        /** @return a copy of the errors that stop the startup: all errors except those of the .kar step */
        public List<String> getStartupErrors() {
            synchronized (shared) {
                return new ArrayList<>(shared.startupErrors);
            }
        }

        private void areWeCompletelyDone() {
            if (shared.featuresToInstallDone != null && shared.karDependencyInstallDone != null) {
                StringBuilder message = new StringBuilder();
                if (!shared.featuresToInstallDone.isEmpty()) {
                    message.append(shared.featuresToInstallDone);
                    message.append(". ");
                }
                if (!shared.karDependencyInstallDone.isEmpty()) {
                    message.append(shared.karDependencyInstallDone);
                    message.append(". ");
                }
                setResponse(Status.Success, message.toString());
            }
        }
    }
}
