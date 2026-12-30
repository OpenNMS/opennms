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
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import java.util.Dictionary;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.karaf.features.FeaturesService;
import org.apache.karaf.features.FeaturesService.Option;
import org.apache.karaf.kar.KarService;
import org.opennms.features.karaf.health.service.BootFeatureStatus;
import org.ops4j.pax.url.mvn.MavenResolver;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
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
    public void installsNothingWhenAFeatureIsMissing() throws Exception {
        knownFeatures("feature-a", "feature-c");

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("no-such-feature", "etc/featuresBoot.d/test.boot"),
                feature("feature-c", "etc/featuresBoot.d/c.boot")), "non-KAR");

        assertEquals(0, installed);
        verify(featuresService, never()).installFeatures(any(), any());

        assertEquals(Arrays.asList(
                "Feature 'no-such-feature' listed in etc/featuresBoot.d/test.boot was not found. "
                        + "Remove it from that file, or add 'wait-for-kar=<kar-name>' if a .kar file provides it.",
                "No non-KAR features were installed, because 1 of them is missing or invalid. Fix or exclude it, then restart."),
                errorMessages());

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

        assertEquals(0, installed);
        verify(featuresService, never()).installFeatures(any(), any());

        extenderStatus.featuresDone(String.format("%d non-KAR features installed", installed));
        extenderStatus.karsDone("");
        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertEquals("0 non-KAR features installed. 3 problems: "
                + "Feature 'missing-1' listed in etc/featuresBoot.d/one.boot, etc/featuresBoot.d/two.boot was not found. "
                + "Remove it from those files, or add 'wait-for-kar=<kar-name>' if a .kar file provides it. "
                + "Feature 'missing-2' listed in repositories/plugin/features.boot was not found. "
                + "To exclude it, add the line '!missing-2' to a file in etc/featuresBoot.d. "
                + "No non-KAR features were installed, because 2 of them are missing or invalid. Fix or exclude them, then restart.",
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
        // Karaf may have installed some bundles before the failure, for example when a bundle fails to start
        assertEquals("Failed to install the non-KAR features. Some or all of them were not installed", errors.get(0));

        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertEquals("Problem: Failed to install the non-KAR features. Some or all of them were not installed: "
                + "Unable to resolve root: missing requirement.", response.getMessage());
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
    public void stopsCheckingAfterTheFirstLookupFailure() throws Exception {
        when(featuresService.getFeatures(anyString())).thenThrow(new Exception("feature cache unavailable"));

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                feature("feature-b", "etc/featuresBoot.d/b.boot"),
                feature("feature-c", "etc/featuresBoot.d/c.boot")), "non-KAR");

        assertEquals(3, installed);
        verify(featuresService).getFeatures("feature-a");
        verify(featuresService, never()).getFeatures("feature-b");
        verify(featuresService, never()).getFeatures("feature-c");
        verify(featuresService).installFeatures(setOf("feature-a", "feature-b", "feature-c"), EnumSet.noneOf(Option.class));
        assertEquals(1, MockLogAppender.getEventsAtLevel(Level.WARN).length);
    }

    @Test
    public void installsNothingWhenKarafCannotParseAnEntry() throws Exception {
        knownFeatures("feature-a");
        when(featuresService.getFeatures("foo/[1,")).thenThrow(new IllegalArgumentException("illegal version range syntax [1,"));

        int installed = installer.install(Arrays.asList(
                feature("feature-a", "etc/featuresBoot.d/a.boot"),
                Feature.builder().withName("foo").withVersion("[1,").withSource("etc/featuresBoot.d/typo.boot").build()), "non-KAR");

        assertEquals(0, installed);
        verify(featuresService, never()).installFeatures(any(), any());
        assertEquals(Arrays.asList(
                "Feature 'foo/[1,' listed in etc/featuresBoot.d/typo.boot is not a valid feature name or version "
                        + "(illegal version range syntax [1,). Remove it from that file.",
                "No non-KAR features were installed, because 1 of them is missing or invalid. Fix or exclude it, then restart."),
                errorMessages());
    }

    @Test
    public void suggestsAnExclusionForFeaturesFromShippedFiles() throws Exception {
        knownFeatures();

        installer.install(Arrays.asList(
                feature("missing-1", "repositories/core/features.boot"),
                feature("missing-2", "etc/featuresBoot.d/two.boot"),
                feature("missing-2", "system/features.boot"),
                Feature.builder().withName("missing-3").withVersion("1.0").withSource("repositories/plugin/features.boot").build()), "non-KAR");

        assertEquals(Arrays.asList(
                "Feature 'missing-1' listed in repositories/core/features.boot was not found. "
                        + "To exclude it, add the line '!missing-1' to a file in etc/featuresBoot.d.",
                "Feature 'missing-2' listed in etc/featuresBoot.d/two.boot, system/features.boot was not found. "
                        + "To exclude it, add the line '!missing-2' to a file in etc/featuresBoot.d.",
                "Feature 'missing-3/1.0' listed in repositories/plugin/features.boot was not found. "
                        + "To exclude it, add the line '!missing-3/1.0' to a file in etc/featuresBoot.d.",
                "No non-KAR features were installed, because 3 of them are missing or invalid. Fix or exclude them, then restart."),
                errorMessages());
    }

    @Test
    public void givesNoExclusionAdviceForWaitForKarEntriesFromShippedFiles() throws Exception {
        knownFeatures();

        installer.install(Arrays.asList(Feature.builder().withName("missing-1").withKarDependency("some-kar")
                .withSource("repositories/plugin/features.boot").build()), "KAR");

        // A '!' line cannot remove an entry that has wait-for-kar
        assertEquals(Arrays.asList(
                "Feature 'missing-1' listed in repositories/plugin/features.boot was not found.",
                "No KAR features were installed, because 1 of them is missing or invalid. Fix or exclude it, then restart."),
                errorMessages());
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
        assertEquals("2 non-KAR features installed.", response.getMessage());
    }

    @Test
    public void karDependencyHandlerInstallsNothingWhenAFeatureIsMissing() throws Exception {
        // The .kar is installed and lists one feature repository
        File karStorage = tempFolder.newFolder("data", "kar");
        File karFolder = new File(karStorage, "my-kar");
        assertTrue(karFolder.mkdirs());
        Files.write("mvn:org.example/my-kar/1.0/xml", new File(karFolder, "features.cfg"), StandardCharsets.UTF_8);

        KarService karService = mock(KarService.class);
        when(karService.list()).thenReturn(Arrays.asList("my-kar"));
        when(featuresService.listRepositories()).thenReturn(new org.apache.karaf.features.Repository[0]);
        knownFeatures("kar-feature");

        extenderStatus.featuresDone("2 non-KAR features installed");
        new KarDependencyHandler(Arrays.asList(
                Feature.builder().withName("kar-feature").withKarDependency("my-kar").withSource("etc/featuresBoot.d/kar.boot").build(),
                Feature.builder().withName("missing-kar-feature").withKarDependency("my-kar").withSource("etc/featuresBoot.d/kar.boot").build()),
                karService, featuresService, extenderStatus.forKarStep(), karStorage.toPath()).run();

        verify(featuresService).addRepository(new URI("mvn:org.example/my-kar/1.0/xml"));
        verify(featuresService, never()).installFeatures(any(), any());
        // The errors of the .kar step are in the health check, but they do not stop the startup
        assertEquals(Collections.emptyList(), new BootFeatureStatusService(extenderStatus).getErrors());
        Response response = health();
        assertEquals(Status.Failure, response.getStatus());
        assertEquals("2 non-KAR features installed. 0 KAR features installed. 2 problems: Feature 'missing-kar-feature' "
                + "listed in etc/featuresBoot.d/kar.boot was not found. Remove it from that file. "
                + "No KAR features were installed, because 1 of them is missing or invalid. Fix or exclude it, then restart.",
                response.getMessage());
    }

    @Test
    public void startupStatusIsDoneWhenTheNonKarStepIsDone() throws Exception {
        BootFeatureStatusService status = new BootFeatureStatusService(extenderStatus);
        assertFalse(status.isDone());

        extenderStatus.karsDone("1 KAR features installed");
        assertFalse(status.isDone());

        extenderStatus.featuresDone("2 non-KAR features installed");
        assertTrue(status.isDone());
        assertEquals(Collections.emptyList(), status.getErrors());
    }

    @Test
    public void startupStatusHasTheErrorsOfTheNonKarStepOnly() throws Exception {
        extenderStatus.error("Failed to add feature repository '{}'. Skipping", "mvn:foo/bar/1.0/xml");
        extenderStatus.forKarStep().error("Failed to install feature repository: {}", "mvn:kar/repo/1.0/xml");
        extenderStatus.error("Feature '{}' was not found.", "missing-1");
        extenderStatus.featuresDone("0 non-KAR features installed");

        assertEquals(Arrays.asList(
                "Failed to add feature repository 'mvn:foo/bar/1.0/xml'. Skipping",
                "Feature 'missing-1' was not found."),
                new BootFeatureStatusService(extenderStatus).getErrors());
        // The health check still lists all three errors
        assertThat(health().getMessage(), containsString("3 problems"));
        assertThat(health().getMessage(), containsString("mvn:kar/repo/1.0/xml"));
    }

    @Test
    public void startupStatusIsDoneWhenInitAborts() throws Exception {
        // No etc/featuresBoot.d folder: init() cannot read the list of features to boot
        karafExtender.setConfigurationAdmin(mock(ConfigurationAdmin.class));
        karafExtender.setMavenResolver(mock(MavenResolver.class));
        karafExtender.setFeaturesService(featuresService);
        karafExtender.setKarService(mock(KarService.class));
        karafExtender.init();

        BootFeatureStatusService status = new BootFeatureStatusService(karafExtender.getExtenderStatus());
        assertTrue(status.isDone());
        assertEquals(1, status.getErrors().size());
        assertThat(status.getErrors().get(0), containsString("Failed to retrieve the list of features to boot. Aborting"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void registersTheStartupStatusForTheStartupMonitor() throws Exception {
        BundleContext bundleContext = mock(BundleContext.class);
        ServiceRegistration<BootFeatureStatus> registration = mock(ServiceRegistration.class);
        when(bundleContext.registerService(eq(BootFeatureStatus.class), any(BootFeatureStatus.class), any())).thenReturn(registration);
        karafExtender.setBundleContext(bundleContext);

        karafExtender.registerBootFeatureStatus();

        ArgumentCaptor<Dictionary<String, ?>> properties = ArgumentCaptor.forClass(Dictionary.class);
        verify(bundleContext).registerService(eq(BootFeatureStatus.class), any(BootFeatureStatusService.class), properties.capture());
        // The OpenNMS service registry, where KarafStartupMonitor looks, gets only exported services
        assertEquals("true", properties.getValue().get("registration.export"));

        karafExtender.destroy();
        verify(registration).unregister();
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
        assertEquals("Waiting on [some-kar]", response.getMessage());
    }

    @Test
    public void doesNotDoubleThePeriodBeforeTheErrors() throws Exception {
        extenderStatus.error("Problem one");
        extenderStatus.warn("Enumerating installed .kar files failed. Will retry in {}ms.", 5000);

        assertEquals("Enumerating installed .kar files failed. Will retry in 5000ms. Problem: Problem one.", health().getMessage());
    }

    @Test
    public void addsTheCauseAfterAMessageThatEndsWithAPeriod() throws Exception {
        extenderStatus.error("Will retry in {}ms.", 5000, new Exception("boom"));
        extenderStatus.error("Failed to install {}", "x", new Exception("bang"));

        assertEquals("2 problems: Will retry in 5000ms. Cause: boom. Failed to install x: bang.", health().getMessage());
    }

    @Test
    public void usesTheExceptionTypeWhenTheCauseHasNoMessage() throws Exception {
        extenderStatus.error("Failed to install {}", "x", new NullPointerException());

        assertEquals("Problem: Failed to install x: java.lang.NullPointerException.", health().getMessage());
    }

    private void setUpInit(ConfigurationAdmin configurationAdmin) {
        karafExtender.setConfigurationAdmin(configurationAdmin);
        karafExtender.setMavenResolver(mock(MavenResolver.class));
        karafExtender.setFeaturesService(featuresService);
        karafExtender.setKarService(mock(KarService.class));
    }

    private static void waitUntilDone(BootFeatureStatus status) throws InterruptedException {
        for (int i = 0; i < 100 && !status.isDone(); i++) {
            Thread.sleep(50);
        }
    }

    @Test
    public void startupStatusIsDoneWhenTheInstallThreadFailsWithAnError() throws Exception {
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        Files.write("feature-a", new File(featuresBootDotD, "a.boot"), StandardCharsets.UTF_8);
        when(featuresService.getFeatures(anyString())).thenThrow(new NoClassDefFoundError("org/example/Missing"));
        setUpInit(mock(ConfigurationAdmin.class));

        karafExtender.init();

        BootFeatureStatusService status = new BootFeatureStatusService(karafExtender.getExtenderStatus());
        waitUntilDone(status);
        assertTrue(status.isDone());
        assertEquals(Arrays.asList("Failed to install the non-KAR features. Aborting: org/example/Missing"), status.getErrors());
    }

    @Test
    public void startupStatusIsDoneWhenInitFailsUnexpectedly() throws Exception {
        tempFolder.newFolder("etc", "featuresBoot.d");
        tempFolder.newFolder("system");
        // A new configuration has no properties: getProperties() returns null
        ConfigurationAdmin configurationAdmin = mock(ConfigurationAdmin.class);
        when(configurationAdmin.getConfiguration("org.ops4j.pax.url.mvn")).thenReturn(mock(Configuration.class));
        setUpInit(configurationAdmin);

        karafExtender.init();

        BootFeatureStatusService status = new BootFeatureStatusService(karafExtender.getExtenderStatus());
        assertTrue(status.isDone());
        assertEquals(1, status.getErrors().size());
        assertThat(status.getErrors().get(0), containsString("The Karaf extender failed. Aborting: "));
    }

    @Test
    public void ignoresWhitespaceAroundBootEntries() throws Exception {
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        Files.write("  feature-1\n\tfeature-2/1.0 \n feature-3 wait-for-kar=kar-3\n", new File(featuresBootDotD, "a.boot"), StandardCharsets.UTF_8);

        List<Feature> features = karafExtender.getFeaturesBoot();
        assertEquals(Arrays.asList("feature-1", "feature-2/1.0", "feature-3"),
                features.stream().map(Feature::toInstallString).collect(Collectors.toList()));
        assertEquals("kar-3", features.get(2).getKarDependency());
    }

    @Test
    public void ignoresWhitespaceAroundFeatureUris() throws Exception {
        File repository = tempFolder.newFolder("repositories", "release");
        Files.write(" mvn:org.example/features/1.0/xml/features \n", new File(repository, "features.uri"), StandardCharsets.UTF_8);

        assertEquals(Arrays.asList(new URI("mvn:org.example/features/1.0/xml/features")),
                karafExtender.getRepositories().get(0).getFeatureUris());
    }

    /*
     * The tests below record how a '!' line matches entries today. The operator docs
     * (docs/modules/deployment/pages/core/boot-features.adoc, "Exclude a boot feature") describe this
     * behavior, so update them if these tests change.
     */
    private static final String[] BOOT_ENTRIES = {
            "foo",
            "foo/1.0",
            "foo/1.0.0",
            "foo/2.0",
            "foo/[1,2)",
            "foo wait-for-kar=bar",
    };

    /** Returns the entries that are left after the given '!' line is applied, as name/version plus wait-for-kar. */
    private List<String> entriesLeftAfter(String exclusion) throws IOException {
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        Files.write(String.join("\n", BOOT_ENTRIES), new File(featuresBootDotD, "a.boot"), StandardCharsets.UTF_8);
        Files.write(exclusion, new File(featuresBootDotD, "b.boot"), StandardCharsets.UTF_8);

        List<Feature> features = karafExtender.getFeaturesBoot();
        karafExtender.filterFeatures(features);
        return features.stream()
                .map(f -> f.getKarDependency() == null ? f.toInstallString() : f.toInstallString() + " wait-for-kar=" + f.getKarDependency())
                .collect(Collectors.toList());
    }

    private static List<String> entriesExcept(String removed) {
        return Arrays.stream(BOOT_ENTRIES).filter(e -> !e.equals(removed)).collect(Collectors.toList());
    }

    @Test
    public void exclusionWithoutVersionRemovesOnlyTheEntryWithoutVersion() throws Exception {
        assertEquals(entriesExcept("foo"), entriesLeftAfter("!foo"));
    }

    @Test
    public void exclusionWithVersionRemovesOnlyTheEntryWithTheSameVersionText() throws Exception {
        assertEquals(entriesExcept("foo/1.0"), entriesLeftAfter("!foo/1.0"));
    }

    @Test
    public void exclusionWithVersionRangeRemovesOnlyTheEntryWithTheSameRangeText() throws Exception {
        assertEquals(entriesExcept("foo/[1,2)"), entriesLeftAfter("!foo/[1,2)"));
    }

    @Test
    public void exclusionIgnoresItsWaitForKarAttribute() throws Exception {
        // The '!' line's wait-for-kar is dropped, so it removes 'foo', not 'foo wait-for-kar=bar'
        assertEquals(entriesExcept("foo"), entriesLeftAfter("!foo wait-for-kar=bar"));
    }

    @Test
    public void versionedEntryWithWaitForKarKeepsTheAttributeInTheVersion() throws Exception {
        File featuresBootDotD = tempFolder.newFolder("etc", "featuresBoot.d");
        Files.write("foo/1.0 wait-for-kar=bar", new File(featuresBootDotD, "a.boot"), StandardCharsets.UTF_8);

        Feature feature = karafExtender.getFeaturesBoot().get(0);
        assertEquals("1.0 wait-for-kar=bar", feature.getVersion());
        assertEquals(null, feature.getKarDependency());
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
    public void mavenRepositoriesAreEmptyWithOnlySystemFolder() throws IOException {
        tempFolder.newFolder("system");

        assertEquals("", karafExtender.getMavenRepositories(karafExtender.getRepositories()));
    }

    @Test
    public void mavenRepositoriesContainRepositoryFoldersButNotSystemFolder() throws IOException {
        tempFolder.newFolder("system");
        final File releaseRepository = tempFolder.newFolder("repositories", "release");

        assertEquals("file:" + releaseRepository.getAbsolutePath() + "@id=release",
                karafExtender.getMavenRepositories(karafExtender.getRepositories()));
    }

    @Test
    public void handlesMissingRepositoryDirectory() throws Exception {
        tempFolder.getRoot().mkdirs();
        assertEquals(Collections.emptyList(), karafExtender.getRepositories());
    }
}
