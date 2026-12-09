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
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.Test;
import org.opennms.netmgt.dao.api.SessionUtils;
import org.opennms.netmgt.flows.classification.ClassificationEngine;
import org.opennms.netmgt.flows.classification.ClassificationRequest;
import org.opennms.netmgt.flows.classification.persistence.api.Rule;

public class AsyncReloadClassificationEngineTest {

    @Test
    public void reloadsAreInterrupted() {
        var ce = new SleepingEngine();
        var x = new AsyncReloadingClassificationEngine(ce, null);

        // first reload is triggered right away
        await().untilAsserted(() -> assertThat(ce.started.get(), is(1)));
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(0)));

        x.reload();
        await().untilAsserted(() -> assertThat(ce.started.get(), is(2)));
        // if a load process is under way then a reload triggers an interruption
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(1)));

        x.reload();
        await().untilAsserted(() -> assertThat(ce.started.get(), is(3)));
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(2)));
        x.reload();
        await().untilAsserted(() -> assertThat(ce.started.get(), is(4)));
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(3)));

        ce.sleep.set(false);
        await().untilAsserted(() -> assertThat(ce.completed.get(), is(true)));

        ce.sleep.set(true);

        x.reload();
        await().untilAsserted(() -> assertThat(ce.started.get(), is(5)));
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(3)));
        x.reload();
        await().untilAsserted(() -> assertThat(ce.started.get(), is(6)));
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(4)));
        ce.sleep.set(false);
    }

    /**
     * Each reload runs inside the read-only transaction on the reload thread. An interrupted reload
     * must leave the transaction as an interruption, so that the replacement reload and a waiting
     * classification complete.
     */
    @Test
    public void reloadsRunInsideTheTransaction() throws Exception {
        var ce = new SleepingEngine();
        var transactions = new AtomicInteger();
        var transactionThread = new AtomicReference<Thread>();
        var sessionUtils = new SessionUtils() {
            @Override
            public <V> V withTransaction(Supplier<V> supplier) {
                return supplier.get();
            }

            @Override
            public <V> V withReadOnlyTransaction(Supplier<V> supplier) {
                transactions.incrementAndGet();
                transactionThread.set(Thread.currentThread());
                return supplier.get();
            }

            @Override
            public <V> V withManualFlush(Supplier<V> supplier) {
                return supplier.get();
            }
        };

        var x = new AsyncReloadingClassificationEngine(ce, sessionUtils);
        await().untilAsserted(() -> assertThat(ce.started.get(), is(1)));
        assertThat(transactions.get(), is(1));
        assertThat(transactionThread.get(), not(nullValue()));
        assertThat(transactionThread.get(), not(Thread.currentThread()));

        // blocks until a reload completes
        var classified = CompletableFuture.supplyAsync(() -> x.classify(new ClassificationRequest()));

        // interrupt the first reload inside its transaction
        x.reload();
        await().untilAsserted(() -> assertThat(ce.interrupted.get(), is(1)));
        await().untilAsserted(() -> assertThat(ce.started.get(), is(2)));

        ce.sleep.set(false);
        await().untilAsserted(() -> assertThat(ce.completed.get(), is(true)));

        // the interrupted reload did not fail the engine: the waiting classification completes
        assertThat(classified.get(10, TimeUnit.SECONDS), is(nullValue()));
        assertThat(transactions.get(), is(2));
    }

    /** Sleeps in reload() until released, and counts starts, interruptions and completions. */
    private static class SleepingEngine implements ClassificationEngine {
        final AtomicInteger started = new AtomicInteger();
        final AtomicInteger interrupted = new AtomicInteger();
        final AtomicBoolean sleep = new AtomicBoolean(true);
        final AtomicBoolean completed = new AtomicBoolean(false);

        @Override
        public String classify(ClassificationRequest classificationRequest) {
            return null;
        }

        @Override
        public List<Rule> getInvalidRules() {
            return null;
        }

        @Override
        public void reload() throws InterruptedException {
            started.incrementAndGet();
            try {
                while (sleep.get()) Thread.sleep(1000);
                completed.set(true);
            } catch (InterruptedException e) {
                interrupted.incrementAndGet();
                throw e;
            }
        }

        @Override
        public void addClassificationRulesReloadedListener(final ClassificationRulesReloadedListener classificationRulesReloadedListener) {
        }

        @Override
        public void removeClassificationRulesReloadedListener(final ClassificationRulesReloadedListener classificationRulesReloadedListener) {
        }
    }
}
