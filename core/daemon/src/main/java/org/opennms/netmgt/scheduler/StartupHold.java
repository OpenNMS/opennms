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
package org.opennms.netmgt.scheduler;

import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;

import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventListener;
import org.opennms.netmgt.events.api.EventSubscriptionService;
import org.opennms.netmgt.events.api.model.IEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds a task until OpenNMS completes its startup.
 * <p>
 * The task runs when the {@link EventConstants#OPENNMS_STARTED_UEI} event arrives, or when the maximum wait ends.
 * If OpenNMS is not in its startup, the task runs at once.
 */
public final class StartupHold implements EventListener {

    private static final Logger LOG = LoggerFactory.getLogger(StartupHold.class);

    /** Maximum wait for the event in milliseconds. */
    public static final long MAX_WAIT = 60_000;

    private static volatile boolean startupInProgress = false;

    private final String name;
    private final EventSubscriptionService eventService;
    private final Runnable task;
    private final AtomicBoolean done = new AtomicBoolean();
    private Timer timer;

    private StartupHold(final String name, final EventSubscriptionService eventService, final Runnable task) {
        this.name = name;
        this.eventService = eventService;
        this.task = task;
    }

    /**
     * Sets if OpenNMS is in its startup. The default is false.
     */
    public static void setStartupInProgress(final boolean startupInProgress) {
        StartupHold.startupInProgress = startupInProgress;
    }

    /**
     * Runs the task when OpenNMS completes its startup.
     *
     * @param name the name of the owner of the task
     * @param eventService the service that supplies the event
     * @param task the task to run
     * @return the hold
     */
    public static StartupHold runAfterStartup(final String name, final EventSubscriptionService eventService, final Runnable task) {
        return runAfterStartup(name, eventService, task, MAX_WAIT);
    }

    static StartupHold runAfterStartup(final String name, final EventSubscriptionService eventService, final Runnable task, final long maxWait) {
        final StartupHold hold = new StartupHold(name, eventService, task);
        if (!startupInProgress) {
            hold.release("OpenNMS is not in its startup");
            return hold;
        }
        hold.timer = new Timer(hold.getName(), true);
        eventService.addEventListener(hold, EventConstants.OPENNMS_STARTED_UEI);
        hold.timer.schedule(new TimerTask() {
            @Override
            public void run() {
                hold.release("the event did not arrive in " + maxWait + " ms");
            }
        }, maxWait);
        return hold;
    }

    /**
     * Discards the task if it did not run.
     *
     * @return true if this call discarded the task
     */
    public boolean cancel() {
        if (done.compareAndSet(false, true)) {
            stopWaiting();
            return true;
        }
        return false;
    }

    @Override
    public String getName() {
        return name + "-StartupHold";
    }

    @Override
    public void onEvent(final IEvent event) {
        release("OpenNMS completed its startup");
    }

    private void release(final String reason) {
        if (done.compareAndSet(false, true)) {
            stopWaiting();
            LOG.info("{}: {}. The held task runs now.", name, reason);
            task.run();
        }
    }

    private void stopWaiting() {
        if (timer != null) {
            timer.cancel();
            eventService.removeEventListener(this, EventConstants.OPENNMS_STARTED_UEI);
        }
    }
}
