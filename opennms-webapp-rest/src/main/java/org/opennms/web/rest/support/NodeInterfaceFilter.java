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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.cxf.jaxrs.ext.search.ConditionType;
import org.opennms.core.criteria.Criteria;
import org.opennms.core.criteria.CriteriaBuilder;
import org.opennms.core.criteria.restrictions.AllRestriction;
import org.opennms.core.criteria.restrictions.AnyRestriction;
import org.opennms.core.criteria.restrictions.Restriction;
import org.opennms.core.criteria.restrictions.Restrictions;
import org.opennms.core.criteria.restrictions.SqlRestriction;
import org.opennms.core.criteria.restrictions.SqlRestriction.Type;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.core.utils.IplikeSqlTranslator;

/**
 * FIQL filters on a node, or on an SNMP interface, by its IP interfaces. Each term is a subquery on the
 * {@code ipinterface} table and never a join, so a node or SNMP interface is listed and counted once, however
 * many of its IP interfaces match, and can still be sorted by a joined property.
 * <ul>
 * <li>Terms combined with AND apply to the same interface, once {@link #combineTerms} has run:
 * {@code ipInterface.ipAddress==10.0.0.1;ipInterface.ipHostName==router} needs one interface with both.</li>
 * <li>{@code !=} excludes a node or SNMP interface that has any IP interface with the value, whatever the other
 * terms are.</li>
 * <li>With a null value, {@code ==} needs an interface with no value, and {@code !=} one with a value.</li>
 * </ul>
 */
public final class NodeInterfaceFilter {

    private NodeInterfaceFilter() {
    }

    /** The behaviors of the {@code ipInterface} properties, by query property, for a query on nodes. */
    public static Map<String,CriteriaBehavior<?>> behaviors() {
        return behaviors(Root.NODE);
    }

    /** As {@link #behaviors()}, for a query on SNMP interfaces. */
    public static Map<String,CriteriaBehavior<?>> snmpInterfaceBehaviors() {
        return behaviors(Root.SNMP_INTERFACE);
    }

    private static Map<String,CriteriaBehavior<?>> behaviors(final Root root) {
        final Map<String,CriteriaBehavior<?>> map = new HashMap<>();
        for (final CriteriaBehavior<?> behavior : List.of(
                new AddressTerm(root, "ipAddress", "ipaddr"),
                new AddressTerm(root, "netMask", "netmask"),
                new ValueTerm(root, "id", "id", Type.INTEGER, CriteriaValueConverters.INT_CONVERTER),
                new ValueTerm(root, "ipLastCapsdPoll", "iplastcapsdpoll", Type.TIMESTAMP, CriteriaValueConverters.DATE_CONVERTER),
                new ValueTerm(root, "snmpPrimary", "issnmpprimary", Type.STRING, CriteriaValueConverters.CHARACTER_CONVERTER.andThen(String::valueOf)),
                new ValueTerm(root, "ipHostName", "iphostname", Type.STRING, Function.identity()),
                new ValueTerm(root, "isManaged", "ismanaged", Type.STRING, Function.identity()))) {
            map.put(behavior.getPropertyName(), behavior);
        }
        return map;
    }

    /**
     * The behavior of the {@code iplike} property: a filter over the addresses of all of a node's
     * interfaces. It takes what {@code ipInterface.ipAddress} does, but {@link #combineTerms} leaves it alone.
     */
    public static CriteriaBehavior<?> iplikeBehavior() {
        final CriteriaBehavior<String> behavior = new CriteriaBehavior<>(null, Function.identity(), (b, v, c, w) -> {
            if (v == null) {
                return;
            }
            if (c != ConditionType.EQUALS && c != ConditionType.NOT_EQUALS) {
                throw IpAddressFilterCriteriaBehavior.badRequest("The 'iplike' filter takes only == and !=.");
            }
            final Condition condition = addressCondition("iplike", "ipaddr", (String) v, c, w);
            b.sql(Root.NODE.sql(condition, c == ConditionType.NOT_EQUALS), condition.parameters, condition.types);
        });
        behavior.setSkipPropertyByDefault(true);
        return behavior;
    }

    /** Makes the interface terms that a search combines with AND apply to the same interface. */
    public static void combineTerms(final Criteria criteria) {
        final List<Restriction> combined = combineAll(criteria.getRestrictions());
        // One AND, and not each on its own: a Criteria keeps its restrictions in a set, and SQL ones that
        // differ only in their parameters are equal.
        criteria.setRestrictions(combined.size() > 1 ? List.of(Restrictions.all(combined)) : combined);
    }

    private static List<Restriction> combineAll(final Collection<? extends Restriction> restrictions) {
        final List<Restriction> others = new ArrayList<>();
        final List<InterfaceRestriction> terms = new ArrayList<>();
        addAll(restrictions, others, terms);
        if (!terms.isEmpty()) {
            others.add(InterfaceRestriction.join(terms, " and "));
        }
        return others;
    }

    private static void addAll(final Collection<? extends Restriction> restrictions, final List<Restriction> others, final List<InterfaceRestriction> terms) {
        for (final Restriction restriction : restrictions) {
            if (restriction instanceof AllRestriction all) {
                addAll(all.getRestrictions(), others, terms);
            } else if (restriction instanceof AnyRestriction any) {
                add(combineAny(any), others, terms);
            } else {
                add(restriction, others, terms);
            }
        }
    }

    private static void add(final Restriction restriction, final List<Restriction> others, final List<InterfaceRestriction> terms) {
        if (restriction instanceof InterfaceRestriction term) {
            terms.add(term);
        } else {
            others.add(restriction);
        }
    }

    /** An OR of nothing but interface terms is itself one: some interface matches the first, or the second. */
    private static Restriction combineAny(final AnyRestriction any) {
        final List<Restriction> branches = new ArrayList<>();
        for (final Restriction branch : any.getRestrictions()) {
            final List<Restriction> combined = combineAll(List.of(branch));
            branches.add(combined.size() == 1 ? combined.get(0) : Restrictions.all(combined));
        }
        if (!branches.isEmpty() && branches.stream().allMatch(InterfaceRestriction.class::isInstance)) {
            return InterfaceRestriction.join(branches.stream().map(InterfaceRestriction.class::cast).collect(Collectors.toList()), " or ");
        }
        return Restrictions.any(branches.toArray(new Restriction[0]));
    }

    private static Condition addressCondition(final String property, final String column, final String value, final ConditionType c, final boolean wildcard) {
        if (c != ConditionType.EQUALS && c != ConditionType.NOT_EQUALS) {
            return new Condition(column + " " + operator(c) + " ?",
                    InetAddressUtils.str(IpAddressFilterCriteriaBehavior.orderedLiteral(property, value, wildcard)), Type.STRING);
        }
        IpAddressFilterCriteriaBehavior.checkCanMatch(property, value, wildcard);
        final String rule = IpAddressFilterCriteriaBehavior.iplikeRule(value, wildcard);
        if (IpAddressFilterCriteriaBehavior.isExactLiteral(value, wildcard)) {
            return new Condition(column + " = ?", rule, Type.STRING);
        }
        // Translatable rules become native inet range predicates, which can use an index
        final String nativePredicate = IplikeSqlTranslator.toSqlPredicate(rule, column);
        return nativePredicate != null
                ? new Condition(nativePredicate)
                : new Condition("iplike(" + column + ", ?)", rule, Type.STRING);
    }

    private static String operator(final ConditionType c) {
        switch (c) {
        case EQUALS:
        case NOT_EQUALS:
            // The subquery finds the value, and NOT_EQUALS excludes the rows it finds
            return "=";
        case LESS_THAN:
            return "<";
        case LESS_OR_EQUALS:
            return "<=";
        case GREATER_THAN:
            return ">";
        case GREATER_OR_EQUALS:
            return ">=";
        default:
            throw new IllegalArgumentException("Illegal condition type for an interface filter: " + c);
        }
    }

    /** A condition on one row of {@code ipinterface}. */
    private static final class Condition {
        private final String sql;
        private final Object[] parameters;
        private final Type[] types;

        private Condition(final String sql, final Object[] parameters, final Type[] types) {
            this.sql = sql;
            this.parameters = parameters;
            this.types = types;
        }

        Condition(final String sql) {
            this(sql, new Object[0], new Type[0]);
        }

        Condition(final String sql, final Object parameter, final Type type) {
            this(sql, new Object[] { parameter }, new Type[] { type });
        }

        static Condition join(final List<Condition> conditions, final String operator) {
            return conditions.size() == 1 ? conditions.get(0) : new Condition(
                    conditions.stream().map(condition -> condition.sql).collect(Collectors.joining(operator, "(", ")")),
                    conditions.stream().flatMap(condition -> Arrays.stream(condition.parameters)).toArray(),
                    conditions.stream().flatMap(condition -> Arrays.stream(condition.types)).toArray(Type[]::new));
        }
    }

    /** The entity a query lists, by its own column and the {@code ipinterface} column that refers to it. */
    private enum Root {
        NODE("nodeid", "nodeid", ""),
        // An IP interface can have no SNMP interface, and a null in the subquery makes "not in" find nothing
        SNMP_INTERFACE("id", "snmpinterfaceid", " and snmpinterfaceid is not null");

        private final String m_column;
        private final String m_interfaceColumn;
        private final String m_notNull;

        Root(final String column, final String interfaceColumn, final String notNull) {
            m_column = column;
            m_interfaceColumn = interfaceColumn;
            m_notNull = notNull;
        }

        String sql(final Condition condition, final boolean exclude) {
            return "{alias}." + m_column + (exclude ? " not in" : " in")
                    + " (select " + m_interfaceColumn + " from ipinterface where " + condition.sql + m_notNull + ")";
        }
    }

    /** Rows of the root with an interface that meets a condition. It works as it is; {@link #combineTerms} combines several. */
    private static final class InterfaceRestriction extends SqlRestriction {
        private final Root m_root;
        private final Condition m_condition;

        InterfaceRestriction(final Root root, final Condition condition) {
            super(root.sql(condition, false), condition.parameters, condition.types);
            m_root = root;
            m_condition = condition;
        }

        /** The terms of one query, which all have the same root. */
        static InterfaceRestriction join(final List<InterfaceRestriction> terms, final String operator) {
            return new InterfaceRestriction(terms.get(0).m_root,
                    Condition.join(terms.stream().map(term -> term.m_condition).collect(Collectors.toList()), operator));
        }
    }

    private abstract static class InterfaceTerm<T> extends CriteriaBehavior<T> {
        private final Root m_root;
        private final String m_column;

        InterfaceTerm(final Root root, final String property, final String column, final Function<String,T> converter) {
            super(Aliases.ipInterface.prop(property), converter);
            m_root = root;
            m_column = column;
            setSkipPropertyByDefault(true);
        }

        abstract Condition condition(String column, Object value, ConditionType c, boolean wildcard);

        @Override
        public void beforeVisit(final CriteriaBuilder b, final Object v, final ConditionType c, final boolean w) {
            if (v == null) {
                b.and(new InterfaceRestriction(m_root, new Condition(m_column + (c == ConditionType.NOT_EQUALS ? " is not null" : " is null"))));
                return;
            }
            final Condition condition = condition(m_column, v, c, w);
            if (c == ConditionType.NOT_EQUALS) {
                b.sql(m_root.sql(condition, true), condition.parameters, condition.types);
            } else {
                b.and(new InterfaceRestriction(m_root, condition));
            }
        }
    }

    private static final class AddressTerm extends InterfaceTerm<String> {
        AddressTerm(final Root root, final String property, final String column) {
            super(root, property, column, Function.identity());
        }

        @Override
        Condition condition(final String column, final Object value, final ConditionType c, final boolean wildcard) {
            return addressCondition(getPropertyName(), column, (String) value, c, wildcard);
        }
    }

    private static final class ValueTerm extends InterfaceTerm<Object> {
        private final Type m_type;

        ValueTerm(final Root root, final String property, final String column, final Type type, final Function<String,?> converter) {
            super(root, property, column, converter::apply);
            m_type = type;
        }

        @Override
        Condition condition(final String column, final Object value, final ConditionType c, final boolean wildcard) {
            final String operator = wildcard && (c == ConditionType.EQUALS || c == ConditionType.NOT_EQUALS) ? "like" : operator(c);
            return new Condition(column + " " + operator + " ?", value, m_type);
        }
    }
}
