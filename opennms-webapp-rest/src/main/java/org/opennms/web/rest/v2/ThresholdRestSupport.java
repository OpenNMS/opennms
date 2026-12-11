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
package org.opennms.web.rest.v2;

import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

import org.opennms.netmgt.threshd.api.config.ThresholdConfigException;

/**
 * Helpers shared by the two threshold configuration REST services.
 */
abstract class ThresholdRestSupport {

    /**
     * The origin of the changes made through the REST services. Matches the source string the JSP threshold
     * editor used, so event history stays continuous.
     */
    static final String ORIGIN = "Web UI";

    private ThresholdRestSupport() {
    }

    /** Maps a change that the service refused to the response that tells the client why. */
    static Response toResponse(final ThresholdConfigException e) {
        final Status status;
        switch (e.getReason()) {
            case INVALID:
                status = Status.BAD_REQUEST;
                break;
            case NOT_FOUND:
                status = Status.NOT_FOUND;
                break;
            case READ_ONLY:
                status = Status.FORBIDDEN;
                break;
            case CONFLICT:
                status = Status.CONFLICT;
                break;
            case STALE:
                status = Status.PRECONDITION_FAILED;
                break;
            default:
                status = Status.INTERNAL_SERVER_ERROR;
                break;
        }
        return Response.status(status).entity(e.getMessage()).build();
    }
}
