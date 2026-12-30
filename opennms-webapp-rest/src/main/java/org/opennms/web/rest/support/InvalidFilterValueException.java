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
package org.opennms.web.rest.support;

/**
 * A value of a FIQL query term that is not in the format its property takes. The search is answered with 400 and
 * a message that names the property and the accepted format.
 */
public class InvalidFilterValueException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    private final String m_acceptedFormat;

    /** @param acceptedFormat the accepted format, to follow "needs", such as "a whole number" */
    public InvalidFilterValueException(final String acceptedFormat, final Throwable cause) {
        super("The value needs to be " + acceptedFormat, cause);
        m_acceptedFormat = acceptedFormat;
    }

    public String getAcceptedFormat() {
        return m_acceptedFormat;
    }
}
