package com.hm.schwab.gui;

import java.text.DecimalFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Formatting and parsing helpers. Times are displayed in US/Eastern, the exchange time zone.
 */
final class Formats {
	static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
	static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
	static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
	static final DateTimeFormatter TIME_MS = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

	private static final ThreadLocal<DecimalFormat> PRICE2 = ThreadLocal.withInitial(() -> new DecimalFormat("#,##0.00"));
	private static final ThreadLocal<DecimalFormat> PRICE4 = ThreadLocal.withInitial(() -> new DecimalFormat("#,##0.00##"));
	private static final ThreadLocal<DecimalFormat> GREEK = ThreadLocal.withInitial(() -> new DecimalFormat("0.0000"));
	private static final ThreadLocal<DecimalFormat> INTEGER = ThreadLocal.withInitial(() -> new DecimalFormat("#,##0"));
	private static final ThreadLocal<DecimalFormat> COMPACT = ThreadLocal.withInitial(() -> new DecimalFormat("0.##"));

	private Formats() { }

	static String price(double v) {
		if (Double.isNaN(v)) {
			return "";
		}
		return Math.abs(v) >= 1 || v == 0 ? PRICE2.get().format(v) : PRICE4.get().format(v);
	}

	static String greek(double v) {
		return Double.isNaN(v) ? "" : GREEK.get().format(v);
	}

	static String integer(double v) {
		return Double.isNaN(v) ? "" : INTEGER.get().format(v);
	}

	static String signed(double v) {
		if (Double.isNaN(v)) {
			return "";
		}
		return (v > 0 ? "+" : "") + price(v);
	}

	static String percent(double v) {
		if (Double.isNaN(v)) {
			return "";
		}
		return (v > 0 ? "+" : "") + PRICE2.get().format(v) + "%";
	}

	/** Large numbers abbreviated: 1.2K, 3.4M, 5.6B. */
	static String compact(double v) {
		double a = Math.abs(v);
		if (a >= 1e12) return COMPACT.get().format(v / 1e12) + "T";
		if (a >= 1e9) return COMPACT.get().format(v / 1e9) + "B";
		if (a >= 1e6) return COMPACT.get().format(v / 1e6) + "M";
		if (a >= 1e3) return COMPACT.get().format(v / 1e3) + "K";
		return COMPACT.get().format(v);
	}

	static String bytes(long n) {
		if (n < 1024) return n + " B";
		if (n < 1024 * 1024) return COMPACT.get().format(n / 1024.0) + " KB";
		return COMPACT.get().format(n / (1024.0 * 1024.0)) + " MB";
	}

	static String epochDateTime(long epochMs) {
		if (epochMs <= 0) {
			return "";
		}
		return DATE_TIME.format(Instant.ofEpochMilli(epochMs).atZone(MARKET_ZONE));
	}

	static String epochDate(long epochMs) {
		if (epochMs <= 0) {
			return "";
		}
		return DATE.format(Instant.ofEpochMilli(epochMs).atZone(MARKET_ZONE));
	}

	static String localTime(long epochMs) {
		return TIME_MS.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()));
	}

	/** Parses "yyyy-MM-dd"; blank yields null. */
	static LocalDate parseDate(String text, String fieldName) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(text.trim(), DATE);
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException(fieldName + " must be yyyy-MM-dd (got \"" + text.trim() + "\")");
		}
	}

	/** Parses "yyyy-MM-dd" or "yyyy-MM-dd HH:mm"; blank yields null. */
	static LocalDateTime parseDateTime(String text, String fieldName, LocalTime defaultTime) {
		if (text == null || text.isBlank()) {
			return null;
		}
		String t = text.trim();
		try {
			if (t.length() > 10) {
				return LocalDateTime.parse(t.replace(' ', 'T'));
			}
			return LocalDate.parse(t, DATE).atTime(defaultTime);
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException(fieldName + " must be yyyy-MM-dd or yyyy-MM-dd HH:mm (got \"" + t + "\")");
		}
	}

	static Integer parseInt(String text, String fieldName) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			return Integer.valueOf(text.trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(fieldName + " must be a whole number (got \"" + text.trim() + "\")");
		}
	}

	static Double parseDouble(String text, String fieldName) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			return Double.valueOf(text.trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(fieldName + " must be a number (got \"" + text.trim() + "\")");
		}
	}

	static String maskAccount(String accountNumber) {
		if (accountNumber == null || accountNumber.length() <= 4) {
			return accountNumber;
		}
		return "\u2022\u2022\u2022\u2022" + accountNumber.substring(accountNumber.length() - 4);
	}
}
