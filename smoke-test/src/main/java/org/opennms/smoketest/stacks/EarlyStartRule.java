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
package org.opennms.smoketest.stacks;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.opennms.smoketest.containers.OpenNMSContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;

/**
 * Starts containers in the background while OpenNMS starts its daemons. Their start then occurs at the same time as
 * the OpenNMS start, and not after it.
 *
 * The rule from {@link #waitFor(GenericContainer)} must be before the rule of the container. It waits until the
 * background start is complete. The rule of the container then finds the container started, and stops it after the
 * tests. If the background start fails, the rule of the container starts the container again and reports the failure.
 */
public class EarlyStartRule implements TestRule {
    private static final Logger LOG = LoggerFactory.getLogger(EarlyStartRule.class);

    /** OpenNMS logs "Beginning startup" after the database installation. Sentinel needs the database schema. */
    private static final long STARTUP_BEGUN_TIMEOUT_MINUTES = 10;

    private final OpenNMSContainer opennms;
    private final List<GenericContainer<?>> containers;
    private final List<Future<?>> starts = new ArrayList<>();

    public EarlyStartRule(final OpenNMSContainer opennms, final List<? extends GenericContainer<?>> containers) {
        this.opennms = opennms;
        this.containers = new ArrayList<>(containers);
    }

    @Override
    public Statement apply(final Statement base, final Description description) {
        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                final ExecutorService executor = Executors.newCachedThreadPool();
                try {
                    starts.clear();
                    for (final GenericContainer<?> container : containers) {
                        starts.add(executor.submit(() -> {
                            if (opennms.awaitStartupBegun(STARTUP_BEGUN_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                                container.start();
                            }
                            return null;
                        }));
                    }
                    base.evaluate();
                } finally {
                    executor.shutdownNow();
                }
            }
        };
    }

    /**
     * Returns a rule that waits until the background start of the container is complete.
     */
    public TestRule waitFor(final GenericContainer<?> container) {
        // Compare by identity. GenericContainer.equals() compares the configuration.
        int found = -1;
        for (int i = 0; i < containers.size(); i++) {
            if (containers.get(i) == container) {
                found = i;
            }
        }
        final int index = found;
        if (index < 0) {
            throw new IllegalArgumentException("The container is not part of this rule: " + container);
        }
        return (base, description) -> new Statement() {
            @Override
            public void evaluate() throws Throwable {
                try {
                    starts.get(index).get();
                } catch (final ExecutionException e) {
                    LOG.warn("The background start of {} failed. The container starts again.", container.getDockerImageName(), e.getCause());
                    container.stop();
                }
                base.evaluate();
            }
        };
    }
}
