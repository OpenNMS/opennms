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
package org.opennms.netmgt.ha;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.Assert.*;

public class HaConfigSyncerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // -------------------------------------------------------------------------
    // Manifest format (HaSyncFiles)
    // -------------------------------------------------------------------------

    @Test
    public void manifestRoundTrips() {
        List<HaSyncFiles.Entry> entries = List.of(
                new HaSyncFiles.Entry("etc", "poller-configuration.xml", "ab12", 1234L),
                new HaSyncFiles.Entry("etc", "events/my events.xml", "cd34", 9L));
        String text = HaSyncFiles.toManifestText(entries, null, null);
        assertEquals(entries, HaSyncFiles.parseManifestText(text));
    }

    @Test
    public void manifestCarriesServerExclusions() {
        List<HaSyncFiles.Entry> entries =
                List.of(new HaSyncFiles.Entry("etc", "ok.xml", "aa", 5L));
        String text = HaSyncFiles.toManifestText(entries, List.of("node-local/"), null);

        // Header lines advertise the serving node's effective exclusions...
        List<String> excludes = HaSyncFiles.parseManifestExcludes(text);
        assertTrue(excludes.contains("node-local/"));
        assertTrue("builtin exclusions must be advertised too",
                excludes.contains("ha-configuration.xml"));
        // ...and never leak into the entry list.
        assertEquals(entries, HaSyncFiles.parseManifestText(text));
    }

    @Test
    public void arbitraryTextIsNotAManifest() {
        // Entry lines are permissive enough that unrelated text can parse as
        // one, and honoring it would delete every non-excluded local file.
        String bogus = "HTTP/1.1 200 OK\nContent-Length: 1234 bytes\n";
        assertFalse(HaSyncFiles.isManifest(bogus));
        assertFalse("a parseable line alone must not qualify",
                HaSyncFiles.parseManifestText(bogus).isEmpty());

        String real = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("etc", "ok.xml", "aa", 5L)), null, null);
        assertTrue(HaSyncFiles.isManifest(real));
    }

    @Test
    public void manifestCarriesTheServingVersion() {
        String text = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("etc", "ok.xml", "aa", 5L)), null, "36.0.4");
        assertEquals("36.0.4", HaSyncFiles.parseManifestVersion(text));
        assertNull("a manifest without a version must parse as unknown, not fail",
                HaSyncFiles.parseManifestVersion(
                        HaSyncFiles.toManifestText(List.of(), null, null)));
    }

    @Test
    public void manifestGroupsEntriesByRoot() {
        String text = HaSyncFiles.toManifestText(List.of(
                new HaSyncFiles.Entry("etc", "poller-configuration.xml", "aa", 5L),
                new HaSyncFiles.Entry("deploy", "plugin.kar", "bb", 9L)), null, null);
        List<HaSyncFiles.Entry> parsed = HaSyncFiles.parseManifestText(text);
        assertEquals(2, parsed.size());
        assertEquals("etc", parsed.get(0).root());
        assertEquals("deploy", parsed.get(1).root());
        assertEquals("plugin.kar", parsed.get(1).relativePath());
    }

    @Test
    public void entriesWithoutARootSectionBelongToEtc() {
        // headers are skipped by the entry parser, so a manifest that names no
        // root still resolves against the default one
        List<HaSyncFiles.Entry> parsed = HaSyncFiles.parseManifestText("#ha-manifest 1\naa 5 ok.xml\n");
        assertEquals("etc", parsed.get(0).root());
    }

    @Test
    public void manifestParserSkipsMalformedLines() {
        assertTrue(HaSyncFiles.parseManifestText("garbage\n\nno-size path\n").isEmpty());
        assertEquals(1, HaSyncFiles.parseManifestText("aa notanumber x\nbb 5 ok.xml\n").size());
    }

    @Test
    public void manifestPathsMayContainSpaces() {
        List<HaSyncFiles.Entry> parsed =
                HaSyncFiles.parseManifestText("aa 5 dir with space/file name.xml\n");
        assertEquals("dir with space/file name.xml", parsed.get(0).relativePath());
    }

    // -------------------------------------------------------------------------
    // Manifest building: binary files, exclusions
    // -------------------------------------------------------------------------

    @Test
    public void buildManifestIncludesBinaryFilesAndAppliesExclusions() throws Exception {
        Path home = tmp.newFolder("home-a").toPath();
        Path etc = Files.createDirectory(home.resolve("etc"));
        System.setProperty("opennms.home", home.toString());
        Files.write(etc.resolve("scv.jce"), new byte[]{0, 1, 2, (byte) 0xFF}); // binary
        Files.writeString(etc.resolve("ha-configuration.xml"), "<ha/>");       // builtin exclusion
        Files.createDirectories(etc.resolve("local"));
        Files.writeString(etc.resolve("local/keep.xml"), "<x/>");              // operator exclusion

        List<HaSyncFiles.Entry> manifest = HaSyncFiles.buildManifest(List.of("etc"), List.of("local/"), new ArrayList<>());
        assertEquals(1, manifest.size());
        assertEquals("scv.jce", manifest.get(0).relativePath());
        assertEquals(4, manifest.get(0).size());
        assertEquals(HaSyncFiles.sha256(etc.resolve("scv.jce")), manifest.get(0).sha256());
        assertEquals("etc", manifest.get(0).root());
        System.clearProperty("opennms.home");
    }

    @Test
    public void exclusionRulesMatchExactAndSubtree() {
        assertTrue(HaSyncFiles.isExcluded("ha-configuration.xml", null));
        assertTrue(HaSyncFiles.isExcluded("examples/foo.xml", null));
        assertTrue(HaSyncFiles.isExcluded("node-local/x.pem", List.of("node-local/")));
        assertFalse(HaSyncFiles.isExcluded("poller-configuration.xml", null));
    }

    @Test
    public void exclusionRulesCannotBeBypassedWithNonCanonicalPaths() {
        assertTrue(HaSyncFiles.isExcluded("subdir/../ha-configuration.xml", null));
        assertTrue(HaSyncFiles.isExcluded("./ha-configuration.xml", null));
        assertTrue(HaSyncFiles.isExcluded("examples/x/../foo.xml", null));
        assertTrue(HaSyncFiles.isExcluded("a/../node-local/x.pem", List.of("node-local/")));
    }

    @Test
    public void manifestParserCanonicalizesEntryPaths() {
        List<HaSyncFiles.Entry> parsed =
                HaSyncFiles.parseManifestText("aa 5 subdir/../poller-configuration.xml\n");
        assertEquals("poller-configuration.xml", parsed.get(0).relativePath());
    }

    // -------------------------------------------------------------------------
    // Path safety
    // -------------------------------------------------------------------------

    @Test
    public void resolveSafeRejectsTraversal() throws Exception {
        Path etc = tmp.newFolder("etc").toPath().toAbsolutePath().normalize();
        assertThrows(IOException.class,
                () -> HaSyncFiles.resolveSafe(etc, "../outside.txt"));
        assertThrows(IOException.class,
                () -> HaSyncFiles.resolveSafe(etc, "a/../../outside.txt"));
        assertEquals(etc.resolve("a/b.xml"), HaSyncFiles.resolveSafe(etc, "a/b.xml"));
    }

    @Test
    public void resolveSafeRejectsSymlinkEscape() throws Exception {
        Path etc = tmp.newFolder("etc").toPath().toAbsolutePath().normalize();
        Path outside = tmp.newFolder("outside").toPath().toAbsolutePath().normalize();
        Files.writeString(outside.resolve("secret.txt"), "s3cret");

        // A symlinked file and a symlinked directory, both pointing outside the root
        Files.createSymbolicLink(etc.resolve("link.txt"), outside.resolve("secret.txt"));
        Files.createSymbolicLink(etc.resolve("linkdir"), outside);

        assertThrows(IOException.class,
                () -> HaSyncFiles.resolveSafe(etc, "link.txt"));
        assertThrows(IOException.class,
                () -> HaSyncFiles.resolveSafe(etc, "linkdir/secret.txt"));

        // A symlink that stays inside the root is fine
        Files.writeString(etc.resolve("real.xml"), "<x/>");
        Files.createSymbolicLink(etc.resolve("alias.xml"), etc.resolve("real.xml"));
        assertEquals(etc.resolve("alias.xml"), HaSyncFiles.resolveSafe(etc, "alias.xml"));
    }

    @Test
    public void buildManifestSkipsSymlinks() throws Exception {
        Path home = tmp.newFolder("home-b").toPath().toAbsolutePath().normalize();
        Path etc = Files.createDirectory(home.resolve("etc"));
        Path outside = tmp.newFolder("outside-manifest").toPath().toAbsolutePath().normalize();
        System.setProperty("opennms.home", home.toString());
        Files.writeString(etc.resolve("real.xml"), "<x/>");
        Files.writeString(outside.resolve("secret.txt"), "s3cret");
        Files.createSymbolicLink(etc.resolve("leak.txt"), outside.resolve("secret.txt"));

        List<HaSyncFiles.Entry> manifest = HaSyncFiles.buildManifest(List.of("etc"), null, new ArrayList<>());

        assertEquals(1, manifest.size());
        assertEquals("real.xml", manifest.get(0).relativePath());
        System.clearProperty("opennms.home");
    }

    // -------------------------------------------------------------------------
    // Hashing
    // -------------------------------------------------------------------------

    @Test
    public void sha256MatchesKnownVector() throws Exception {
        Path f = tmp.newFile("v.txt").toPath();
        Files.write(f, "abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                HaSyncFiles.sha256(f));
    }

    // -------------------------------------------------------------------------
    // SCV expression resolution (literal passthrough — no real keystore needed)
    // -------------------------------------------------------------------------

    @Test
    public void literalPasswordPassedThrough() {
        HaConfiguration cfg = new HaConfiguration();
        cfg.setSyncPassword("myPlainPassword");
        HaConfigSyncer syncer = new HaConfigSyncer(cfg);

        // A literal (non-SCV) password is returned as-is
        assertEquals("myPlainPassword", syncer.resolveScvExpression("myPlainPassword"));
    }

    @Test
    public void nullPasswordReturnsNull() {
        HaConfigSyncer syncer = new HaConfigSyncer(new HaConfiguration());
        assertNull(syncer.resolveScvExpression(null));
    }

    @Test
    public void scvExpressionWithMissingKeystoreReturnsNull() {
        // Point to a non-existent keystore; should log a warning and return null
        System.setProperty("opennms.home", "/tmp/no-such-dir-" + System.currentTimeMillis());
        try {
            HaConfigSyncer syncer = new HaConfigSyncer(new HaConfiguration());
            // With a non-existent keystore file, JCEKSSecureCredentialsVault returns an empty vault
            // so getCredentials returns null → resolveScvExpression returns null
            assertNull(syncer.resolveScvExpression("${scv:hasync:password}"));
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void scvExpressionFallsBackToDefaultWhenEntryMissing() {
        // The shipped template default: ${scv:hasync:password|opennms} must
        // resolve to "opennms" when the vault has no hasync entry.
        System.setProperty("opennms.home", "/tmp/no-such-dir-" + System.currentTimeMillis());
        try {
            HaConfigSyncer syncer = new HaConfigSyncer(new HaConfiguration());
            assertEquals("opennms", syncer.resolveScvExpression("${scv:hasync:password|opennms}"));
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    // -------------------------------------------------------------------------
    // Sync skips: disabled, missing partner URL, ACTIVE instance
    // -------------------------------------------------------------------------

    @Test
    public void syncSkipsWhenDisabled() {
        HaConfiguration cfg = new HaConfiguration();
        cfg.setSyncEnabled(false);
        cfg.setPartnerRestUrl("http://partner:8980/opennms");
        // If sync is disabled this should be a no-op — just ensure no exception
        new HaConfigSyncer(cfg).sync();
    }

    @Test
    public void syncSkipsWhenNoPartnerUrl() {
        HaConfiguration cfg = new HaConfiguration();
        cfg.setSyncEnabled(true);
        cfg.setPartnerRestUrl(null);
        // Should log a warning and return without attempting HTTP
        new HaConfigSyncer(cfg).sync();
    }

    @Test
    public void syncSkipsWhenInstanceIsActive() {
        HaConfiguration cfg = new HaConfiguration();
        cfg.setSyncEnabled(true);
        cfg.setPartnerRestUrl("http://partner:8980/opennms");
        // When this instance is ACTIVE it must not attempt to sync from the partner
        HaConfigSyncer syncer = new HaConfigSyncer(cfg, () -> HaInstanceState.ACTIVE);
        syncer.sync(); // would throw/fail if HTTP was attempted against a non-existent partner
    }

    // -------------------------------------------------------------------------
    // Sync status reporting (drives sync() against a stub partner)
    // -------------------------------------------------------------------------

    /** Records what sync() reported, so a cycle's outcome can be asserted. */
    private static final class Recording implements HaConfigSyncer.StatusRecorder {
        String failure;
        boolean succeeded;
        boolean bootChanged;
        @Override public void syncSucceeded()            { succeeded = true; }
        @Override public void syncFailed(String reason)  { failure = reason; }
        @Override public void bootConfigChanged()        { bootChanged = true; }
    }

    /** A partner that serves the given manifest, and file bodies by path. */
    private static final class StubPartner implements AutoCloseable {
        private final HttpServer server;
        StubPartner(String manifest, Map<String, String> files) throws IOException {
            this(200, manifest, files);
        }
        StubPartner(int manifestStatus, String manifest, Map<String, String> files) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/opennms/rest/ha/sync/manifest", ex -> respond(ex, manifestStatus, manifest));
            server.createContext("/opennms/rest/ha/sync/file", ex -> {
                String q = ex.getRequestURI().getQuery();
                String body = files.get(q);
                if (body == null) {
                    respond(ex, 500, "no such file");
                } else {
                    respond(ex, 200, body);
                }
            });
            server.start();
        }
        private static void respond(HttpExchange ex, int code, String body) throws IOException {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(code, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        }
        String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/opennms"; }
        @Override public void close() { server.stop(0); }
    }

    private HaConfiguration syncingConfig(String partnerUrl) {
        HaConfiguration cfg = new HaConfiguration();
        cfg.setSyncEnabled(true);
        cfg.setPartnerRestUrl(partnerUrl);
        cfg.setSyncUsername("hasync");
        cfg.setSyncPassword("secret");
        return cfg;
    }

    private Recording runSync(HaConfiguration cfg) {
        Recording rec = new Recording();
        new HaConfigSyncer(() -> cfg, () -> HaInstanceState.STANDBY, rec).sync();
        return rec;
    }

    @Test
    public void unreachablePartnerIsRecordedAsAFailedCycle() {
        // Port 1 refuses immediately; the point is that a transport error must not
        // leave the previous cycle's status standing.
        Recording rec = runSync(syncingConfig("http://127.0.0.1:1/opennms"));

        assertFalse("a cycle that never got a manifest is not a success", rec.succeeded);
        assertNotNull("the transport failure must be recorded", rec.failure);
        assertTrue(rec.failure, rec.failure.contains("manifest fetch failed"));
        assertFalse("the reason must say what went wrong: " + rec.failure, rec.failure.contains("null"));
    }

    @Test
    public void versionlessManifestBlocksTheCycle() throws Exception {
        // A pre-guard release serves the same marker with no #version header.
        String manifest = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("etc", "poller-configuration.xml", "aa", 5L)), null, null);
        try (StubPartner partner = new StubPartner(manifest, Map.of())) {
            Recording rec = runSync(syncingConfig(partner.url()));

            assertFalse("an unversioned partner must not be synced from", rec.succeeded);
            assertNotNull(rec.failure);
            assertTrue(rec.failure, rec.failure.contains("unversioned"));
        }
    }

    @Test
    public void fileFailuresMakeTheCycleFail() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Files.createDirectories(home.resolve("etc"));
        String manifest = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("etc", "wanted.xml", "aa", 5L)),
                null, HaSyncFiles.localVersion());
        PrintStream stderr = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
        System.setProperty("opennms.home", home.toString());
        try (StubPartner partner = new StubPartner(manifest, Map.of())) { // serves 500 for the file
            Recording rec = runSync(syncingConfig(partner.url()));

            assertFalse("a partially mirrored node must not report success", rec.succeeded);
            assertNotNull(rec.failure);
            assertTrue(rec.failure, rec.failure.contains("failed to sync"));
            assertTrue("the log must carry the partner's reason",
                    log.toString(StandardCharsets.UTF_8).contains("HTTP 500: no such file"));
        } finally {
            System.setErr(stderr);
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void deletingStartupOnlyConfigRequiresARestart() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Files.writeString(etc.resolve("keep.xml"), "keep");
        Files.createDirectories(etc.resolve("opennms.properties.d"));
        Files.writeString(etc.resolve("opennms.properties.d/local.properties"), "a=1");

        System.setProperty("opennms.home", home.toString());
        try {
            // The partner advertises only keep.xml, so the boot-only file is gone there.
            List<HaSyncFiles.Entry> served = HaSyncFiles.buildManifest(List.of("etc"), null, new ArrayList<>()).stream()
                    .filter(e -> e.relativePath().equals("keep.xml"))
                    .toList();
            String manifest = HaSyncFiles.toManifestText(served, null, HaSyncFiles.localVersion());
            try (StubPartner partner = new StubPartner(manifest, Map.of())) {
                Recording rec = runSync(syncingConfig(partner.url()));

                assertFalse("the deleted startup file must be gone locally",
                        Files.exists(etc.resolve("opennms.properties.d/local.properties")));
                assertTrue("deleting startup-only config still needs a restart to take effect",
                        rec.bootChanged);
            }
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void rootsThisNodeDoesNotConfigureAreSkipped() throws Exception {
        // The control case proves the stub, the URL and the hash all line up, so
        // the file's absence in the second case can only be the root check.
        assertTrue("control: a configured root must be replicated",
                deployFileLandsWithLocalRoots(List.of("etc", "deploy")));
        assertFalse("a root absent from local <sync-roots> must not be written",
                deployFileLandsWithLocalRoots(List.of("etc")));
    }

    private boolean deployFileLandsWithLocalRoots(List<String> localRoots) throws Exception {
        Path home = tmp.newFolder().toPath();
        Files.createDirectories(home.resolve("etc"));
        Path deploy = Files.createDirectories(home.resolve("deploy"));

        String payload = "plugin bytes";
        Path probe = Files.writeString(tmp.newFile().toPath(), payload);
        String manifest = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("deploy", "plugin.kar",
                        HaSyncFiles.sha256(probe), payload.length())),
                null, HaSyncFiles.localVersion());

        System.setProperty("opennms.home", home.toString());
        try (StubPartner partner =
                     new StubPartner(manifest, Map.of("root=deploy&f=plugin.kar", payload))) {
            HaConfiguration cfg = syncingConfig(partner.url());
            cfg.setSyncRoots(localRoots);
            runSync(cfg);
            return Files.exists(deploy.resolve("plugin.kar"));
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void aRootThePartnerStoppedServingIsNotEmptied() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Files.createDirectories(home.resolve("deploy"));
        Files.writeString(etc.resolve("poller-configuration.xml"), "local config");

        // The partner replicates deploy only; etc is missing from the manifest
        // because it is not a root there, not because its files were deleted.
        String payload = "plugin bytes";
        Path probe = Files.writeString(tmp.newFile().toPath(), payload);
        String manifest = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("deploy", "plugin.kar",
                        HaSyncFiles.sha256(probe), payload.length())),
                null, HaSyncFiles.localVersion());

        System.setProperty("opennms.home", home.toString());
        try (StubPartner partner =
                     new StubPartner(manifest, Map.of("root=deploy&f=plugin.kar", payload))) {
            HaConfiguration cfg = syncingConfig(partner.url());
            cfg.setSyncRoots(List.of("etc", "deploy"));
            runSync(cfg);

            assertTrue("a root the partner does not serve must not be pruned",
                    Files.exists(etc.resolve("poller-configuration.xml")));
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void manifestAdvertisesTheServingRootSet() {
        String text = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("etc", "ok.xml", "aa", 5L)),
                null, "36.0.4", List.of("etc", "deploy"), List.of());
        assertEquals(List.of("etc", "deploy"), HaSyncFiles.parseManifestRoots(text));
        assertNull("a manifest without the header must read as unknown, not empty",
                HaSyncFiles.parseManifestRoots(
                        HaSyncFiles.toManifestText(List.of(), null, "36.0.4")));
    }

    @Test
    public void anEmptyButConfiguredRootStillPrunes() throws Exception {
        // The partner replicates deploy and has nothing in it, so its manifest has
        // no #root deploy section. Inferring roots from entries would leave this
        // node's stale plugin in place forever.
        Path home = tmp.newFolder().toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Path deploy = Files.createDirectories(home.resolve("deploy"));
        Files.writeString(etc.resolve("keep.xml"), "keep");
        Files.writeString(deploy.resolve("stale.kar"), "stale plugin");

        System.setProperty("opennms.home", home.toString());
        try {
            List<HaSyncFiles.Entry> served = HaSyncFiles.buildManifest(List.of("etc"), null, new ArrayList<>()).stream()
                    .filter(e -> e.relativePath().equals("keep.xml"))
                    .toList();
            String manifest = HaSyncFiles.toManifestText(
                    served, null, HaSyncFiles.localVersion(), List.of("etc", "deploy"), List.of());
            try (StubPartner partner = new StubPartner(manifest, Map.of())) {
                HaConfiguration cfg = syncingConfig(partner.url());
                cfg.setSyncRoots(List.of("etc", "deploy"));
                runSync(cfg);

                assertFalse("a root the partner replicates but has emptied must be pruned",
                        Files.exists(deploy.resolve("stale.kar")));
                assertTrue(Files.exists(etc.resolve("keep.xml")));
            }
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void aRootThePartnerInventsIsRefused() throws Exception {
        // #root lib must not write into lib/ just because the partner named it.
        Path home = tmp.newFolder().toPath();
        Files.createDirectories(home.resolve("etc"));
        Path lib = Files.createDirectories(home.resolve("lib"));

        String payload = "jar bytes";
        Path probe = Files.writeString(tmp.newFile().toPath(), payload);
        String manifest = HaSyncFiles.toManifestText(
                List.of(new HaSyncFiles.Entry("lib", "evil.jar",
                        HaSyncFiles.sha256(probe), payload.length())),
                null, HaSyncFiles.localVersion(), List.of("etc", "lib"), List.of());

        System.setProperty("opennms.home", home.toString());
        try (StubPartner partner = new StubPartner(manifest, Map.of("root=lib&f=evil.jar", payload))) {
            HaConfiguration cfg = syncingConfig(partner.url());
            cfg.setSyncRoots(List.of("etc"));
            runSync(cfg);

            assertFalse("only locally configured roots may be written",
                    Files.exists(lib.resolve("evil.jar")));
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void manifestErrorBodyIsRecorded() throws Exception {
        try (StubPartner partner = new StubPartner(500, "Failed to build manifest:\n disk error", Map.of())) {
            Recording rec = runSync(syncingConfig(partner.url()));

            assertFalse(rec.succeeded);
            assertEquals("manifest fetch failed: manifest request returned HTTP 500: "
                    + "Failed to build manifest: disk error", rec.failure);
        }
    }

    @Test
    public void unreadablePathsAreReportedAndDoNotStopTheManifest() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Files.writeString(etc.resolve("ok.xml"), "ok");
        Path file = Files.writeString(etc.resolve("secret.xml"), "secret");
        Path dir = Files.createDirectories(etc.resolve("private"));
        System.setProperty("opennms.home", home.toString());
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("---------"));
            Assume.assumeFalse("root can read every file", Files.isReadable(file));

            List<String> unreadable = new ArrayList<>();
            List<HaSyncFiles.Entry> manifest = HaSyncFiles.buildManifest(List.of("etc"), null, unreadable);

            assertEquals(List.of("ok.xml"), manifest.stream().map(HaSyncFiles.Entry::relativePath).toList());
            assertEquals(Set.of("etc/secret.xml", "etc/private/"), Set.copyOf(unreadable));
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void filesThePartnerCannotReadAreKeptAndReported() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Files.writeString(etc.resolve("keep.xml"), "keep");
        Files.writeString(etc.resolve("secret.xml"), "secret");
        Files.writeString(etc.resolve("stale.xml"), "stale");
        Files.createDirectories(etc.resolve("private"));
        Files.writeString(etc.resolve("private/a.xml"), "a");

        System.setProperty("opennms.home", home.toString());
        try {
            List<HaSyncFiles.Entry> served = HaSyncFiles.buildManifest(List.of("etc"), null, new ArrayList<>()).stream()
                    .filter(e -> e.relativePath().equals("keep.xml"))
                    .toList();
            String manifest = HaSyncFiles.toManifestText(served, null, HaSyncFiles.localVersion(),
                    List.of("etc"), List.of("etc/secret.xml", "etc/private/"));
            try (StubPartner partner = new StubPartner(manifest, Map.of())) {
                Recording rec = runSync(syncingConfig(partner.url()));

                assertTrue(Files.exists(etc.resolve("secret.xml")));
                assertTrue(Files.exists(etc.resolve("private/a.xml")));
                assertFalse("real deletions must still propagate", Files.exists(etc.resolve("stale.xml")));
                assertFalse("an incomplete mirror is not a success", rec.succeeded);
                assertEquals("partner could not read etc/secret.xml, etc/private/", rec.failure);
            }
        } finally {
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void filesBelowADirectoryThePartnerCannotSearchAreKept() throws Exception {
        Path active = tmp.newFolder().toPath();
        Path standby = tmp.newFolder().toPath();
        for (Path home : List.of(active, standby)) {
            Files.createDirectories(home.resolve("etc/alarmd/drools-rules.d"));
            Files.writeString(home.resolve("etc/ok.xml"), "ok");
            Files.writeString(home.resolve("etc/alarmd/drools-rules.d/alarmd.drl"), "rule");
        }
        Path alarmd = active.resolve("etc/alarmd");
        try {
            // Readable but not searchable: the names are visible, their type is not.
            Files.setPosixFilePermissions(alarmd, PosixFilePermissions.fromString("rw-r--r--"));
            Assume.assumeFalse("root can search every directory", Files.exists(alarmd.resolve("drools-rules.d")));

            System.setProperty("opennms.home", active.toString());
            List<String> unreadable = new ArrayList<>();
            String manifest = HaSyncFiles.toManifestText(HaSyncFiles.buildManifest(List.of("etc"), null, unreadable),
                    null, HaSyncFiles.localVersion(), List.of("etc"), unreadable);

            System.setProperty("opennms.home", standby.toString());
            try (StubPartner partner = new StubPartner(manifest, Map.of())) {
                Recording rec = runSync(syncingConfig(partner.url()));

                assertTrue(Files.exists(standby.resolve("etc/alarmd/drools-rules.d/alarmd.drl")));
                assertFalse(rec.succeeded);
                assertEquals("partner could not read etc/alarmd/drools-rules.d", rec.failure);
            }

            System.setProperty("opennms.home", active.toString());
            List<String> excludedUnreadable = new ArrayList<>();
            HaSyncFiles.buildManifest(List.of("etc"), List.of("alarmd/drools-rules.d/"), excludedUnreadable);
            assertEquals("an excluded directory is not reported", List.of(), excludedUnreadable);
        } finally {
            Files.setPosixFilePermissions(alarmd, PosixFilePermissions.fromString("rwxr-xr-x"));
            System.clearProperty("opennms.home");
        }
    }

    @Test
    public void unreadablePathsThatThisNodeExcludesDoNotFailTheCycle() throws Exception {
        Path home = tmp.newFolder().toPath();
        Path etc = Files.createDirectories(home.resolve("etc"));
        Files.writeString(etc.resolve("ok.xml"), "ok");
        System.setProperty("opennms.home", home.toString());
        try {
            String manifest = HaSyncFiles.toManifestText(
                    HaSyncFiles.buildManifest(List.of("etc"), null, new ArrayList<>()), null,
                    HaSyncFiles.localVersion(), List.of("etc"),
                    List.of("etc/secret.xml", "etc/private/", "etc/local/rules.d"));
            try (StubPartner partner = new StubPartner(manifest, Map.of())) {
                HaConfiguration cfg = syncingConfig(partner.url());
                cfg.setSyncExcludes(List.of("secret.xml", "private/", "local/rules.d/"));
                Recording rec = runSync(cfg);

                assertNull(rec.failure);
                assertTrue(rec.succeeded);
            }
        } finally {
            System.clearProperty("opennms.home");
        }
    }
}
