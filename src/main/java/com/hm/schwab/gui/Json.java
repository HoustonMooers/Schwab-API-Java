package com.hm.schwab.gui;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

/**
 * JSON helpers shared by the debugger.
 */
final class Json {
	/** Plain mapper used for parsing and pretty-printing raw HTTP bodies. */
	static final ObjectMapper RAW = new ObjectMapper();

	/**
	 * Mapper used to turn library model objects back into a JSON tree. It reads fields directly
	 * (rather than getters) so the tree shows exactly what the model holds after deserialization.
	 */
	static final ObjectMapper MODEL = new ObjectMapper();

	static {
		MODEL.setVisibility(PropertyAccessor.ALL, Visibility.NONE);
		MODEL.setVisibility(PropertyAccessor.FIELD, Visibility.ANY);
		MODEL.disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
		SimpleModule time = new SimpleModule("java-time-as-string");
		time.addSerializer(LocalDate.class, ToStringSerializer.instance);
		time.addSerializer(LocalDateTime.class, ToStringSerializer.instance);
		time.addSerializer(LocalTime.class, ToStringSerializer.instance);
		time.addSerializer(Instant.class, ToStringSerializer.instance);
		time.addSerializer(ZonedDateTime.class, ToStringSerializer.instance);
		time.addSerializer(OffsetDateTime.class, ToStringSerializer.instance);
		MODEL.registerModule(time);
	}

	private Json() { }

	/** Converts a model object to a JSON tree; never throws. */
	static JsonNode toTree(Object value) {
		if (value == null) {
			return JsonNodeFactory.instance.nullNode();
		}
		if (value instanceof JsonNode node) {
			return node;
		}
		try {
			return MODEL.valueToTree(value);
		} catch (RuntimeException e) {
			return JsonNodeFactory.instance.objectNode()
					.put("_conversionError", Errors.describe(e))
					.put("_toString", String.valueOf(value));
		}
	}

	/** Parses text as JSON, returning null if it is not JSON. */
	static JsonNode parse(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		String trimmed = text.trim();
		char first = trimmed.charAt(0);
		if (first != '{' && first != '[') {
			return null;
		}
		try {
			return RAW.readTree(trimmed);
		} catch (Exception e) {
			return null;
		}
	}

	static String pretty(JsonNode node) {
		try {
			return RAW.writerWithDefaultPrettyPrinter().writeValueAsString(node);
		} catch (Exception e) {
			return String.valueOf(node);
		}
	}

	/** Returns the number at a JSON pointer, or null if missing or not numeric. */
	static Double num(JsonNode node, String pointer) {
		if (node == null) {
			return null;
		}
		JsonNode n = node.at(pointer);
		return n.isNumber() ? n.doubleValue() : null;
	}

	/** Returns the text at a JSON pointer, or null if missing. */
	static String str(JsonNode node, String pointer) {
		if (node == null) {
			return null;
		}
		JsonNode n = node.at(pointer);
		return n.isMissingNode() || n.isNull() ? null : n.asText();
	}
}
