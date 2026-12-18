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
package org.opennms.web.rest.v1;

import java.beans.IntrospectionException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.URI;
import java.util.concurrent.locks.Lock;

import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;
import javax.ws.rs.core.UriInfo;
import javax.xml.datatype.XMLGregorianCalendar;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.security.SecurityContext;

import org.opennms.core.criteria.Criteria;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.IplikeRestriction;
import org.opennms.core.utils.WebSecurityUtils;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.InetAddressTypeEditor;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsSeverity;
import org.opennms.netmgt.model.OnmsSeverityEditor;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.netmgt.model.PrimaryTypeEditor;
import org.opennms.netmgt.provision.persist.StringXmlCalendarPropertyEditor;
import org.opennms.web.api.Authentication;
import org.opennms.web.api.ISO8601DateEditor;
import org.opennms.web.api.InterfaceAddresses;
import org.opennms.web.api.RestUtils;
import org.opennms.web.rest.support.MultivaluedMapImpl;
import org.opennms.web.rest.support.RedirectHelper;
import org.opennms.web.rest.support.WriteOnlyPropertyGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import com.googlecode.concurentlocks.ReadWriteUpdateLock;
import com.googlecode.concurentlocks.ReentrantReadWriteUpdateLock;

/**
 * <p>OnmsRestService class.</p>
 *
 * @author ranger
 * @version $Id: $
 * @since 1.8.1
 */
public class OnmsRestService {
	private static final Logger LOG = LoggerFactory.getLogger(OnmsRestService.class);

	private final ReadWriteUpdateLock m_globalLock = new ReentrantReadWriteUpdateLock();
	private final Lock m_readLock = m_globalLock.updateLock();
	private final Lock m_writeLock = m_globalLock.writeLock();

	protected static final int DEFAULT_LIMIT = 10;

	protected enum ComparisonOperation { EQ, NE, ILIKE, LIKE, IPLIKE, GT, LT, GE, LE, CONTAINS }

	/**
	 * <p>Constructor for OnmsRestService.</p>
	 */
	public OnmsRestService() {
		super();
	}

	protected final void readLock() {
	    m_readLock.lock();
	}
	
	protected final void readUnlock() {
	    m_readLock.unlock();
	}

	protected final void writeLock() {
	    m_writeLock.lock();
	}

	protected final void writeUnlock() {
	    m_writeLock.unlock();
	}


	protected static void applyQueryFilters(final MultivaluedMap<String,String> p, final CriteriaBuilder builder) {
		applyQueryFilters(p, builder, DEFAULT_LIMIT);
	}

	protected static void applyQueryFilters(final MultivaluedMap<String,String> p, final CriteriaBuilder builder, final Integer defaultLimit) {

		final MultivaluedMap<String, String> params = new MultivaluedMapImpl();
	    params.putAll(p);

	    builder.distinct();
	    builder.limit(defaultLimit);

    	if (params.containsKey("limit")) {
    		builder.limit(WebSecurityUtils.safeParseInt(params.getFirst("limit")));
    		params.remove("limit");
    	}
    	if (params.containsKey("offset")) {
    		builder.offset(WebSecurityUtils.safeParseInt(params.getFirst("offset")));
    		params.remove("offset");
    	}

	    if(params.containsKey("orderBy")) {
	    	final String orderBy = WebSecurityUtils.sanitizeString(params.getFirst("orderBy"));
	    	WriteOnlyPropertyGuard.check(orderBy);
	    	builder.clearOrder();
	    	builder.orderBy(orderBy);
			params.remove("orderBy");
			
			if(params.containsKey("order")) {
				if("desc".equalsIgnoreCase(WebSecurityUtils.sanitizeString(params.getFirst("order")))) {
					builder.desc();
				} else {
					builder.asc();
				}
				params.remove("order");
			}
		}

		if (Boolean.getBoolean("org.opennms.web.rest.enableQuery")) {
			final String query = removeParameter(params, "query");
			if (query != null) {
				// Raw SQL can read any column, asset credentials too. Only an administrator can use it.
				if (!isCurrentUserAdmin()) {
					throw getException(Status.FORBIDDEN, "The 'query' parameter requires the ROLE_ADMIN role.");
				}
				builder.sql(query);
			}
		}

		final String matchType;
		final String match = removeParameter(params, "match");
		if (match == null) {
			matchType = "all";
		} else {
			matchType = match;
		}
		builder.match(matchType);

		final Class<?> criteriaClass = builder.toCriteria().getCriteriaClass();
		final BeanWrapper wrapper = getBeanWrapperForClass(criteriaClass);

		final String comparatorParam = removeParameter(params, "comparator", "eq").toLowerCase();
		final Criteria currentCriteria = builder.toCriteria();

		for (final String key : params.keySet()) {
			WriteOnlyPropertyGuard.check(key);
			// The iplike comparator puts the parameter name into the SQL text as a column name.
			if (comparatorParam.equals("iplike") && !IplikeRestriction.isValidAttribute(key)) {
				throw getException(Status.BAD_REQUEST, "The parameter name is not a valid column name for the 'iplike' comparator.");
			}
			for (final String paramValue : params.get(key)) { // NOSONAR
                        // NOSONAR the interface of MultivaluedMap.class declares List<String> as return value, 
                        // the actual implementation com.sun.jersey.core.util.MultivaluedMapImpl returns a String, so this is fine in some way ...
				if ("null".equalsIgnoreCase(paramValue)) {
					builder.isNull(key);
				} else if ("notnull".equalsIgnoreCase(paramValue)) {
					builder.isNotNull(key);
				} else {
					Object value;
					Class<?> type = Object.class;
                    try {
                        type = currentCriteria.getType(key);
                    } catch (final IntrospectionException e) {
                        LOG.debug("Unable to determine type for key {}", key);
                    }
                    if (type == null) {
                        type = Object.class;
                    }
                    LOG.debug("comparator = {}, key = {}, propertyType = {}", comparatorParam, key, type);

                    if (comparatorParam.equals("contains") || comparatorParam.equals("iplike") || comparatorParam.equals("ilike") || comparatorParam.equals("like")) {
						value = paramValue;
					} else {
				        LOG.debug("convertIfNecessary({}, {})", key, paramValue);
				        try {
                            value = wrapper.convertIfNecessary(paramValue, type);
                        } catch (final Throwable t) {
                            LOG.debug("failed to introspect (key = {}, value = {})", key, paramValue, t);
                            value = paramValue;
                        }
					}

					try {
	    				final Method m = builder.getClass().getMethod(comparatorParam, String.class, Object.class);
						m.invoke(builder, new Object[] { key, value });
					} catch (final Throwable t) {
    					LOG.warn("Unable to find method for comparator: {}, key: {}, value: {}", comparatorParam, key, value, t);
					}
				}
			}
		}
    }

	private static boolean isCurrentUserAdmin() {
		final Message message = PhaseInterceptorChain.getCurrentMessage();
		final SecurityContext securityContext = message == null ? null : message.get(SecurityContext.class);
		return securityContext != null && securityContext.isUserInRole(Authentication.ROLE_ADMIN);
	}

	protected static BeanWrapper getBeanWrapperForClass(final Class<?> criteriaClass) {
		final BeanWrapper wrapper = new BeanWrapperImpl(criteriaClass);
		wrapper.registerCustomEditor(XMLGregorianCalendar.class, new StringXmlCalendarPropertyEditor());
		wrapper.registerCustomEditor(java.util.Date.class, new ISO8601DateEditor());
		wrapper.registerCustomEditor(java.net.InetAddress.class, new InetAddressTypeEditor());
		wrapper.registerCustomEditor(OnmsSeverity.class, new OnmsSeverityEditor());
		wrapper.registerCustomEditor(PrimaryType.class, new PrimaryTypeEditor());
		return wrapper;
	}


    protected static String removeParameter(final MultivaluedMap<java.lang.String, java.lang.String> params, final String key) {
    	if (params.containsKey(key)) {
    		final String value = params.getFirst(key);
    		params.remove(key);
    		return value;
    	} else {
    		return null;
    	}
    }
    
    protected static String removeParameter(final MultivaluedMap<java.lang.String, java.lang.String> params, final String key, final String defaultValue) {
    	final String value = removeParameter(params, key);
    	if (value == null) {
    		return defaultValue;
    	} else {
    		return value;
    	}
    }
    
    /**
     * The node's interface named by an {@code {ipAddress}} path value, looked up in the order every v1
     * interface endpoint uses: the address is checked before anything is read, then the node is looked up,
     * then the interface with exactly that address and IPv6 scope ({@link org.opennms.web.api.InterfaceAddresses#findInterface}).
     *
     * @param ambiguousStatus the caller's status for a missing interface, used to answer an unscoped IPv6
     *     address that several of the node's interfaces share, with a message naming their scopes
     * @return the interface, or null when the node has no interface with that address; the caller answers
     *     that with its own status
     * @throws WebApplicationException 400 when the value is not a literal address or its IPv6 scope is not
     *     a numeric interface index, and 400 when no node matches {@code nodeCriteria}
     */
    protected static OnmsIpInterface findIpInterface(final NodeDao nodeDao, final String nodeCriteria, final String ipAddress, final Status ambiguousStatus) {
        final InetAddress address;
        try {
            address = InterfaceAddresses.parseLiteral(ipAddress);
        } catch (final IllegalArgumentException e) {
            throw getException(Status.BAD_REQUEST, e.getMessage());
        }
        final OnmsNode node = nodeDao.get(nodeCriteria);
        if (node == null) {
            throw getException(Status.BAD_REQUEST, "Node {} was not found.", nodeCriteria);
        }
        final OnmsIpInterface iface = InterfaceAddresses.findInterface(node, address);
        if (iface == null) {
            final String ambiguity = InterfaceAddresses.ambiguity(node, address, ipAddress, nodeCriteria);
            if (ambiguity != null) {
                throw getException(ambiguousStatus, ambiguity);
            }
        }
        return iface;
    }

    /**
     * <p>throwException</p>
     *
     * @param status a {@link javax.ws.rs.core.Response.Status} object.
     * @param msg a {@link java.lang.String} object.
     * @param <T> a T object.
     * @return a T object.
     */
    protected static <T> WebApplicationException getException(final Status status, String msg, String... params) throws WebApplicationException {
        if (params != null) msg = MessageFormatter.arrayFormat(msg, params).getMessage();
        LOG.error(msg);
        return new WebApplicationException(Response.status(status).type(MediaType.TEXT_PLAIN).entity(msg).build());
    }

    protected static <T> WebApplicationException getException(Status status, Throwable t) throws WebApplicationException {
        LOG.error(t.getMessage(), t);
        return new WebApplicationException(Response.status(status).type(MediaType.TEXT_PLAIN).entity(t.getMessage()).build());
    }


    protected static URI getRedirectUri(final UriInfo uriInfo, final Object... pathComponents) {
		return RedirectHelper.getRedirectUri(uriInfo, pathComponents);
    }

    /**
     * <p>setProperties</p>
     *
     * @param params a {@link org.opennms.web.rest.support.MultivaluedMapImpl} object.
     * @param req a {@link java.lang.Object} object.
     */
	protected static void setProperties(final MultivaluedMapImpl params, final Object req) {
        RestUtils.setBeanProperties(req, params);
    }

	protected Response getBadRequestResponse(String message) {
            return Response.status(Response.Status.BAD_REQUEST).entity(message).type(MediaType.TEXT_PLAIN).build();
	}

	    protected Integer getNumericValue(String number) {
	        try {
	            return Integer.valueOf(number);
	        } catch (NumberFormatException e) {
	            return null;
	        }
	    }

}
