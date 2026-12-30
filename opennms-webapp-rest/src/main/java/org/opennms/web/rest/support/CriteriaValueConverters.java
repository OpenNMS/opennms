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

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;


/**
 * This class is used to override {@link #toString()} on several
 * string conversion functions so that they are identifiable inside
 * a debugger. Otherwise, you will just see the object hash identifier
 * for the {@link Function}.
 */
public abstract class CriteriaValueConverters {

    public static final Function<String,Boolean> BOOLEAN_CONVERTER = new Function<String,Boolean>() {
        @Override
        public Boolean apply(final String t) {
            return Boolean.parseBoolean(t);
        }

        @Override
        public String toString() {
            return "BOOLEAN_CONVERTER";
        }
    };

    public static final Function<String,Date> DATE_CONVERTER = new Function<String,Date>() {
        @Override
        public Date apply(String t) {
            try {
                return CriteriaBehaviors.parseDate(t);
            } catch (final IllegalArgumentException | UnsupportedOperationException e) {
                throw new InvalidFilterValueException("a timestamp such as 2001-01-01T00:00:00.000-0400, or the milliseconds since the epoch", e);
            }
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "DATE_CONVERTER";
        }
    };

    public static final Function<String,Character> CHARACTER_CONVERTER = new Function<String,Character>() {
        @Override
        public Character apply(final String t) {
            return t.charAt(0);
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "CHARACTER_CONVERTER";
        }
    };

    public static final Function<String,Float> FLOAT_CONVERTER = new Function<String,Float>() {
        @Override
        public Float apply(String t) {
            try {
                return Float.parseFloat(t);
            } catch (final NumberFormatException e) {
                throw new InvalidFilterValueException("a number", e);
            }
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "FLOAT_CONVERTER";
        }
    };

    public static final Function<String,Integer> INT_CONVERTER = new Function<String,Integer>() {
        @Override
        public Integer apply(String t) {
            try {
                return Integer.parseInt(t);
            } catch (final NumberFormatException e) {
                throw new InvalidFilterValueException("a whole number from " + Integer.MIN_VALUE + " to " + Integer.MAX_VALUE, e);
            }
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "INT_CONVERTER";
        }
    };

    public static final Function<String,Long> LONG_CONVERTER = new Function<String,Long>() {
        @Override
        public Long apply(String t) {
            try {
                return Long.parseLong(t);
            } catch (final NumberFormatException e) {
                throw new InvalidFilterValueException("a whole number from " + Long.MIN_VALUE + " to " + Long.MAX_VALUE, e);
            }
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "LONG_CONVERTER";
        }
    };

    public static final Function<String,String> STRING_CONVERTER = new Function<String,String>() {
        @Override
        public String apply(final String t) {
            return t;
        }

        /**
         * Override {@link #toString()} on this functional interface
         * to make it identifiable inside a debugger.
         */
        @Override
        public String toString() {
            return "STRING_CONVERTER";
        }
    };

    /**
     * For an enum property that is stored as a code, such as {@code A} for an active node. The value stays the
     * code, which the property's Hibernate type takes.
     */
    public static Function<String,String> codeConverter(final Enum<?>[] values) {
        final Map<String,String> names = new LinkedHashMap<>();
        for (final Enum<?> value : values) {
            names.put(value.toString(), value.name());
        }
        return t -> {
            if (!names.containsKey(t)) {
                throw new InvalidFilterValueException("one of the codes " + names.entrySet().stream()
                        .map(e -> "'" + e.getKey() + "' (" + e.getValue() + ")")
                        .collect(Collectors.joining(", ")), null);
            }
            return t;
        };
    }

    /** For an enum property that is filtered by the names of its constants. */
    public static <E extends Enum<E>> Function<String,E> nameConverter(final Class<E> type) {
        return t -> {
            try {
                return Enum.valueOf(type, t);
            } catch (final IllegalArgumentException e) {
                throw new InvalidFilterValueException("one of " + Arrays.stream(type.getEnumConstants())
                        .map(Enum::name)
                        .collect(Collectors.joining(", ")), e);
            }
        };
    }
}
