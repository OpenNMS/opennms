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

/**
 * Calculates the delay of the first run of a scheduled task at startup.
 * <p>
 * If all tasks run at once at startup, they compete for CPU and database connections while OpenNMS starts.
 * Each task gets an offset in its interval, so that the first runs are spread over the interval.
 * A task gets the same offset for the same key, so the offsets do not change between restarts.
 */
public final class FirstRunOffset {

    /**
     * Default maximum delay in milliseconds.
     * The limit makes sure that a task with a long interval runs soon after each restart.
     */
    public static final long DEFAULT_MAX_OFFSET = 300_000;

    private FirstRunOffset() {
    }

    /**
     * Gets the delay of the first run.
     * <p>
     * The delay is a multiple of one second. The scheduler keeps one queue for each different delay, so this
     * limits the number of queues.
     *
     * @param key a text that identifies the task, for example the node ID, the IP address and the service name
     * @param interval the interval of the task in milliseconds
     * @param maxOffset the maximum delay in milliseconds. A value of 0 or less disables the delay.
     * @return a delay in milliseconds, from 0 to less than the smaller of the interval and maxOffset
     */
    public static long of(final String key, final long interval, final long maxOffset) {
        final long window = Math.min(interval, maxOffset) / 1000;
        if (window <= 1) {
            return 0;
        }
        // Mix the bits of the hash code (finalizer of MurmurHash3), so that similar keys get different offsets.
        long h = key.hashCode();
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return Math.floorMod(h, window) * 1000;
    }
}
