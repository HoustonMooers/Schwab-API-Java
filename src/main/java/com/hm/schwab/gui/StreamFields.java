package com.hm.schwab.gui;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.clientinterface.streaming.requests.fields.ChartEquityFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.ChartFuturesFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.FieldSelectBase;
import com.hm.schwab.clientinterface.streaming.requests.fields.LevelOneEquitiesFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.LevelOneForexFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.LevelOneFuturesFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.LevelOneFuturesOptionsFieldSelector;
import com.hm.schwab.clientinterface.streaming.requests.fields.LevelOneOptionsFieldSelector;

/**
 * Streaming field metadata: numeric field id to readable name, default keys and fields per service.
 * Names for selector-backed services are derived from the library's {@code select*()} methods so they
 * stay in sync with the library.
 */
final class StreamFields {
	private static final Map<Service, Map<String, String>> NAMES = new EnumMap<>(Service.class);
	private static final Map<Service, String> DEFAULT_KEYS = new EnumMap<>(Service.class);
	private static final Map<Service, String> KEY_HINTS = new EnumMap<>(Service.class);

	static {
		NAMES.put(Service.LEVELONE_EQUITIES, fromSelector(LevelOneEquitiesFieldSelector.class));
		NAMES.put(Service.LEVELONE_OPTIONS, fromSelector(LevelOneOptionsFieldSelector.class));
		NAMES.put(Service.LEVELONE_FUTURES, fromSelector(LevelOneFuturesFieldSelector.class));
		NAMES.put(Service.LEVELONE_FUTURES_OPTIONS, fromSelector(LevelOneFuturesOptionsFieldSelector.class));
		NAMES.put(Service.LEVELONE_FOREX, fromSelector(LevelOneForexFieldSelector.class));
		NAMES.put(Service.CHART_EQUITY, fromSelector(ChartEquityFieldSelector.class));
		NAMES.put(Service.CHART_FUTURES, fromSelector(ChartFuturesFieldSelector.class));
		Map<String, String> book = Map.of("0", "Symbol", "1", "MarketSnapshotTime", "2", "BidSideLevels", "3", "AskSideLevels");
		NAMES.put(Service.NYSE_BOOK, new TreeMap<>(book));
		NAMES.put(Service.NASDAQ_BOOK, new TreeMap<>(book));
		NAMES.put(Service.OPTIONS_BOOK, new TreeMap<>(book));
		Map<String, String> screener = Map.of("0", "Symbol", "1", "Timestamp", "2", "SortField", "3", "Frequency", "4", "Items");
		NAMES.put(Service.SCREENER_EQUITY, new TreeMap<>(screener));
		NAMES.put(Service.SCREENER_OPTION, new TreeMap<>(screener));
		NAMES.put(Service.ACCT_ACTIVITY, new TreeMap<>(Map.of("0", "SubscriptionKey", "1", "Account", "2", "MessageType", "3", "MessageData")));

		DEFAULT_KEYS.put(Service.LEVELONE_EQUITIES, "AAPL,MSFT,SPY");
		DEFAULT_KEYS.put(Service.LEVELONE_FUTURES, "/ES");
		DEFAULT_KEYS.put(Service.LEVELONE_FOREX, "EUR/USD,USD/JPY");
		DEFAULT_KEYS.put(Service.NYSE_BOOK, "IBM");
		DEFAULT_KEYS.put(Service.NASDAQ_BOOK, "AAPL");
		DEFAULT_KEYS.put(Service.CHART_EQUITY, "AAPL");
		DEFAULT_KEYS.put(Service.CHART_FUTURES, "/ES");
		DEFAULT_KEYS.put(Service.SCREENER_EQUITY, "$SPX_VOLUME_1");
		DEFAULT_KEYS.put(Service.SCREENER_OPTION, "OPTION_ALL_VOLUME_0");
		DEFAULT_KEYS.put(Service.ACCT_ACTIVITY, "Account Activity");

		KEY_HINTS.put(Service.LEVELONE_EQUITIES, "Equity / ETF / index symbols, comma separated (AAPL,$SPX)");
		KEY_HINTS.put(Service.LEVELONE_OPTIONS, "OCC option symbols, e.g. 'AAPL  251219C00200000' (use Quotes \u2192 OCC builder or Option Chain \u2192 Stream)");
		KEY_HINTS.put(Service.LEVELONE_FUTURES, "Futures roots or contracts: /ES, /ESZ25");
		KEY_HINTS.put(Service.LEVELONE_FUTURES_OPTIONS, "Futures option symbols, e.g. ./OZCZ23C565");
		KEY_HINTS.put(Service.LEVELONE_FOREX, "Currency pairs: EUR/USD,USD/JPY");
		KEY_HINTS.put(Service.NYSE_BOOK, "NYSE-listed symbols (level two book)");
		KEY_HINTS.put(Service.NASDAQ_BOOK, "NASDAQ-listed symbols (level two book)");
		KEY_HINTS.put(Service.OPTIONS_BOOK, "OCC option symbols (level two book)");
		KEY_HINTS.put(Service.CHART_EQUITY, "Equity symbols; one-minute candles");
		KEY_HINTS.put(Service.CHART_FUTURES, "Futures symbols; one-minute candles");
		KEY_HINTS.put(Service.SCREENER_EQUITY, "(PREFIX)_(SORT)_(FREQ): $SPX/$COMPX/$DJI/NYSE/NASDAQ/OTCBB/EQUITY_ALL _ VOLUME/TRADES/PERCENT_CHANGE_UP/DOWN _ 0/1/5/10/30/60");
		KEY_HINTS.put(Service.SCREENER_OPTION, "(PREFIX)_(SORT)_(FREQ): OPTION_PUT/OPTION_CALL/OPTION_ALL _ VOLUME/TRADES/PERCENT_CHANGE_UP/DOWN _ 0/1/5/10/30/60");
		KEY_HINTS.put(Service.ACCT_ACTIVITY, "Any label; account activity for all linked accounts is streamed");
	}

	private StreamFields() {
	}

	static Map<String, String> names(Service service) {
		return NAMES.getOrDefault(service, Collections.emptyMap());
	}

	static String name(Service service, String fieldId) {
		return service == null ? null : names(service).get(fieldId);
	}

	/** Comma-separated list of every known field id for the service, in numeric order. */
	static String allFields(Service service) {
		return names(service).keySet().stream().sorted((a, b) -> Integer.compare(toInt(a), toInt(b))).collect(Collectors.joining(","));
	}

	static String defaultKeys(Service service) {
		return DEFAULT_KEYS.getOrDefault(service, "");
	}

	static String keyHint(Service service) {
		return KEY_HINTS.getOrDefault(service, "");
	}

	/** HTML tooltip listing field ids and names. */
	static String tooltip(Service service) {
		StringBuilder sb = new StringBuilder("<html><b>").append(service).append(" fields</b><br>");
		int i = 0;
		for (Map.Entry<String, String> e : sortedNames(service).entrySet()) {
			sb.append(e.getKey()).append(" = ").append(e.getValue()).append(++i % 4 == 0 ? "<br>" : " &nbsp; ");
		}
		return sb.append("</html>").toString();
	}

	static Map<String, String> sortedNames(Service service) {
		Map<String, String> sorted = new TreeMap<>((a, b) -> Integer.compare(toInt(a), toInt(b)));
		sorted.putAll(names(service));
		return sorted;
	}

	static int toInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return Integer.MAX_VALUE;
		}
	}

	private static Map<String, String> fromSelector(Class<? extends FieldSelectBase> type) {
		Map<String, String> names = new TreeMap<>();
		for (Method m : type.getMethods()) {
			if (!m.getName().startsWith("select") || m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())
					|| !FieldSelectBase.class.isAssignableFrom(m.getReturnType())) {
				continue;
			}
			try {
				FieldSelectBase selector = type.getDeclaredConstructor().newInstance();
				m.invoke(selector);
				if (selector.selectedfields.size() == 1) {
					names.putIfAbsent(selector.selectedfields.iterator().next(), m.getName().substring("select".length()));
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				//a selector we cannot introspect simply has no names
			}
		}
		return names;
	}
}
