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

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.util.concurrent.ThreadFactoryBuilder;

/**
 * Reloads the classification engine periodically, so that rule changes made outside this
 * instance are picked up. Sentinel has no rule editor and depends on this.
 */
public class ClassificationEngineReloader {

    private static final Logger LOG = LoggerFactory.getLogger(ClassificationEngineReloader.class);

    private final ScheduledExecutorService executorService = Executors.newSingleThreadScheduledExecutor(
            new ThreadFactoryBuilder().setNameFormat("ClassificationEngineReloader").setDaemon(true).build());

    public ClassificationEngineReloader(AsyncReloadingClassificationEngine engine, String reloadIntervalString) {
        final int reloadInterval = Integer.parseInt(reloadIntervalString);
        LOG.debug("Scheduling reload of classification engine every {} seconds", reloadInterval);
        executorService.scheduleWithFixedDelay(() -> {
            LOG.debug("Performing reload of Classification Engine...");
            try {
                engine.reloadAndWait();
                LOG.debug("Reload of Classification Engine performed. Next reload will be in {} seconds", reloadInterval);
            } catch (Exception e) {
                // a throwing task would end the schedule
                LOG.error("reload of classification engine failed, next reload in {} seconds", reloadInterval, e);
            }
        }, reloadInterval, reloadInterval, TimeUnit.SECONDS);
    }

    public void shutdown() {
        LOG.debug("Shutting down {}", getClass().getSimpleName());
        executorService.shutdown();
    }
}
