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
package org.opennms.netmgt.config.datacollection;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlAttribute;
import javax.xml.bind.annotation.XmlRootElement;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Parameters to be used for configuration this strategy.
 */

@XmlRootElement(name="parameter", namespace="http://xmlns.opennms.org/xsd/config/datacollection")
@XmlAccessorType(XmlAccessType.NONE)
public class Parameter implements org.opennms.netmgt.collection.api.Parameter, Serializable {
    private static final long serialVersionUID = 1202340599637121415L;

    /**
     * Field _key.
     */
    @XmlAttribute(name="key", required=true)
    @JsonProperty("key")
    private String m_key;

    /**
     * Field _value.
     */
    @XmlAttribute(name="value", required=true)
    @JsonProperty("value")
    private String m_value;

    public Parameter() {
        super();
    }

    public Parameter(final String key, final String value) {
        m_key = key.intern();
        m_value = value.intern();
    }

    /**
     * For the configuration manager JSON of the strategies: their parameter lists hold
     * {@link org.opennms.netmgt.collection.api.Parameter}s, which Jackson can't instantiate, and may contain foreign
     * implementations (e.g. from OIA extensions).
     *
     * @return the parameters as instances of this class, null if {@code parameters} is null
     */
    static List<Parameter> toJsonList(final List<org.opennms.netmgt.collection.api.Parameter> parameters) {
        if (parameters == null) {
            return null;
        }
        final List<Parameter> jsonParameters = new ArrayList<>(parameters.size());
        for (final org.opennms.netmgt.collection.api.Parameter parameter : parameters) {
            jsonParameters.add(parameter instanceof Parameter
                    ? (Parameter) parameter
                    : new Parameter(parameter.getKey(), parameter.getValue()));
        }
        return jsonParameters;
    }

    /**
     * @return a mutable parameter list of a strategy, see {@link #toJsonList(List)}
     */
    static List<org.opennms.netmgt.collection.api.Parameter> fromJsonList(final List<Parameter> parameters) {
        return parameters == null ? new ArrayList<>() : new ArrayList<>(parameters);
    }

    public String getKey() {
        return m_key;
    }

    public void setKey(final String key) {
        m_key = key.intern();
    }

    public String getValue() {
        return m_value;
    }

    public void setValue(final String value) {
        m_value = value.intern();
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((m_key == null) ? 0 : m_key.hashCode());
        result = prime * result + ((m_value == null) ? 0 : m_value.hashCode());
        return result;
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (!(obj instanceof Parameter)) {
            return false;
        }
        final Parameter other = (Parameter) obj;
        if (m_key == null) {
            if (other.m_key != null) {
                return false;
            }
        } else if (!m_key.equals(other.m_key)) {
            return false;
        }
        if (m_value == null) {
            if (other.m_value != null) {
                return false;
            }
        } else if (!m_value.equals(other.m_value)) {
            return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return "Parameter [key=" + m_key + ", value=" + m_value + "]";
    }

}
