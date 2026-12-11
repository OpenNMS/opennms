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

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.opennms.netmgt.flows.classification.ClassificationEngine;
import org.opennms.netmgt.flows.classification.ClassificationRequest;
import org.opennms.netmgt.flows.classification.persistence.api.Rule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A classification engine that does reloads asynchronously.
 * <p>
 * Reloads are triggered oftentimes while editing classification rules. In addition, reloads may take a couple of seconds
 * depending on the enabled rules. In order to keep the front-end responsive, reloads are done asynchronously.
 * Usages of the classification engine are blocked until the first reload did finish. If the first reload fails then
 * usages fail until a following reload succeeds. Later reloads do not block usages, and a failed later reload does
 * not stop them; the delegate classifies with its previous rules until a reload succeeds. The rule editor uses
 * {@link #classifyWithLatestRules} and {@link #getInvalidRulesOfLatestReload}, which wait for a running reload and
 * fail when the last reload failed.
 */
public class AsyncReloadingClassificationEngine implements ClassificationEngine {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncReloadingClassificationEngine.class);

    private enum State {
        READY, RELOADING, FAILED
    }

    private final ClassificationEngine delegate;

    // uses at most one additional thread; if the thread is not used for 60 seconds then it is terminated
    // -> uses no additional resources while being idle
    private final ExecutorService executorService = new ThreadPoolExecutor(0, 1,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), // multiple reloads may have been enqueued and cancelled
            runnable -> new Thread(runnable, "AsyncReloadingClassificationEngine")
    );

    private State state = State.READY;
    private boolean loadedOnce = false;
    private Throwable reloadException;
    private Future<?> reloadFuture;

    public AsyncReloadingClassificationEngine(ClassificationEngine delegate) {
        this.delegate = delegate;
        // trigger reload
        // -> blocks classification requests until classification engine is ready
        reload();
    }

    private void setState(State newState) {
        state = newState;
        notifyAll();
    }

    private synchronized void waitUntilReadyOrFailed() {
        waitUntil(false);
    }

    /** Waits until the engine can classify. The delegate keeps its previous rules while a reload runs. */
    private synchronized void waitUntilUsable() {
        waitUntil(true);
    }

    private void waitUntil(boolean previousRulesAreSufficient) {
        while (true) {
            switch (state) {
                case READY:
                    return;
                case RELOADING:
                    if (previousRulesAreSufficient && loadedOnce) {
                        return;
                    }
                    break;
                case FAILED:
                    if (previousRulesAreSufficient && loadedOnce) {
                        return;
                    }
                    throw new RuntimeException("classification engine can not be used because last reload failed", reloadException);
            }
            try {
                wait();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    private void doReload() {
        // this method must not modify the state because it not synchronized
        try {
            LOG.debug("reload classification engine");
            delegate.reload();
            LOG.debug("classification engine reloaded");
            onReloadSucceeded();
        } catch (InterruptedException e) {
            LOG.debug("reload was interrupted");
            // another reload is submitted or already under way that changes the state on its completion
        } catch (Throwable e) {
            if (loadedOnce) {
                LOG.error("reload of classification engine failed, flows are classified with the previous rules until a reload succeeds", e);
            } else {
                LOG.error("reload of classification engine failed, flows are not classified until a reload succeeds", e);
            }
            onReloadFailed(e);
        }
    }

    private synchronized void onReloadSucceeded() {
        loadedOnce = true;
        setState(State.READY);
    }

    private synchronized void onReloadFailed(Throwable e) {
        reloadException = e;
        setState(State.FAILED);
    }

    @Override
    public String classify(ClassificationRequest classificationRequest) {
        waitUntilUsable();
        return delegate.classify(classificationRequest);
    }

    @Override
    public List<Rule> getInvalidRules() {
        waitUntilUsable();
        return delegate.getInvalidRules();
    }

    /** Classifies with the rules of the latest reload. Waits while a reload runs. */
    public String classifyWithLatestRules(ClassificationRequest classificationRequest) {
        waitUntilReadyOrFailed();
        return delegate.classify(classificationRequest);
    }

    /** Returns the invalid rules of the latest reload. Waits while a reload runs. */
    public List<Rule> getInvalidRulesOfLatestReload() {
        waitUntilReadyOrFailed();
        return delegate.getInvalidRules();
    }

    /**
     * Reloads and returns when the reload has finished. Throws when the reload failed.
     */
    public void reloadAndWait() {
        reload();
        waitUntilReadyOrFailed();
    }

    @Override
    public synchronized void reload() {
        switch (state) {
            case READY:
            case FAILED:
                try {
                    reloadFuture = executorService.submit(this::doReload);
                    setState(State.RELOADING);
                } catch (Throwable t) {
                    LOG.error("could not submit reload task", t);
                    this.reloadException = t;
                    setState(State.FAILED);
                }
                break;
            case RELOADING:
                reloadFuture.cancel(true);
                reloadFuture = executorService.submit(this::doReload);
                break;
        }
    }

    public void addClassificationRulesReloadedListener(final ClassificationRulesReloadedListener classificationRulesReloadedListener) {
        this.delegate.addClassificationRulesReloadedListener(classificationRulesReloadedListener);
    }

    public void removeClassificationRulesReloadedListener(final ClassificationRulesReloadedListener classificationRulesReloadedListener) {
        this.delegate.removeClassificationRulesReloadedListener(classificationRulesReloadedListener);
    }
}
