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
package org.opennms.netmgt.flows.classification.internal;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.opennms.netmgt.flows.classification.ClassificationEngine;
import org.opennms.netmgt.flows.classification.ClassificationRequest;
import org.opennms.netmgt.flows.classification.persistence.api.Rule;

public class ClassificationEngineReloaderTest {

    /** A failed first reload and a failed periodic reload must not end the schedule; the next successful reload heals the engine. */
    @Test
    public void keepsReloadingAfterAFailure() throws Exception {
        final AtomicInteger reloads = new AtomicInteger();
        final ClassificationEngine delegate = new ClassificationEngine() {
            @Override
            public String classify(final ClassificationRequest classificationRequest) {
                return "ok";
            }

            @Override
            public List<Rule> getInvalidRules() {
                return List.of();
            }

            @Override
            public void reload() {
                // the first reload runs when the async engine starts; the second one is the first periodic reload
                // the first reload runs in the constructor of the engine, the second is the first periodic one
                if (reloads.incrementAndGet() <= 2) {
                    throw new IllegalStateException("database is away");
                }
            }

            @Override
            public void addClassificationRulesReloadedListener(final ClassificationRulesReloadedListener listener) {
            }

            @Override
            public void removeClassificationRulesReloadedListener(final ClassificationRulesReloadedListener listener) {
            }
        };
        final AsyncReloadingClassificationEngine engine = new AsyncReloadingClassificationEngine(delegate);
        final ClassificationEngineReloader reloader = new ClassificationEngineReloader(engine, "1");
        try {
            await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> assertThat(reloads.get(), greaterThanOrEqualTo(3)));
            await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(engine.classify(new ClassificationRequest()), is("ok")));
        } finally {
            reloader.shutdown();
        }
    }
}
