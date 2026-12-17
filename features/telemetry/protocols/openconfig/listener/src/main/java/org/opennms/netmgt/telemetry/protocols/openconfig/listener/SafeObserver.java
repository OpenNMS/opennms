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
package org.opennms.netmgt.telemetry.protocols.openconfig.listener;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

/** Serializes calls to a response observer that is used by more than one thread. */
public class SafeObserver<T> {
    private final StreamObserver<T> delegate;
    private boolean done;

    public SafeObserver(final StreamObserver<T> delegate) {
        this.delegate = delegate;
    }

    public synchronized boolean send(final T value) {
        if (done) {
            return false;
        }
        try {
            delegate.onNext(value);
            return true;
        } catch (final RuntimeException e) {
            // The call was cancelled by the peer
            done = true;
            return false;
        }
    }

    public synchronized void complete() {
        if (done) {
            return;
        }
        done = true;
        try {
            delegate.onCompleted();
        } catch (final RuntimeException e) {
            // already closed
        }
    }

    public synchronized void fail(final Status status) {
        if (done) {
            return;
        }
        done = true;
        try {
            delegate.onError(status.asRuntimeException());
        } catch (final RuntimeException e) {
            // already closed
        }
    }
}
