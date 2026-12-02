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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.karaf.features.FeaturesService;
import org.apache.karaf.features.FeaturesService.Option;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.opennms.core.health.api.Context;
import org.opennms.core.health.api.DefaultPassiveHealthCheck;
import org.opennms.core.health.api.Response;
import org.opennms.core.health.api.Status;
import org.opennms.core.test.Level;
import org.opennms.core.test.LoggingEvent;
import org.opennms.core.test.MockLogAppender;

import com.google.common.collect.Lists;
import com.google.common.io.Files;

public class KarafExtenderTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private KarafExtender karafExtender;
    private DefaultPassiveHealthCheck healthCheck;
    private KarafExtender.ExtenderStatus extenderStatus;
    private FeaturesService featuresService;
    private BootFeatureInstaller installer;

    @Before
    public void setUp() {
        MockLogAppender.setupLogging();
        System.setProperty("karaf.home", tempFolder.getRoot().getAbsolutePath());
        karafExtender = new KarafExtender();

        healthCheck = new DefaultPassiveHealthCheck("Karaf extender", Collections.emptyList(), Status.Unknown);
        karafExtender.setDefaultPassiveHealthCheck(healthCheck);
        extenderStatus = karafExtender.new ExtenderStatus();
        featuresService = mock(FeaturesService.class);
        installer = new BootFeatureInstaller(featuresService, extenderStatus);
    }

    private static Feature feature(String name, String source) {
        return Feature.builder().withName(name).withSource(source).build();
    }

    /** Makes {@code getFeatures(name)} find a feature for each of the given names; all other names are missing. */
    private void knownFeatures(String... names) throws Exception {
        when(featuresService.getFeatures(anyString())).thenReturn(new org.apache.karaf.features.Feature[0]);
        for (String name : names) {
            when(featuresService.getFeatures(name)).thenReturn(
                    new org.apache.karaf.features.Feature[]{mock(org.apache.karaf.features.Feature.class)});
        }
    }

    private Response health() throws Exception {
        return healthCheck.perform(new Context());
    }

    private static List<String> errorMessages() {
        return Arrays.stream(MockLogAppender.getEventsGreaterOrEqual(Level.ERROR))
                .map(LoggingEvent::getMessage)
                .collect(Collectors.toList());
    }

    private static Set<String> setOf(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }

    @Test
    public void skipsMissingFeatureAndInstallsTheRest() throws Exception {
        knownFeatures("feature-a", "feature-c");

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("no-such-feature", "etc/featuresBoot.d/test.boot"),
                feature("feature-c", "etc/featuresBoot.d/c.boot")), "non-KAR");

        assertEquals(2, installed);
        verify(featuresService).installFeatures(setOf("feature-a", "feature-c"), EnumSet.noneOf(Option.class));

        List<String> errors = errorMessages();
        assertEquals(errors.toString(), 1, errors.size());
        assertThat(errors.get(0), containsString("Feature 'no-such-feature' listed in etc/featuresBoot.d/test.boot was not found and was skipped"));

        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertThat(response.getMessage(), containsString("no-such-feature"));
        assertThat(response.getMessage(), containsString("etc/featuresBoot.d/test.boot"));
    }

    @Test
    public void reportsEveryMissingFeatureWithItsSourceFiles() throws Exception {
        knownFeatures("feature-a");

        int installed = installer.install(Arrays.asList(
                feature("missing-1", "etc/featuresBoot.d/one.boot"),
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("missing-2", "repositories/plugin/features.boot"),
                feature("missing-1", "etc/featuresBoot.d/two.boot")), "non-KAR");

        assertEquals(1, installed);
        verify(featuresService).installFeatures(setOf("feature-a"), EnumSet.noneOf(Option.class));

        List<String> errors = errorMessages();
        assertEquals(errors.toString(), 2, errors.size());
        assertThat(errors.get(0), containsString("Feature 'missing-1' listed in etc/featuresBoot.d/one.boot, etc/featuresBoot.d/two.boot was not found"));
        assertThat(errors.get(1), containsString("Feature 'missing-2' listed in repositories/plugin/features.boot was not found"));

        extenderStatus.featuresDone("1 non-KAR features installed");
        extenderStatus.karsDone("");
        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertEquals("1 non-KAR features installed. 2 problems: "
                + "Feature 'missing-1' listed in etc/featuresBoot.d/one.boot, etc/featuresBoot.d/two.boot was not found and was skipped. Remove it from those files. "
                + "Feature 'missing-2' listed in repositories/plugin/features.boot was not found and was skipped. Remove it from that file.",
                response.getMessage());
    }

    @Test
    public void endsEachErrorWithAPeriod() throws Exception {
        extenderStatus.error("Failed to add feature repository '{}'. Skipping", "mvn:foo/bar/1.0/xml");
        extenderStatus.error("Feature '{}' was not found.", "missing-1");

        assertEquals("2 problems: Failed to add feature repository 'mvn:foo/bar/1.0/xml'. Skipping. Feature 'missing-1' was not found.",
                health().getMessage());
    }

    @Test
    public void doesNotCallInstallWhenEveryFeatureIsMissing() throws Exception {
        knownFeatures();

        int installed = installer.install(Arrays.asList(feature("missing-1", "etc/featuresBoot.d/one.boot")), "non-KAR");

        assertEquals(0, installed);
        verify(featuresService, never()).installFeatures(any(), any());
        assertEquals(Status.Failure, health().getStatus());
    }

    @Test
    public void reportsResolutionFailureThatIsNotAMissingFeature() throws Exception {
        knownFeatures("feature-a", "feature-b");
        doThrow(new IllegalStateException("Unable to resolve root: missing requirement"))
                .when(featuresService).installFeatures(any(), any());

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("feature-b", "etc/featuresBoot.d/b.boot")), "non-KAR");

        assertEquals(0, installed);
        List<String> errors = errorMessages();
        assertEquals(errors.toString(), 1, errors.size());
        assertThat(errors.get(0), containsString("None of them were installed"));

        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertThat(response.getMessage(), containsString("missing requirement"));
    }

    @Test
    public void installsFeatureWhenLookupFails() throws Exception {
        when(featuresService.getFeatures(anyString())).thenThrow(new Exception("feature cache unavailable"));

        int installed = installer.install(Arrays.asList(feature("feature-a", "etc/featuresBoot.d/a.boot")), "non-KAR");

        // Let installFeatures() decide; it reports its own failure if the lookup problem persists
        assertEquals(1, installed);
        verify(featuresService).installFeatures(setOf("feature-a"), EnumSet.noneOf(Option.class));
    }

    @Test
    public void installsVersionedFeatureByItsInstallString() throws Exception {
        knownFeatures("feature-a/[1,2)");

        installer.install(Arrays.asList(Feature.builder().withName("feature-a").withVersion("[1,2)").build()), "non-KAR");

        verify(featuresService).installFeatures(setOf("feature-a/[1,2)"), EnumSet.noneOf(Option.class));
    }

    @Test
    public void reportsSuccessWhenEveryFeatureInstalls() throws Exception {
        knownFeatures("feature-a", "feature-b");

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("feature-b", "etc/featuresBoot.d/b.boot")), "non-KAR");
        extenderStatus.featuresDone(String.format("%d non-KAR features installed", installed));
        extenderStatus.karsDone("");

        assertEquals(2, installed);
        Response response = health();
        assertEquals(Status.Success, response.getStatus());
        assertEquals("2 non-KAR features installed. ", response.getMessage());
    }

    @Test
    public void errorStaysAfterBothInstallsComplete() throws Exception {
        extenderStatus.error("Failed to add feature repository '{}'. Skipping", "mvn:foo/bar/1.0/xml");
        extenderStatus.featuresDone("3 non-KAR features installed");
        extenderStatus.karsDone("1 KAR features installed");

        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertThat(response.getMessage(), containsString("3 non-KAR features installed"));
        assertThat(response.getMessage(), containsString("1 KAR features installed"));
        assertThat(response.getMessage(), containsString("Failed to add feature repository 'mvn:foo/bar/1.0/xml'. Skipping"));
    }

    @Test
    public void progressMessagesDoNotHideEarlierErrors() throws Exception {
        extenderStatus.error("Feature '{}' listed in {} was not found", "missing-1", "etc/featuresBoot.d/one.boot");
        extenderStatus.info("Waiting on {}", "[some-kar]");

        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertThat(response.getMessage(), containsString("Waiting on [some-kar]"));
        assertThat(response.getMessage(), containsString("missing-1"));
    }

    @Test
    public void infoWithoutErrorsReportsStarting() throws Exception {
        extenderStatus.info("Waiting on {}", "[some-kar]");

        Response response = health();
        assertEquals(Status.Starting, response.getStatus());
        assertThat(response.getMessage(), not(containsString("Problems")));
    }

    @Test
    public void recordsTheFileEachBootFeatureCameFrom() throws Exception {
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        Files.write("feature-1\nfeature-2", new File(featuresBootDotD, "core.boot"), StandardCharsets.UTF_8);

        File releaseRepository = tempFolder.newFolder("repositories", "release");
        Files.write("released-feature", new File(releaseRepository, "features.boot"), StandardCharsets.UTF_8);

        List<Feature> features = karafExtender.getFeaturesBoot();
        assertEquals("etc/featuresBoot.d/core.boot", features.get(0).getSource());
        assertEquals("etc/featuresBoot.d/core.boot", features.get(1).getSource());

        List<Feature> repoFeatures = karafExtender.getRepositories().get(0).getFeaturesBoot();
        assertEquals("repositories/release/features.boot", repoFeatures.get(0).getSource());
    }

    @Test
    public void canGetRepositories() throws Exception {
        tempFolder.newFolder("system").mkdirs();

        final var repFolder = tempFolder.newFolder("repositories");
        repFolder.mkdirs();

        new File(repFolder, "empty").mkdirs();
        new File(repFolder, "release").mkdirs();
        new File(repFolder, "snapshot").mkdirs();

        final var repositories = karafExtender.getRepositories();
        assertEquals("there should be 4 repositories", 4, repositories.size());
    }

    @Test
    public void canGenerateFeaturesBootList() throws IOException {
        // Create etc/featuresBoot.d
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        featuresBootDotD.mkdirs();

        // Add a sub-directory, which should be ignored
        assertTrue("Failed to create subdirectory.", new File(featuresBootDotD, "some-subdirectory").mkdir());

        // Add a file that starts with '.' in the directory, it's contents should be ignored
        Files.write("should-not-be-installed",
                new File(featuresBootDotD, ".ignored.boot"), StandardCharsets.UTF_8);

        // Add a file with features and comments
        Files.write("#this is a comment\n" +
                "  #here's another one that starts with some whitespace\n" +
                "      \t\n" +
                "\t#that was a line that only contained whitespace\n" +
                "feature-1\n" +
                "feature-2/18.0.0\n" +
                "feature-3", new File(featuresBootDotD, "core.boot"), StandardCharsets.UTF_8);

        // Add another file with a name that should be sorted after the previous file
        Files.write("feature-4", new File(featuresBootDotD, "features.boot"), StandardCharsets.UTF_8);

        // Wait for a kar
        Files.write("#plugins!\n" +
                "opennms-oce-plugin wait-for-kar=opennms-oce-plugin", new File(featuresBootDotD, "kar-plugin.boot"), StandardCharsets.UTF_8);

        // Read and verify
        Feature feature1 = Feature.builder().withName("feature-1").build();
        Feature feature2 = Feature.builder().withName("feature-2").withVersion("18.0.0").build();
        Feature feature3 = Feature.builder().withName("feature-3").build();
        Feature feature4 = Feature.builder().withName("feature-4").build();
        Feature ocePluginFeature = Feature.builder().withName("opennms-oce-plugin").withKarDependency("opennms-oce-plugin").build();

        assertEquals(Lists.newArrayList(feature1,
                feature2,
                feature3,
                feature4,
                ocePluginFeature), karafExtender.getFeaturesBoot());
        
        // Now add another file that disables features-1 and feature-2 above
        Files.write("!feature-1\n" +
                "!feature-2/18.0.0\n", new File(featuresBootDotD, "core2.boot"), StandardCharsets.UTF_8);

        // Read and filter
        List<Feature> features = karafExtender.getFeaturesBoot();
        karafExtender.filterFeatures(features);

        // Verify
        assertEquals(Lists.newArrayList(
                feature3,
                feature4,
                ocePluginFeature),
                features);
    }

    @Test
    public void canGenerateRepositoryList() throws IOException, URISyntaxException {
        File systemFolder = tempFolder.newFolder("system");
        systemFolder.mkdirs();

        Files.write("mvn:group.id/artifact.id/2.0.0/xml",
                new File(systemFolder, "features.uri"), StandardCharsets.UTF_8);
        Files.write("  # comment\n" + "system-feature",
                new File(systemFolder, "features.boot"), StandardCharsets.UTF_8);

        // Create repositories
        File repositories = tempFolder.newFolder("repositories");
        repositories.mkdirs();

        // Create an empty repository
        File emptyRepository = new File(repositories, "empty");
        emptyRepository.mkdirs();

        // Create a release (non-snapshot) repository
        File releaseRepository = new File(repositories, "release");
        releaseRepository.mkdirs();
        Files.write("mvn:group.id/artifact.id/2.0.0/xml",
                new File(releaseRepository, "features.uri"), StandardCharsets.UTF_8);
        Files.write("  # comment\n" + "released-feature",
                new File(releaseRepository, "features.boot"), StandardCharsets.UTF_8);

        // Create a snapshot repository
        File snapshotRepository = new File(repositories, "snapshot");
        snapshotRepository.mkdirs();
        Files.write("#feature uris\n" +
                "mvn:other.group.id/other.artifact.id/1.0-SNAPSHOT/xml",
                new File(snapshotRepository, "features.uri"), StandardCharsets.UTF_8);
        Files.write("snapshot-feature",
                new File(snapshotRepository, "features.boot"), StandardCharsets.UTF_8);

        // Read and verify
        assertEquals(Lists.newArrayList(
                new Repository(emptyRepository.toPath(), Collections.emptyList(), Collections.emptyList()),
                new Repository(releaseRepository.toPath(),
                        Lists.newArrayList(new URI("mvn:group.id/artifact.id/2.0.0/xml")),
                        Lists.newArrayList(Feature.builder().withName("released-feature").build())),
                new Repository(snapshotRepository.toPath(),
                        Lists.newArrayList(new URI("mvn:other.group.id/other.artifact.id/1.0-SNAPSHOT/xml")),
                        Lists.newArrayList(Feature.builder().withName("snapshot-feature").build())),
                new Repository(systemFolder.toPath(),
                        Lists.newArrayList(new URI("mvn:group.id/artifact.id/2.0.0/xml")),
                        Lists.newArrayList(Feature.builder().withName("system-feature").build()))),
                karafExtender.getRepositories());
    }

    @Test
    public void handlesMissingRepositoryDirectory() throws Exception {
        tempFolder.getRoot().mkdirs();
        assertEquals(Collections.emptyList(), karafExtender.getRepositories());
    }
}
