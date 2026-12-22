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
package org.opennms.netmgt.config.graphcollections;


import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlAttribute;
import javax.xml.bind.annotation.XmlRootElement;

import org.opennms.core.xml.ValidateUsing;
import org.opennms.netmgt.config.utils.ConfigUtils;

/**
 * Class Graph.
 */
@XmlRootElement(name = "Graph")
@XmlAccessorType(XmlAccessType.FIELD)
@ValidateUsing("ksc-performance-reports.xsd")
public class Graph implements Serializable {
    private static final long serialVersionUID = 3L;

    @XmlAttribute(name = "title", required = true)
    private String m_title;

    @XmlAttribute(name = "resourceId")
    private String m_resourceId;

    @XmlAttribute(name = "nodeId")
    private String m_nodeId;

    @XmlAttribute(name = "nodeSource")
    private String m_nodeSource;

    @XmlAttribute(name = "domain")
    private String m_domain;

    @XmlAttribute(name = "interfaceId")
    private String m_interfaceId;

    @XmlAttribute(name = "timespan", required = true)
    private String m_timespan;

    /** Required for a prefab graph, absent on an adhoc or a flow one. */
    @XmlAttribute(name = "graphtype")
    private String m_graphtype;

    @XmlAttribute(name = "extlink")
    private String m_extlink;

    /** "prefab", "adhoc" or "flow"; absent means prefab, so files written before the attribute existed keep working. */
    @XmlAttribute(name = "kind")
    private String m_kind;

    /** The ad-hoc graph builder's state, as the query string of its share link. Adhoc graphs only. */
    @XmlAttribute(name = "adhocState")
    private String m_adhocState;

    /** The selection of the Flow Graphs page, as the query string of its address with the node added. Flow graphs only. */
    @XmlAttribute(name = "flowState")
    private String m_flowState;

    public Graph() {
    }

    public String getTitle() {
        return m_title;
    }

    public void setTitle(final String title) {
        m_title = ConfigUtils.assertNotNull(title, "title");
    }

    public Optional<String> getResourceId() {
        return Optional.ofNullable(m_resourceId);
    }

    public void setResourceId(final String resourceId) {
        m_resourceId = ConfigUtils.normalizeString(resourceId);
    }

    public Optional<String> getNodeId() {
        return Optional.ofNullable(m_nodeId);
    }

    public void setNodeId(final String nodeId) {
        m_nodeId = ConfigUtils.normalizeString(nodeId);
    }

    public Optional<String> getNodeSource() {
        return Optional.ofNullable(m_nodeSource);
    }

    public void setNodeSource(final String nodeSource) {
        m_nodeSource = ConfigUtils.normalizeString(nodeSource);
    }

    public Optional<String> getDomain() {
        return Optional.ofNullable(m_domain);
    }

    public void setDomain(final String domain) {
        m_domain = ConfigUtils.normalizeString(domain);
    }

    public Optional<String> getInterfaceId() {
        return Optional.ofNullable(m_interfaceId);
    }

    public void setInterfaceId(final String interfaceId) {
        m_interfaceId = ConfigUtils.normalizeString(interfaceId);
    }

    public String getTimespan() {
        return m_timespan;
    }

    public void setTimespan(final String timespan) {
        m_timespan = ConfigUtils.assertNotEmpty(timespan, "timespan");
    }

    public Optional<String> getGraphtype() {
        return Optional.ofNullable(m_graphtype);
    }

    public void setGraphtype(final String graphtype) {
        m_graphtype = ConfigUtils.normalizeString(graphtype);
    }

    public Optional<String> getExtlink() {
        return Optional.ofNullable(m_extlink);
    }

    public void setExtlink(final String extlink) {
        m_extlink = ConfigUtils.normalizeString(extlink);
    }

    public Optional<String> getKind() {
        return Optional.ofNullable(m_kind);
    }

    public void setKind(final String kind) {
        m_kind = ConfigUtils.normalizeString(kind);
    }

    public Optional<String> getAdhocState() {
        return Optional.ofNullable(m_adhocState);
    }

    public void setAdhocState(final String adhocState) {
        m_adhocState = ConfigUtils.normalizeString(adhocState);
    }

    public Optional<String> getFlowState() {
        return Optional.ofNullable(m_flowState);
    }

    public void setFlowState(final String flowState) {
        m_flowState = ConfigUtils.normalizeString(flowState);
    }

    @Override
    public int hashCode() {
        return Objects.hash(m_title, 
                            m_resourceId, 
                            m_nodeId, 
                            m_nodeSource, 
                            m_domain, 
                            m_interfaceId, 
                            m_timespan, 
                            m_graphtype, 
                            m_extlink,
                            m_kind,
                            m_adhocState,
                            m_flowState);
    }

    @Override
    public boolean equals(final Object obj) {
        if ( this == obj ) {
            return true;
        }

        if (obj instanceof Graph) {
            final Graph that = (Graph)obj;
            return Objects.equals(this.m_title, that.m_title)
                    && Objects.equals(this.m_resourceId, that.m_resourceId)
                    && Objects.equals(this.m_nodeId, that.m_nodeId)
                    && Objects.equals(this.m_nodeSource, that.m_nodeSource)
                    && Objects.equals(this.m_domain, that.m_domain)
                    && Objects.equals(this.m_interfaceId, that.m_interfaceId)
                    && Objects.equals(this.m_timespan, that.m_timespan)
                    && Objects.equals(this.m_graphtype, that.m_graphtype)
                    && Objects.equals(this.m_extlink, that.m_extlink)
                    && Objects.equals(this.m_kind, that.m_kind)
                    && Objects.equals(this.m_adhocState, that.m_adhocState)
                    && Objects.equals(this.m_flowState, that.m_flowState);
        }
        return false;
    }

}
