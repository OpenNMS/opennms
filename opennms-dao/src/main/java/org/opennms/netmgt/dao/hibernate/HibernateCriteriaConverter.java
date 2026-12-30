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
package org.opennms.netmgt.dao.hibernate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.FetchMode;
import org.hibernate.HibernateException;
import org.hibernate.LockMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.criterion.CriteriaQuery;
import org.hibernate.criterion.Criterion;
import org.hibernate.criterion.DetachedCriteria;
import org.hibernate.criterion.Junction;
import org.hibernate.criterion.Projections;
import org.hibernate.criterion.SimpleExpression;
import org.hibernate.criterion.Subqueries;
import org.hibernate.engine.spi.TypedValue;
import org.hibernate.metadata.ClassMetadata;
import org.hibernate.type.StandardBasicTypes;
import org.hibernate.type.Type;
import org.opennms.core.criteria.AbstractCriteriaVisitor;
import org.opennms.core.criteria.Alias;
import org.opennms.core.criteria.Criteria;
import org.opennms.core.criteria.Criteria.LockType;
import org.opennms.core.criteria.Fetch;
import org.opennms.core.criteria.Order;
import org.opennms.core.criteria.Order.OrderVisitor;
import org.opennms.core.criteria.restrictions.AllRestriction;
import org.opennms.core.criteria.restrictions.AnyRestriction;
import org.opennms.core.criteria.restrictions.BaseRestrictionVisitor;
import org.opennms.core.criteria.restrictions.BetweenRestriction;
import org.opennms.core.criteria.restrictions.EqPropertyRestriction;
import org.opennms.core.criteria.restrictions.EqRestriction;
import org.opennms.core.criteria.restrictions.GeRestriction;
import org.opennms.core.criteria.restrictions.GtRestriction;
import org.opennms.core.criteria.restrictions.IlikeRestriction;
import org.opennms.core.criteria.restrictions.InRestriction;
import org.opennms.core.criteria.restrictions.IplikePropertyRestriction;
import org.opennms.core.criteria.restrictions.IplikeRestriction;
import org.opennms.core.criteria.restrictions.LeRestriction;
import org.opennms.core.criteria.restrictions.LikeRestriction;
import org.opennms.core.criteria.restrictions.LtRestriction;
import org.opennms.core.criteria.restrictions.NeRestriction;
import org.opennms.core.criteria.restrictions.NotNullRestriction;
import org.opennms.core.criteria.restrictions.NotRestriction;
import org.opennms.core.criteria.restrictions.NullRestriction;
import org.opennms.core.criteria.restrictions.RegExpRestriction;
import org.opennms.core.criteria.restrictions.Restriction;
import org.opennms.core.criteria.restrictions.RestrictionVisitor;
import org.opennms.core.criteria.restrictions.SqlRestriction;
import org.opennms.netmgt.dao.api.CriteriaConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.base.Strings;

public class HibernateCriteriaConverter implements CriteriaConverter<DetachedCriteria> {
    public org.hibernate.Criteria convert(final Criteria criteria, final Session session) {
        final HibernateCriteriaVisitor visitor = new HibernateCriteriaVisitor(session.getSessionFactory());
        criteria.visit(visitor);

        return visitor.getCriteria(session);
    }

    @Override
    public DetachedCriteria convert(final Criteria criteria) {
        final HibernateCriteriaVisitor visitor = new HibernateCriteriaVisitor();
        criteria.visit(visitor);

        return visitor.getCriteria();
    }

    public org.hibernate.Criteria convertForCount(final Criteria criteria, final Session session) {
        final HibernateCriteriaVisitor visitor = new CountHibernateCriteriaVisitor(session.getSessionFactory());
        criteria.visit(visitor);

        return visitor.getCriteria(session);
    }

    @Override
    public DetachedCriteria convertForCount(final Criteria criteria) {
        final HibernateCriteriaVisitor visitor = new HibernateCriteriaVisitor() {
            @Override
            public void visitOrder(final Order order) {
                // skip order-by when converting for count
            }
        };
        criteria.visit(visitor);

        return visitor.getCriteria();
    }

    public static class CountHibernateCriteriaVisitor extends HibernateCriteriaVisitor {
        public CountHibernateCriteriaVisitor(final SessionFactory sessionFactory) {
            super(sessionFactory);
        }

        @Override
        public void visitOrder(final Order order) {
            // skip order-by when converting for count
        }
    }

    public static class HibernateCriteriaVisitor extends AbstractCriteriaVisitor {
        private static final Logger LOG = LoggerFactory.getLogger(HibernateCriteriaVisitor.class);

        private DetachedCriteria m_criteria;

        private Class<?> m_class;

        /** Null when the criteria is converted without a session; see isToMany(). */
        private final SessionFactory m_sessionFactory;

        private Set<org.hibernate.criterion.Order> m_orders = new LinkedHashSet<>();

        private Set<org.hibernate.criterion.Criterion> m_criterions = new LinkedHashSet<>();

        private Map<String, FetchMode> m_fetchModes = new LinkedHashMap<>();

        private boolean m_distinct = false;

        private Integer m_limit;

        private Integer m_offset;

        public HibernateCriteriaVisitor() {
            this(null);
        }

        public HibernateCriteriaVisitor(final SessionFactory sessionFactory) {
            m_sessionFactory = sessionFactory;
        }

        public org.hibernate.Criteria getCriteria(final Session session) {
            // In Hibernate 5, DetachedCriteria.getExecutableCriteria() requires SessionImplementor
            // If we have a Spring proxy, we need to unwrap it to get the actual SessionImplementor
            org.hibernate.engine.spi.SessionImplementor sessionImpl;
            if (session instanceof org.hibernate.engine.spi.SessionImplementor) {
                sessionImpl = (org.hibernate.engine.spi.SessionImplementor) session;
            } else {
                // Unwrap Spring proxy to get the actual SessionImplementor
                sessionImpl = session.unwrap(org.hibernate.engine.spi.SessionImplementor.class);
            }
            
            final org.hibernate.Criteria hibernateCriteria = getCriteria().getExecutableCriteria(sessionImpl);
            if (m_limit != null)
                hibernateCriteria.setMaxResults(m_limit);
            if (m_offset != null)
                hibernateCriteria.setFirstResult(m_offset);
            return hibernateCriteria;
        }

        public DetachedCriteria getCriteria() {
            if (m_criteria == null) {
                throw new IllegalStateException("Unable to determine Class<?> of this criteria!");
            }

            for (final Criterion criterion : m_criterions) {
                m_criteria.add(criterion);
            }

            /*
             * By implementing distinct() as a subquery, we lose the ability to sort the
             * results on any of the aliased columns. See bug NMS-7830 for more details.
             * Orders and fetch modes are therefore applied to the outer criteria below,
             * after the rewrite has replaced m_criteria. See bug NMS-20161.
             *
             * @see http://issues.opennms.org/browse/NMS-7830
             */
            if (m_distinct) {
                /*
                 * This technique is documented in the comments at:
                 * 
                 * @see http://floledermann.blogspot.com/2007/10/solving-hibernate-criterias-distinct.html?showComment=1262701416137#c529514229952853263
                 */
                m_criteria.setProjection(Projections.distinct(Projections.id()));

                final DetachedCriteria newCriteria = DetachedCriteria.forClass(m_class);
                newCriteria.add(Subqueries.propertyIn("id", m_criteria));

                m_criteria = newCriteria;
            }

            for (final Map.Entry<String, FetchMode> fetchMode : m_fetchModes.entrySet()) {
                if (m_distinct && FetchMode.JOIN.equals(fetchMode.getValue()) && isToMany(fetchMode.getKey())) {
                    // joining a to-many association yields one outer row per element, which
                    // would undo the distinct() rewrite above and make limit/offset count
                    // rows rather than entities
                    LOG.warn("Ignoring the eager fetch of '{}' on {}: a to-many association cannot be join-fetched by a distinct() criteria.",
                             fetchMode.getKey(), m_class.getName());
                    continue;
                }
                m_criteria.setFetchMode(fetchMode.getKey(), fetchMode.getValue());
            }

            for (final org.hibernate.criterion.Order order : m_orders) {
                m_criteria.addOrder(order);
            }

            return m_criteria;
        }

        /**
         * Whether an association path on the root entity is collection-valued.
         * Returns false when there is no session factory to ask, and for paths
         * Hibernate cannot resolve, since it ignores fetch modes for those anyway.
         */
        private boolean isToMany(final String path) {
            if (m_sessionFactory == null) {
                return false;
            }

            final ClassMetadata metadata = m_sessionFactory.getClassMetadata(m_class);
            if (metadata == null) {
                return false;
            }

            try {
                final Type type = metadata.getPropertyType(path);
                return type != null && type.isCollectionType();
            } catch (final HibernateException e) {
                LOG.debug("Unable to determine the type of '{}' on {}.", path, m_class.getName(), e);
                return false;
            }
        }

        /**
         * If {@code rootAlias} is null, then Hibernate will use a default
         * alias of {@code this}.
         */
        @Override
        public void visitClassAndRootAlias(final Class<?> clazz, final String rootAlias) {
            m_class = clazz;
            if (rootAlias == null) {
                m_criteria = DetachedCriteria.forClass(clazz);
            } else {
                m_criteria = DetachedCriteria.forClass(clazz, rootAlias);
            }
        }

        @Override
        public void visitOrder(final Order order) {
            final HibernateOrderVisitor visitor = new HibernateOrderVisitor();
            order.visit(visitor);
            // we hold onto these later because they need to be applied after
            // distinct projection
            m_orders.add(visitor.getOrder());
        }

        @Override
        public void visitAlias(final Alias alias) {
            int aliasType = 0;
            switch (alias.getType()) {
            case FULL_JOIN:
                aliasType = org.hibernate.Criteria.FULL_JOIN;
                break;
            case LEFT_JOIN:
                aliasType = org.hibernate.Criteria.LEFT_JOIN;
                break;
            case INNER_JOIN:
                aliasType = org.hibernate.Criteria.INNER_JOIN;
                break;
            default:
                aliasType = org.hibernate.Criteria.INNER_JOIN;
                break;
            }
            if (alias.hasJoinCondition()) { // an additional condition for the join
                final HibernateRestrictionVisitor visitor = new HibernateRestrictionVisitor();
                alias.getJoinCondition().visit(visitor);
                m_criteria.createAlias(alias.getAssociationPath(), alias.getAlias(), aliasType, visitor.getCriterions().get(0));
            } else { // no additional condition for the join
                m_criteria.createAlias(alias.getAssociationPath(), alias.getAlias(), aliasType);
            }
        }

        @Override
        public void visitFetch(final Fetch fetch) {
            // held rather than applied here, because the distinct rewrite in
            // getCriteria() replaces the criteria these would be set on
            switch (fetch.getFetchType()) {
            case DEFAULT:
                m_fetchModes.put(fetch.getAttribute(), FetchMode.DEFAULT);
                break;
            case EAGER:
                m_fetchModes.put(fetch.getAttribute(), FetchMode.JOIN);
                break;
            case LAZY:
                m_fetchModes.put(fetch.getAttribute(), FetchMode.SELECT);
                break;
            default:
                m_fetchModes.put(fetch.getAttribute(), FetchMode.DEFAULT);
                break;
            }
        }

        @Override
        public void visitLockType(final LockType lock) {
            if (lock == null) return;

            switch (lock) {
            case NONE:
                m_criteria.setLockMode(LockMode.NONE);
                break;
            case OPTIMISTIC:
                m_criteria.setLockMode(LockMode.OPTIMISTIC);
                break;
            case OPTIMISTIC_FORCE_INCREMENT:
                m_criteria.setLockMode(LockMode.OPTIMISTIC_FORCE_INCREMENT);
                break;
            case PESSIMISTIC_FORCE_INCREMENT:
                m_criteria.setLockMode(LockMode.PESSIMISTIC_FORCE_INCREMENT);
                break;
            case PESSIMISTIC_READ:
                m_criteria.setLockMode(LockMode.PESSIMISTIC_READ);
                break;
            case PESSIMISTIC_WRITE:
                m_criteria.setLockMode(LockMode.PESSIMISTIC_WRITE);
                break;
            case READ:
                m_criteria.setLockMode(LockMode.READ);
                break;
            case UPGRADE_NOWAIT:
                m_criteria.setLockMode(LockMode.UPGRADE_NOWAIT);
                break;
            case WRITE:
                m_criteria.setLockMode(LockMode.WRITE);
                break;
            }
        }

        @Override
        public void visitRestriction(final Restriction restriction) {
            final HibernateRestrictionVisitor visitor = new HibernateRestrictionVisitor();
            restriction.visit(visitor);
            m_criterions.addAll(visitor.getCriterions());
        }

        @Override
        public void visitDistinct(final boolean distinct) {
            m_distinct = distinct;
        }

        @Override
        public void visitLimit(final Integer limit) {
            m_limit = limit;
        }

        @Override
        public void visitOffset(final Integer offset) {
            m_offset = offset;
        }

    };

    public static final class HibernateOrderVisitor implements OrderVisitor {
        private String m_attribute;

        private boolean m_ascending = true;

        @Override
        public void visitAttribute(final String attribute) {
            m_attribute = attribute;
        }

        @Override
        public void visitAscending(final boolean ascending) {
            m_ascending = ascending;
        }

        public org.hibernate.criterion.Order getOrder() {
            if (m_ascending) {
                return org.hibernate.criterion.Order.asc(m_attribute);
            } else {
                return org.hibernate.criterion.Order.desc(m_attribute);
            }
        }
    }

    public static final class HibernateRestrictionVisitor extends BaseRestrictionVisitor implements RestrictionVisitor {

        static class RegExp extends SimpleExpression {
            public RegExp(final String propertyName, final Object value) {
                super(propertyName, value, "~");
            }
        }

        private static final org.hibernate.type.Type STRING_TYPE = StandardBasicTypes.STRING;

        /**
         * An iplike rule on a property of the root entity or of a joined alias, which Hibernate resolves to
         * its column. As for a root column, a rule with a native inet translation uses it, and the rest call
         * iplike().
         */
        static final class IplikeProperty implements Criterion {
            private static final long serialVersionUID = 1L;

            private final String m_property;
            private final String m_rule;
            private final boolean m_negated;

            IplikeProperty(final String property, final String rule, final boolean negated) {
                m_property = property;
                m_rule = rule;
                m_negated = negated;
            }

            private String nativePredicate(final String column) {
                return m_negated
                        ? org.opennms.core.utils.IplikeSqlTranslator.toNegatedSqlPredicate(m_rule, column)
                        : org.opennms.core.utils.IplikeSqlTranslator.toSqlPredicate(m_rule, column);
            }

            @Override
            public String toSqlString(final org.hibernate.Criteria criteria, final CriteriaQuery criteriaQuery) {
                final String column = criteriaQuery.findColumns(m_property, criteria)[0];
                final String nativePredicate = nativePredicate(column);
                if (nativePredicate != null) {
                    return nativePredicate;
                }
                return (m_negated ? "not " : "") + "iplike(" + column + ", ?)";
            }

            @Override
            public TypedValue[] getTypedValues(final org.hibernate.Criteria criteria, final CriteriaQuery criteriaQuery) {
                // Whether a rule translates does not depend on the column.
                return nativePredicate(m_property) != null
                        ? new TypedValue[0]
                        : new TypedValue[] { new TypedValue(STRING_TYPE, m_rule) };
            }

            @Override
            public String toString() {
                return (m_negated ? "not " : "") + "iplike(" + m_property + ", " + m_rule + ")";
            }
        }

        private List<Criterion> m_criterions = new ArrayList<>();

        public List<Criterion> getCriterions() {
            return m_criterions;
        }

        @Override
        public void visitNull(final NullRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.isNull(restriction.getAttribute()));
        }

        @Override
        public void visitNotNull(final NotNullRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.isNotNull(restriction.getAttribute()));
        }

        @Override
        public void visitEq(final EqRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.eq(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitEqProperty(final EqPropertyRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.eqProperty(restriction.getAttribute(), restriction.getValue().toString()));
        }

        @Override
        public void visitNe(final NeRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.ne(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitGt(final GtRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.gt(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitGe(final GeRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.ge(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitLt(final LtRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.lt(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitLe(final LeRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.le(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitAllComplete(final AllRestriction restriction) {
            final int restrictionSize = restriction.getRestrictions().size();
            final int criterionSize = m_criterions.size();
            if (criterionSize < restrictionSize) {
                throw new IllegalStateException("AllRestriction with " + restrictionSize + " entries encountered, but we only have " + criterionSize + " criterions!");
            }
            final List<Criterion> criterions = m_criterions.subList(criterionSize - restrictionSize, criterionSize);
            final Junction j = org.hibernate.criterion.Restrictions.conjunction();
            for (final Criterion crit : criterions) {
                j.add(crit);
            }
            criterions.clear();
            m_criterions.add(j);
        }

        @Override
        public void visitAnyComplete(final AnyRestriction restriction) {
            final int restrictionSize = restriction.getRestrictions().size();
            final int criterionSize = m_criterions.size();
            if (criterionSize < restrictionSize) {
                throw new IllegalStateException("AllRestriction with " + restrictionSize + " entries encountered, but we only have " + criterionSize + " criterions!");
            }
            final List<Criterion> criterions = m_criterions.subList(criterionSize - restrictionSize, criterionSize);
            final Junction j = org.hibernate.criterion.Restrictions.disjunction();
            for (final Criterion crit : criterions) {
                j.add(crit);
            }
            criterions.clear();
            m_criterions.add(j);
        }

        @Override
        public void visitLike(final LikeRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.like(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitIlike(final IlikeRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.ilike(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitIn(final InRestriction restriction) {
            if (restriction.getValues() == null || restriction.getValues().size() == 0) {
                m_criterions.add(org.hibernate.criterion.Restrictions.sqlRestriction("0"));
            } else {
                m_criterions.add(org.hibernate.criterion.Restrictions.in(restriction.getAttribute(), restriction.getValues()));
            }
        }

        @Override
        public void visitNotComplete(final NotRestriction restriction) {
            if (m_criterions.size() == 0) {
                throw new IllegalStateException("NotRestriction called, but no criterions exist to negate!");
            }
            final Criterion criterion = m_criterions.remove(m_criterions.size() - 1);
            if (restriction.getRestriction() instanceof IplikeRestriction) {
                final Criterion negated = negatedIplikeCriterion((IplikeRestriction) restriction.getRestriction());
                if (negated != null) {
                    m_criterions.add(negated);
                    return;
                }
            }
            if (restriction.getRestriction() instanceof IplikePropertyRestriction) {
                final IplikePropertyRestriction iplike = (IplikePropertyRestriction) restriction.getRestriction();
                m_criterions.add(new IplikeProperty(iplike.getAttribute(), iplike.getRule(), true));
                return;
            }
            m_criterions.add(org.hibernate.criterion.Restrictions.not(criterion));
        }

        @Override
        public void visitBetween(final BetweenRestriction restriction) {
            m_criterions.add(org.hibernate.criterion.Restrictions.between(restriction.getAttribute(), restriction.getBegin(), restriction.getEnd()));
        }

        @Override
        public void visitRegExp(final RegExpRestriction restriction) {
            m_criterions.add(new RegExp(restriction.getAttribute(), restriction.getValue()));
        }

        @Override
        public void visitSql(final SqlRestriction restriction) {
            if (restriction.getParameters() != null && restriction.getParameters().length > 0) {
                // Map our {@link Type} enum values to {@link org.hibernate.type.Type} equivalents 
                org.hibernate.type.Type[] types = Arrays.stream(restriction.getTypes()).map(t -> { 
                    switch(t) {
                    case FLOAT:
                        return StandardBasicTypes.FLOAT;
                    case INTEGER:
                        return StandardBasicTypes.INTEGER;
                    case LONG:
                        return StandardBasicTypes.LONG;
                    case STRING:
                        return StandardBasicTypes.STRING;
                    case TIMESTAMP:
                        return StandardBasicTypes.TIMESTAMP;
                    default: 
                        throw new UnsupportedOperationException("Unsupported type specified in SqlRestriction");
                    }
                }).collect(Collectors.toList()).toArray(new org.hibernate.type.Type[restriction.getTypes().length]);
                m_criterions.add(org.hibernate.criterion.Restrictions.sqlRestriction(restriction.getAttribute(), restriction.getParameters(), types));
            } else {
                m_criterions.add(org.hibernate.criterion.Restrictions.sqlRestriction(restriction.getAttribute()));
            }
        }

        @Override
        public void visitIplikeProperty(final IplikePropertyRestriction restriction) {
            m_criterions.add(new IplikeProperty(restriction.getAttribute(), restriction.getRule(), false));
        }

        private static String iplikeAttribute(final IplikeRestriction restriction) {
            final String attribute = restriction.getAttribute();
            return Strings.isNullOrEmpty(attribute) ? "ipAddr" : attribute;
        }

        /**
         * The negated native form evaluates opennms_safe_inet() once per row
         * instead of once per range comparison. Where it declines, NOT iplike()
         * is cheaper than negating the positive native predicate.
         */
        private static Criterion negatedIplikeCriterion(final IplikeRestriction restriction) {
            final String attribute = iplikeAttribute(restriction);
            if (!IplikeRestriction.isValidAttribute(attribute) || !(restriction.getValue() instanceof String)) {
                return null;
            }
            final String negated = org.opennms.core.utils.IplikeSqlTranslator
                    .toNegatedSqlPredicate((String) restriction.getValue(), "{alias}." + attribute);
            if (negated != null) {
                return org.hibernate.criterion.Restrictions.sqlRestriction(negated);
            }
            return org.hibernate.criterion.Restrictions.sqlRestriction(
                    String.format("not ipLike({alias}.%s, ?)", attribute), restriction.getValue(), STRING_TYPE);
        }

        @Override
        public void visitIplike(final IplikeRestriction restriction) {
            final String attribute = iplikeAttribute(restriction);
            // The attribute goes into the SQL text, thus reject all values that are not a plain column name.
            if (!IplikeRestriction.isValidAttribute(attribute)) {
                throw new IllegalArgumentException("Invalid attribute name for an iplike restriction");
            }
            if (restriction.getValue() instanceof String) {
                // translatable match expressions become native-inet range
                // predicates answered through an expression index
                final String nativePredicate = org.opennms.core.utils.IplikeSqlTranslator
                        .toSqlPredicate((String) restriction.getValue(), "{alias}." + attribute);
                if (nativePredicate != null) {
                    m_criterions.add(org.hibernate.criterion.Restrictions.sqlRestriction(nativePredicate));
                    return;
                }
            }
            final String sql = String.format("ipLike({alias}.%s, ?)", attribute);
            m_criterions.add(org.hibernate.criterion.Restrictions.sqlRestriction(sql, restriction.getValue(), STRING_TYPE));
        }
    }
}
