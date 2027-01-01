package com.jaycodesx.mortgage.pricing.terms;

import java.math.BigDecimal;

/**
 * The fields a terms version can carry beyond its core columns (ADR-0058).
 *
 * <p>This is the one place a new field is declared. Each entry says what the field is called in
 * the attributes document, what type it holds, which schema version introduced it, and what a
 * version written before that schema version is taken to mean. Adding a field is a new entry
 * here and a bump of {@link #CURRENT_SCHEMA_VERSION}; no table changes and no rewrite of old
 * rows.
 */
public enum TermsAttribute {

    /**
     * Highest debt-to-income the product accepts, as a percent. Versions written before schema
     * version 2 did not have this field and are read as having no limit.
     */
    MAX_DEBT_TO_INCOME("maxDebtToIncome", Type.DECIMAL, 2, null,
            "No limit. Versions written before schema version 2 place no cap on debt-to-income.");

    /** The schema version new terms versions are written with. */
    public static final int CURRENT_SCHEMA_VERSION = 2;

    /** Schema version 1 is the core columns alone. */
    public static final int CORE_SCHEMA_VERSION = 1;

    public enum Type { DECIMAL, INTEGER, BOOLEAN, TEXT }

    private final String key;
    private final Type type;
    private final int sinceSchemaVersion;
    private final Object defaultValue;
    private final String defaultMeaning;

    TermsAttribute(String key, Type type, int sinceSchemaVersion, Object defaultValue, String defaultMeaning) {
        this.key = key;
        this.type = type;
        this.sinceSchemaVersion = sinceSchemaVersion;
        this.defaultValue = defaultValue;
        this.defaultMeaning = defaultMeaning;
    }

    public String key() { return key; }
    public Type type() { return type; }
    public int sinceSchemaVersion() { return sinceSchemaVersion; }
    /** What a version that predates this field, or leaves it out, is read as. Null means "not set". */
    public Object defaultValue() { return defaultValue; }
    public String defaultMeaning() { return defaultMeaning; }

    public boolean existsIn(int schemaVersion) {
        return schemaVersion >= sinceSchemaVersion;
    }

    public static TermsAttribute forKey(String key) {
        for (TermsAttribute attribute : values()) {
            if (attribute.key.equals(key)) {
                return attribute;
            }
        }
        return null;
    }

    /** Checks one value against this field's type and range. Returns a problem, or null if it is fine. */
    public String problemWith(Object value) {
        if (value == null) {
            return null;
        }
        boolean typeOk = switch (type) {
            case DECIMAL -> value instanceof Number;
            case INTEGER -> value instanceof Integer || value instanceof Long;
            case BOOLEAN -> value instanceof Boolean;
            case TEXT -> value instanceof String;
        };
        if (!typeOk) {
            return key + " must be a " + type.name().toLowerCase() + " value";
        }
        if (this == MAX_DEBT_TO_INCOME) {
            BigDecimal percent = new BigDecimal(value.toString());
            if (percent.signum() <= 0 || percent.compareTo(new BigDecimal("100")) > 0) {
                return key + " must be a percent greater than 0 and at most 100";
            }
        }
        return null;
    }
}
