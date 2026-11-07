package com.hm.schwab.util;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * Factory for the ObjectMapper used to parse Schwab responses. Schwab adds fields and enum values
 * without notice, so unknown properties are ignored and unknown enum values fall back to the
 * constant annotated with {@code @JsonEnumDefaultValue} (or null when an enum has none).
 */
public final class Mappers {
	private Mappers() { }

	public static ObjectMapper newMapper() {
		return JsonMapper.builder()
				.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
				.enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE)
				.enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
				.build();
	}
}
