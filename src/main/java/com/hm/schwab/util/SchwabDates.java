package com.hm.schwab.util;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQueries;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

/**
 * Parses the timestamp formats Schwab uses (e.g. {@code 2024-03-28T19:53:43+0000},
 * {@code 2024-03-28T19:53:43.123Z}, {@code 2024-03-28}) without requiring the jackson-datatype-jsr310 module.
 */
public final class SchwabDates {
	private static final DateTimeFormatter FORMAT = new DateTimeFormatterBuilder()
			.append(DateTimeFormatter.ISO_LOCAL_DATE)
			.optionalStart()
				.appendLiteral('T')
				.append(DateTimeFormatter.ISO_LOCAL_TIME)
				.optionalStart().appendOffset("+HH:MM", "Z").optionalEnd()
				.optionalStart().appendOffset("+HHMM", "Z").optionalEnd()
			.optionalEnd()
			.toFormatter();

	private SchwabDates() { }

	/** Timestamps with an offset are converted to the system default zone, matching {@link TimeUtils}. */
	public static LocalDateTime parseLocalDateTime(String text) {
		TemporalAccessor parsed = FORMAT.parse(text.trim());
		LocalDate date = parsed.query(TemporalQueries.localDate());
		LocalTime time = parsed.query(TemporalQueries.localTime());
		if (time == null) {
			return date.atStartOfDay();
		}
		ZoneOffset offset = parsed.query(TemporalQueries.offset());
		LocalDateTime ldt = LocalDateTime.of(date, time);
		return offset == null ? ldt : ldt.atOffset(offset).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
	}

	/** Parses an order timestamp without losing its offset during a local clock change. */
	public static Instant parseInstant(String text, ZoneId fallbackZone) {
		TemporalAccessor parsed = FORMAT.parse(text.trim());
		LocalDate date = LocalDate.from(parsed);
		LocalTime time = parsed.query(TemporalQueries.localTime());
		ZoneOffset offset = parsed.query(TemporalQueries.offset());
		return date.atTime(time == null ? LocalTime.MIDNIGHT : time)
				.atZone(offset == null ? fallbackZone : offset).toInstant();
	}

	/**
	 * Schwab sends calendar dates as midnight Eastern expressed in UTC (e.g. {@code 2024-04-19T04:00:00+0000}),
	 * so the date as written is the intended one; converting the instant could shift it a day.
	 */
	public static LocalDate parseLocalDate(String text) {
		return FORMAT.parse(text.trim()).query(TemporalQueries.localDate());
	}

	public static class LocalDateTimeDeserializer extends StdDeserializer<LocalDateTime> {
		private static final long serialVersionUID = 1L;

		public LocalDateTimeDeserializer() {
			super(LocalDateTime.class);
		}

		@Override
		public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
			if (p.currentToken() == JsonToken.VALUE_NUMBER_INT) {
				return LocalDateTime.ofInstant(Instant.ofEpochMilli(p.getLongValue()), ZoneId.systemDefault());
			}
			String text = p.getValueAsString();
			if (text == null || text.isBlank()) {
				return null;
			}
			try {
				return parseLocalDateTime(text);
			} catch (RuntimeException e) {
				return (LocalDateTime) ctxt.handleWeirdStringValue(LocalDateTime.class, text, e.getMessage());
			}
		}
	}

	public static class LocalDateDeserializer extends StdDeserializer<LocalDate> {
		private static final long serialVersionUID = 1L;

		public LocalDateDeserializer() {
			super(LocalDate.class);
		}

		@Override
		public LocalDate deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
			if (p.currentToken() == JsonToken.VALUE_NUMBER_INT) {
				return LocalDate.ofInstant(Instant.ofEpochMilli(p.getLongValue()), ZoneId.systemDefault());
			}
			String text = p.getValueAsString();
			if (text == null || text.isBlank()) {
				return null;
			}
			try {
				return parseLocalDate(text);
			} catch (RuntimeException e) {
				return (LocalDate) ctxt.handleWeirdStringValue(LocalDate.class, text, e.getMessage());
			}
		}
	}
}
