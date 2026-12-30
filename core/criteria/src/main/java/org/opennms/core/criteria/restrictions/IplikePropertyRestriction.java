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
package org.opennms.core.criteria.restrictions;

/**
 * An {@code iplike} rule on a mapped property, such as {@code ipAddr} or, on a joined alias,
 * {@code ipInterface.ipAddress}. The property is resolved to its column, and so never goes into the
 * SQL text itself. {@link IplikeRestriction} names a column of the root entity instead.
 */
public class IplikePropertyRestriction extends AttributeValueRestriction {

    public IplikePropertyRestriction(final String property, final String rule) {
        super(RestrictionType.IPLIKE_PROPERTY, property, rule);
    }

    public String getRule() {
        return (String) getValue();
    }

    @Override
    public void visit(final RestrictionVisitor visitor) {
        visitor.visitIplikeProperty(this);
    }

    @Override
    public String toString() {
        return "IplikePropertyRestriction [property=" + getAttribute() + ", rule=" + getValue() + "]";
    }
}
