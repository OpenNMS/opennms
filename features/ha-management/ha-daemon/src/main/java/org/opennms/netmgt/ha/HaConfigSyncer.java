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

import org.opennms.features.scv.api.Credentials;
import org.opennms.features.scv.api.SecureCredentialsVault;
import org.opennms.features.scv.jceks.JCEKSSecureCredentialsVault;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Synchronizes {@code $OPENNMS_HOME/etc} from the partner (ACTIVE) instance
 * using the HA sync endpoints ({@code /rest/ha/sync/manifest} and
 * {@code /rest/ha/sync/file}) — a binary-safe, manifest-based transfer:
 *
 * <ul>
 *   <li>the manifest lists every in-scope file with its sha256 and size;</li>
 *   <li>only files whose hash differs locally are fetched, as raw bytes
 *       (keystores such as {@code scv.jce}, {@code users.xml}, and TLS
 *       material all transfer intact);</li>
 *   <li>fetched files are staged and moved into place atomically;</li>
 *   <li>local files that are in scope but absent from the manifest are
 *       deleted — removals on the ACTIVE node propagate.</li>
 * </ul>
 *
 * <p>Exclusions (never overwritten or deleted) are shared with the serving
 * side via {@link HaSyncFiles}: {@code ha-configuration.xml} always, plus the
 * operator-extensible {@code <sync-excludes>} list.
 *
 * <p>The {@code hasync} service account credentials are resolved from the
 * Secure Credentials Vault at sync time, supporting an SCV expression of the
 * form {@code ${scv:alias:attribute}} in the {@code sync-password} field of
 * {@code ha-configuration.xml}.
 */
public class HaConfigSyncer {

    private static final Logger LOG = LoggerFactory.getLogger(HaConfigSyncer.class);

    /** {@code ${scv:alias:attribute}} with an optional {@code |default} segment,
     * matching the SCV expression grammar in {@code ScvUtils}. */
    private static final Pattern SCV_PATTERN =
            Pattern.compile("^\\$\\{scv:([^:|}]+):([^:|}]+)(?:\\|([^|}]*))?\\}$");

    /** Where a cycle's outcome is published so operators can see it without
     * reading a standby's log. */
    public interface StatusRecorder {
        void syncSucceeded();
        void syncFailed(String reason);
        /** A file read only at JVM startup was replaced; this node needs a
         * restart before the new values take effect. */
        void bootConfigChanged();
    }

    private static final StatusRecorder NO_RECORDER = new StatusRecorder() {
        @Override public void syncSucceeded() {}
        @Override public void syncFailed(String reason) {}
        @Override public void bootConfigChanged() {}
    };

    /** Read once into system properties before services start, so replacing
     * one leaves the running JVM behind its own files until it restarts. In
     * practice this fires for opennms.properties.d/, where operator settings
     * belong; opennms.properties itself is product-owned and identical across
     * same-version nodes. The credential vault is deliberately absent — it
     * reloads on change, and flagging routine rotation would devalue the
     * signal (residual: a rotated credential Bootstrap already expanded from a
     * ${scv:...} expression stays stale unflagged). */
    private static final String BOOT_ONLY_DIR = "opennms.properties.d/";
    private static final List<String> BOOT_ONLY_FILES = List.of(
            "opennms.properties", "bootstrap.properties", "libraries.properties");

    private static final int MAX_DETAIL_LENGTH = 200;

    private final Supplier<HaConfiguration> configSupplier;
    private final Supplier<HaInstanceState> stateSupplier;
    private final StatusRecorder recorder;
    private final HttpClient httpClient;

    /** Constructor used in tests and when no state tracking is needed (always treats self as STANDBY). */
    public HaConfigSyncer(HaConfiguration config) {
        this(() -> config, () -> HaInstanceState.STANDBY);
    }

    public HaConfigSyncer(HaConfiguration config, Supplier<HaInstanceState> stateSupplier) {
        this(() -> config, stateSupplier);
    }

    /**
     * Preferred constructor: {@code configSupplier} is invoked at the start of every
     * {@link #sync()} cycle, so live configuration changes (e.g. {@code sync-enabled}
     * toggled off, credentials rotated, partner URL updated) take effect on the next
     * cycle without restarting the syncer.
     */
    public HaConfigSyncer(Supplier<HaConfiguration> configSupplier, Supplier<HaInstanceState> stateSupplier) {
        this(configSupplier, stateSupplier, NO_RECORDER);
    }

    public HaConfigSyncer(Supplier<HaConfiguration> configSupplier, Supplier<HaInstanceState> stateSupplier,
                          StatusRecorder recorder) {
        this.configSupplier = configSupplier;
        this.stateSupplier = stateSupplier;
        this.recorder = recorder != null ? recorder : NO_RECORDER;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * Performs one synchronization pass. Skipped entirely when this instance
     * is {@link HaInstanceState#ACTIVE}. Failures are logged but do not throw.
     */
    public void sync() {
        HaConfiguration config = configSupplier.get(); // snapshot for this cycle

        if (!config.isSyncEnabled()) {
            return;
        }

        HaInstanceState state = stateSupplier.get();
        if (state == HaInstanceState.ACTIVE) {
            LOG.debug("HA sync: this instance is ACTIVE; skipping config sync");
            return;
        }

        if (config.getPartnerRestUrl() == null || config.getPartnerRestUrl().isBlank()) {
            LOG.warn("HA sync: partner-rest-url is not configured; skipping config sync");
            recorder.syncFailed("partner-rest-url is not configured");
            return;
        }

        String resolvedPassword = resolveScvExpression(config.getSyncPassword());
        if (config.getSyncUsername() == null || resolvedPassword == null) {
            LOG.warn("HA sync: credentials not available (check SCV entry '{}'); skipping sync",
                    extractScvAlias(config.getSyncPassword()));
            recorder.syncFailed("credentials not available");
            return;
        }

        String authHeader = basicAuthHeader(config.getSyncUsername(), resolvedPassword);
        String baseUrl = config.getPartnerRestUrl().replaceAll("/$", "");
        List<String> excludes = config.getSyncExcludes();

        String manifestText;
        try {
            manifestText = fetchManifest(baseUrl, authHeader);
        } catch (Exception e) {
            LOG.warn("HA sync: failed to fetch manifest from {}: {}", baseUrl, HaSyncFiles.describe(e));
            recorder.syncFailed("manifest fetch failed: " + HaSyncFiles.describe(e));
            return;
        }
        if (!HaSyncFiles.isManifest(manifestText)) {
            LOG.warn("HA sync: response from {} is not an HA manifest; skipping cycle "
                    + "(check partner-rest-url — a wrong host can answer 200 with unrelated text)", baseUrl);
            recorder.syncFailed("partner response is not an HA manifest");
            return;
        }
        String partnerVersion = HaSyncFiles.parseManifestVersion(manifestText);
        String localVersion = HaSyncFiles.localVersion();
        if (partnerVersion == null || localVersion == null) {
            // A manifest without a version comes from a release that predates the
            // guard — exactly the rolling upgrade it exists to stop.
            LOG.warn("HA sync: cannot compare releases (partner {}, local {}); skipping cycle",
                    partnerVersion == null ? "did not advertise a version" : partnerVersion,
                    localVersion == null ? "unknown" : localVersion);
            recorder.syncFailed("release could not be compared: partner "
                    + (partnerVersion == null ? "unversioned" : partnerVersion)
                    + ", local " + (localVersion == null ? "unknown" : localVersion));
            return;
        }
        if (!partnerVersion.equals(localVersion)) {
            LOG.warn("HA sync: partner runs {} but this node runs {}; skipping cycle until both nodes match "
                    + "(configuration formats can differ between releases)", partnerVersion, localVersion);
            recorder.syncFailed("version mismatch: partner " + partnerVersion + ", local " + localVersion);
            return;
        }
        List<HaSyncFiles.Entry> manifest = HaSyncFiles.parseManifestText(manifestText);
        if (manifest.isEmpty()) {
            LOG.warn("HA sync: manifest from {} was empty; skipping cycle (refusing to delete everything)", baseUrl);
            recorder.syncFailed("partner manifest was empty");
            return;
        }

        int fetched = 0;
        int failed = 0;
        boolean bootConfigChanged = false;
        Set<String> manifestPaths = new HashSet<>();

        List<String> localRoots = config.getSyncRoots();
        Set<String> unconfiguredRoots = new HashSet<>();
        List<String> partnerRoots = HaSyncFiles.parseManifestRoots(manifestText);
        Set<String> advertisedRoots = new HashSet<>();
        if (partnerRoots != null) {
            advertisedRoots.addAll(partnerRoots);
        }

        for (HaSyncFiles.Entry entry : manifest) {
            if (partnerRoots == null) {
                advertisedRoots.add(entry.root());
            }
            // Roots are per-node: ha-configuration.xml never syncs, so the partner
            // may advertise one this node does not replicate. Deletion propagation
            // walks local roots only, so accepting it would also strand its files.
            if (!localRoots.contains(entry.root()) || !advertisedRoots.contains(entry.root())) {
                unconfiguredRoots.add(entry.root());
                continue;
            }
            manifestPaths.add(entry.root() + '/' + entry.relativePath());
            // The serving side applies exclusions too, but the local list may
            // legitimately be stricter — never let the partner overwrite an
            // excluded file.
            if (HaSyncFiles.isExcluded(entry.relativePath(), excludes)) {
                continue;
            }
            // Re-check before every mutation: a promotion mid-cycle must not
            // keep rewriting etc/ under the services that are now starting.
            if (stateSupplier.get() == HaInstanceState.ACTIVE) {
                LOG.warn("HA sync: this instance became ACTIVE mid-cycle; aborting sync");
                return;
            }
            try {
                Path root = HaSyncFiles.root(entry.root());
                if (localMatches(root, entry)) {
                    continue;
                }
                fetchFile(baseUrl, authHeader, root, entry);
                fetched++;
                if (isBootOnly(entry)) {
                    bootConfigChanged = true;
                }
            } catch (Exception e) {
                if (stateSupplier.get() == HaInstanceState.ACTIVE) {
                    LOG.warn("HA sync: this instance became ACTIVE mid-cycle; aborting sync");
                    return;
                }
                LOG.warn("HA sync: failed to sync {}: {}", entry.relativePath(), HaSyncFiles.describe(e));
                failed++;
            }
        }

        // A path absent from the manifest only means "deleted on the active"
        // when neither side excludes it — the manifest's exclusion header
        // covers files the active holds locally but refuses to advertise.
        List<String> deletionExcludes = new ArrayList<>(HaSyncFiles.parseManifestExcludes(manifestText));
        if (excludes != null) {
            deletionExcludes.addAll(excludes);
        }
        // Absence of a whole root is not evidence of deletion: prune only roots the
        // partner says it replicates, or one it simply does not serve would be
        // emptied here.
        List<String> prunableRoots = localRoots.stream().filter(advertisedRoots::contains).toList();
        List<String> partnerUnreadable = HaSyncFiles.parseManifestUnreadable(manifestText).stream()
                .filter(path -> localRoots.contains(path.substring(0, Math.max(0, path.indexOf('/')))))
                .toList();
        // A path that this node excludes is not part of its mirror, so do not report it.
        List<String> missingFromMirror = partnerUnreadable.stream()
                .filter(path -> !HaSyncFiles.isUnreadableExcluded(path.substring(path.indexOf('/') + 1), excludes))
                .toList();
        Deletions deletions = propagateDeletions(prunableRoots, manifestPaths, deletionExcludes, partnerUnreadable);
        int deleted = deletions.count();
        bootConfigChanged |= deletions.bootConfigChanged();

        if (!unconfiguredRoots.isEmpty()) {
            LOG.warn("HA sync: partner also replicates {} which this node does not list in "
                    + "<sync-roots>; those files were skipped", unconfiguredRoots);
        }

        if (fetched > 0 || failed > 0 || deleted > 0) {
            LOG.info("HA sync complete: {} files fetched, {} deleted, {} failed", fetched, deleted, failed);
        } else {
            LOG.debug("HA sync complete: no changes");
        }
        if (bootConfigChanged) {
            LOG.warn("HA sync: changed configuration that is only read at startup; this node must be "
                    + "restarted before those values take effect");
            recorder.bootConfigChanged();
        }
        if (failed > 0) {
            // Partially mirrored is not mirrored: promoting here would start from
            // configuration that differs from the active node's.
            recorder.syncFailed(failed + " file(s) failed to sync");
        } else if (deletions.failure() != null) {
            recorder.syncFailed(deletions.failure());
        } else if (!missingFromMirror.isEmpty()) {
            LOG.warn("HA sync: partner could not read {}; this node keeps its own copies", missingFromMirror);
            recorder.syncFailed(abbreviate("partner could not read " + String.join(", ", missingFromMirror)));
        } else {
            recorder.syncSucceeded();
        }
    }

    /** Outcome of a deletion pass. {@code failure} is non-null when files that
     * the partner removed could not be removed here, which leaves this node
     * holding configuration the active node no longer has. */
    private record Deletions(int count, boolean bootConfigChanged, String failure) {}

    /** True if the entry is read once at JVM startup (so syncing it leaves the
     * running process behind its own files until restarted). */
    private static boolean isBootOnly(HaSyncFiles.Entry entry) {
        if (!HaSyncFiles.DEFAULT_ROOT.equals(entry.root())) {
            return false;
        }
        String p = entry.relativePath();
        return BOOT_ONLY_FILES.contains(p) || p.startsWith(BOOT_ONLY_DIR);
    }

    // -------------------------------------------------------------------------
    // Manifest + transfer
    // -------------------------------------------------------------------------

    /** @return the raw manifest text; throws if it could not be fetched, so the
     * caller records the reason instead of leaving the last status untouched. */
    private String fetchManifest(String baseUrl, String authHeader) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/rest/ha/sync/manifest"))
                .header("Authorization", authHeader)
                .GET()
                .timeout(Duration.ofSeconds(30))
                .build();
        HttpResponse<String> response =
                httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("manifest request returned HTTP " + response.statusCode()
                    + ": " + abbreviate(response.body()));
        }
        return response.body();
    }

    /** Keeps text from the partner to one short line for logs and status. */
    private static String abbreviate(String text) {
        String line = text.replaceAll("\\s+", " ").trim();
        return line.length() <= MAX_DETAIL_LENGTH ? line : line.substring(0, MAX_DETAIL_LENGTH) + "...";
    }

    private boolean localMatches(Path etcRoot, HaSyncFiles.Entry entry) throws IOException {
        Path local = HaSyncFiles.resolveSafe(etcRoot, entry.relativePath());
        return Files.isRegularFile(local)
                && Files.size(local) == entry.size()
                && HaSyncFiles.sha256(local).equals(entry.sha256());
    }

    /** Downloads one file as raw bytes, stages it, verifies the hash, then
     * moves it into place atomically. */
    private void fetchFile(String baseUrl, String authHeader, Path etcRoot, HaSyncFiles.Entry entry)
            throws Exception {
        Path target = HaSyncFiles.resolveSafe(etcRoot, entry.relativePath());

        String encoded = URLEncoder.encode(entry.relativePath(), StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/rest/ha/sync/file?root="
                        + URLEncoder.encode(entry.root(), StandardCharsets.UTF_8) + "&f=" + encoded))
                .header("Authorization", authHeader)
                .GET()
                .timeout(Duration.ofSeconds(120))
                .build();
        HttpResponse<byte[]> response =
                httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("file request returned HTTP " + response.statusCode()
                    + ": " + abbreviate(new String(response.body(), StandardCharsets.UTF_8)));
        }

        Files.createDirectories(target.getParent());
        Path staged = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".sync");
        try {
            Files.write(staged, response.body());
            String stagedHash = HaSyncFiles.sha256(staged);
            if (!stagedHash.equals(entry.sha256())) {
                throw new IOException("hash mismatch for " + entry.relativePath()
                        + " (file changed on partner mid-transfer?)");
            }
            // Last check before touching the live file: the download and hash
            // verification above can take long enough for a promotion to land.
            if (stateSupplier.get() == HaInstanceState.ACTIVE) {
                throw new IOException("instance became ACTIVE mid-transfer; discarding "
                        + entry.relativePath());
            }
            try {
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
            }
            LOG.debug("HA sync: wrote {}", entry.relativePath());
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** Deletes local in-scope files that no longer exist on the partner.
     * {@code excludes} must already be the union of both nodes' exclusions.
     * Paths in {@code partnerUnreadable} still exist on the partner and are kept.
     * Each one can be a directory, with or without a trailing "/". */
    private Deletions propagateDeletions(List<String> roots, Set<String> manifestPaths, List<String> excludes,
                                         List<String> partnerUnreadable) {
        int deleted = 0;
        boolean bootConfigChanged = false;
        try {
            List<String> localUnreadable = new ArrayList<>();
            for (HaSyncFiles.Entry local : HaSyncFiles.buildManifest(roots, excludes, localUnreadable)) {
                String path = local.root() + '/' + local.relativePath();
                if (manifestPaths.contains(path) || partnerUnreadable.stream().anyMatch(
                        u -> path.equals(u) || path.startsWith(u.endsWith("/") ? u : u + '/'))) {
                    continue;
                }
                Path etcRoot = HaSyncFiles.root(local.root());
                if (stateSupplier.get() == HaInstanceState.ACTIVE) {
                    LOG.warn("HA sync: this instance became ACTIVE mid-cycle; aborting deletion propagation");
                    return new Deletions(deleted, bootConfigChanged, null);
                }
                Path p = HaSyncFiles.resolveSafe(etcRoot, local.relativePath());
                Files.deleteIfExists(p);
                deleted++;
                // Removing a startup-only file leaves the running JVM on the value
                // it booted with, exactly as replacing one does.
                if (isBootOnly(local)) {
                    bootConfigChanged = true;
                }
                LOG.info("HA sync: deleted {} (removed on partner)", local.relativePath());
            }
            if (!localUnreadable.isEmpty()) {
                return new Deletions(deleted, bootConfigChanged,
                        abbreviate("this node could not read " + String.join(", ", localUnreadable)));
            }
        } catch (Exception e) {
            LOG.warn("HA sync: deletion propagation failed: {}", HaSyncFiles.describe(e));
            return new Deletions(deleted, bootConfigChanged,
                    "deletion propagation failed: " + HaSyncFiles.describe(e));
        }
        return new Deletions(deleted, bootConfigChanged, null);
    }

    // -------------------------------------------------------------------------
    // SCV credential resolution
    // -------------------------------------------------------------------------

    /**
     * Resolves an SCV expression {@code ${scv:alias:attribute}} — optionally
     * with a {@code |default} segment, used when the alias/attribute cannot be
     * resolved — by reading the local vault. Returns the raw string unchanged
     * if it is not an SCV expression.
     */
    String resolveScvExpression(String expression) {
        if (expression == null) return null;

        Matcher m = SCV_PATTERN.matcher(expression.trim());
        if (!m.matches()) {
            return expression; // treat as literal password
        }

        String alias = m.group(1);
        String attribute = m.group(2);
        String fallback = m.group(3);

        try {
            SecureCredentialsVault scv = loadScv();
            Credentials creds = scv.getCredentials(alias);
            if (creds == null) {
                if (fallback != null) {
                    LOG.warn("HA sync: no SCV entry for alias '{}'; using the expression's default", alias);
                    return fallback;
                }
                LOG.warn("HA sync: no SCV entry found for alias '{}'", alias);
                return null;
            }
            String value;
            if ("username".equals(attribute)) {
                value = creds.getUsername();
            } else if ("password".equals(attribute)) {
                value = creds.getPassword();
            } else {
                value = creds.getAttribute(attribute);
            }
            if (value == null) {
                if (fallback != null) {
                    LOG.warn("HA sync: SCV alias '{}' has no attribute '{}'; using the expression's default", alias, attribute);
                    return fallback;
                }
                LOG.warn("HA sync: SCV alias '{}' has no attribute '{}'", alias, attribute);
            }
            return value;
        } catch (Exception e) {
            if (fallback != null) {
                LOG.warn("HA sync: failed to resolve SCV expression for alias '{}'; using the expression's default: {}",
                        alias, e.toString());
                return fallback;
            }
            LOG.error("HA sync: failed to resolve SCV expression for alias '{}'", alias, e);
            return null;
        }
    }

    /** The stock vault: resolves the keystore key and type (JCEKS or PKCS12)
     * from system properties and opennms.properties(.d). */
    private SecureCredentialsVault loadScv() {
        return JCEKSSecureCredentialsVault.defaultScv();
    }

    private static String basicAuthHeader(String username, String password) {
        String credentials = username + ":" + password;
        return "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    private static String extractScvAlias(String expression) {
        if (expression == null) return "(none)";
        Matcher m = SCV_PATTERN.matcher(expression.trim());
        return m.matches() ? m.group(1) : "(literal)";
    }
}
