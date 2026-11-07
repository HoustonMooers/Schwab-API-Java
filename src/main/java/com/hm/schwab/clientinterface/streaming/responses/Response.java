package com.hm.schwab.clientinterface.streaming.responses;

import java.util.Map;

public abstract class Response {
    public final Map<String, Object> dataMap;
	public long timestamp;

    public Response(Map<String, Object> dataMap, long timestamp) {
        this.dataMap = dataMap;
        this.timestamp = timestamp;
    }
    
    public boolean hasField(String field) {
        return dataMap.containsKey(field);
    }

    public Object getField(String field) {
        return dataMap.get(field);
    }

    // Streaming JSON numbers arrive as Integer/Long/Double by magnitude, so normalize before use
    protected static double toDouble(Object value) {
        return ((Number) value).doubleValue();
    }

    protected static long toLong(Object value) {
        return ((Number) value).longValue();
    }

    protected static int toInt(Object value) {
        return ((Number) value).intValue();
    }

    protected static Integer toNullableInt(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    // Single-character fields arrive as JSON strings; empty or missing values map to '\0'
    protected static char toChar(Object value) {
        if (value instanceof Character c) {
            return c;
        }
        if (value instanceof CharSequence s && s.length() > 0) {
            return s.charAt(0);
        }
        return '\0';
    }
}
