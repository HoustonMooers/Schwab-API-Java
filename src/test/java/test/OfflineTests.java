package test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hm.schwab.clientinterface.Connection;
import com.hm.schwab.clientinterface.SchwabAPI;
import com.hm.schwab.clientinterface.streaming.responses.AccountActivityResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneEquitiesResponse;
import com.hm.schwab.clientinterface.streaming.responses.ScreenerResponse;
import com.hm.schwab.clientinterface.streaming.responses.level2.LevelTwoResponse;
import com.hm.schwab.datastructs.query.account.OrderByID;
import com.hm.schwab.datastructs.query.account.TransactionByID;
import com.hm.schwab.datastructs.query.marketdata.FrequencyType;
import com.hm.schwab.datastructs.query.marketdata.HistoricalDataQuery;
import com.hm.schwab.datastructs.query.marketdata.OptionsChainQuery;
import com.hm.schwab.datastructs.query.marketdata.PeriodType;
import com.hm.schwab.datastructs.query.marketdata.QuoteQuery;
import com.hm.schwab.datastructs.schwab.Enums.OrderType;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.datastructs.schwab.OrderRequest;
import com.hm.schwab.datastructs.schwab.QuoteResponse;
import com.hm.schwab.datastructs.schwab.Transaction;
import com.hm.schwab.util.Mappers;

/** Regression tests that need no Schwab credentials or network access. */
public class OfflineTests {
	private static final ObjectMapper MAPPER = Mappers.newMapper();

	@Test
	public void levelOneCharFieldsAcceptStrings() {
		Map<String, Object> data = new HashMap<>();
		data.put("key", "AAPL");
		data.put("6", "Q");
		LevelOneEquitiesResponse response = new LevelOneEquitiesResponse(data, 0);
		assertEquals('Q', response.getAskID());

		data.put("6", "");
		assertEquals('\0', new LevelOneEquitiesResponse(data, 0).getAskID());
	}

	@Test
	public void transactionParsesSchwabDatesUnknownFieldsAndLongIds() throws Exception {
		String json = "{\"activityId\":95512265692,\"time\":\"2024-03-28T19:53:43+0000\","
				+ "\"tradeDate\":\"2024-03-28T04:00:00+0000\",\"type\":\"SOMETHING_NEW\",\"brandNewField\":{\"a\":1}}";
		Transaction transaction = MAPPER.readValue(json, Transaction.class);
		assertEquals(95512265692L, transaction.activityId);
		LocalDateTime expected = LocalDateTime.ofInstant(Instant.parse("2024-03-28T19:53:43Z"), ZoneId.systemDefault());
		assertEquals(expected, transaction.time);
		assertNull(transaction.type);
	}

	@Test
	public void transactionArrayParses() throws Exception {
		List<?> transactions = MAPPER.readValue("[{\"activityId\":1,\"time\":\"2024-03-28T19:53:43.123Z\"}]", List.class);
		assertEquals(1, transactions.size());
	}

	@Test
	public void unknownEnumValuesMapToUnknown() throws Exception {
		Order order = MAPPER.readValue("{\"orderType\":\"BRAND_NEW_TYPE\",\"notInModel\":true}", Order.class);
		assertEquals(OrderType.UNKNOWN, order.orderType);
	}

	@Test
	public void byIdQueriesKeepLongIdsAndAreNotMutated() {
		TransactionByID transaction = new TransactionByID(95512265692L);
		assertEquals("base/HASH1/transactions/95512265692", transaction.getURI("base/", "HASH1"));
		assertEquals("base/HASH2/transactions/95512265692", transaction.getURI("base/", "HASH2"));

		OrderByID order = new OrderByID(1002488075304L);
		assertTrue(order.getURI("base/", "HASH1").contains("HASH1"));
		assertTrue(order.getURI("base/", "HASH2").contains("HASH2"));
	}

	@Test(expected = IllegalArgumentException.class)
	public void byIdQueryWithoutAccountFails() {
		new TransactionByID(1L).getURI("base/", null);
	}

	@Test
	public void quoteQueryTrimsSymbolsAndDefaultsIndicative() {
		QuoteQuery query = new QuoteQuery("AAPL, MSFT ,,");
		assertFalse(query.isIndicative());
		assertEquals(2, query.getNumSymbolsInRequest());
		String symbols = URLDecoder.decode(query.getSymbols(), StandardCharsets.UTF_8);
		assertFalse(symbols.contains(" "));
		assertFalse(query.getURI("https://x/").contains("indicative"));
	}

	@Test
	public void optionsChainSupportsFractionalStrikesAndEncodesSymbol() {
		OptionsChainQuery query = new OptionsChainQuery("BRK B");
		query.setStrike(172.5);
		query.setInterval(2.5);
		String uri = query.getURI("https://x/");
		assertTrue(uri, uri.contains("strike=172.5"));
		assertTrue(uri, uri.contains("interval=2.5"));
		assertTrue(uri, uri.contains("symbol=BRK+B"));
		assertNotNull(URI.create(uri));

		query.setStrike(170);
		assertTrue(query.getURI("https://x/").contains("strike=170&") || query.getURI("https://x/").endsWith("strike=170"));
	}

	@Test
	public void historicalDataOmitsUnsetStartDateAndEncodesSymbol() {
		HistoricalDataQuery query = new HistoricalDataQuery("BRK B", PeriodType.year, 1, FrequencyType.daily, 1);
		String uri = query.getURI("https://x/");
		assertFalse(uri, uri.contains("startDate"));
		assertNotNull(URI.create(uri));
	}

	@Test
	public void quoteResponseKeepsErrors() throws Exception {
		String json = "{\"AAPL\":{\"assetMainType\":\"EQUITY\",\"symbol\":\"AAPL\"},"
				+ "\"errors\":{\"invalidSymbols\":[\"NOPE\"]}}";
		QuoteResponse response = MAPPER.readValue(json, QuoteResponse.class);
		assertTrue(response.quotes.containsKey("AAPL"));
		assertNotNull(response.errors);
		assertEquals(List.of("NOPE"), response.errors.invalidSymbols);
	}

	@Test
	public void orderRequestOmitsServerReportedFlags() throws Exception {
		String json = MAPPER.writeValueAsString(new OrderRequest());
		assertFalse(json, json.contains("cancelable"));
		assertFalse(json, json.contains("editable"));
	}

	@Test
	public void accountActivityOrderIdToleratesMissingOrTextData() {
		Map<String, Object> data = new HashMap<>();
		data.put("seq", 1);
		data.put("1", "acct");
		data.put("2", "OrderCreated");
		assertEquals("", new AccountActivityResponse(data, 0).getOrderID());

		data.put("3", "plain text error");
		assertEquals("", new AccountActivityResponse(data, 0).getOrderID());

		data.put("3", "{\"SchwabOrderID\":\"123\"}");
		assertEquals("123", new AccountActivityResponse(data, 0).getOrderID());
	}

	@Test
	public void levelTwoToleratesMissingSide() {
		Map<String, Object> maker = Map.of("0", "NSDQ", "1", 200, "2", 123L);
		Map<String, Object> level = Map.of("0", 100.5, "1", 200, "2", 1, "3", List.of(maker));
		Map<String, Object> data = new HashMap<>();
		data.put("key", "AAPL");
		data.put("1", 1700000000000L);
		data.put("2", List.of(level));
		LevelTwoResponse response = new LevelTwoResponse(data, 0);
		assertEquals(1, response.getBidSideLevels().length);
		assertEquals(0, response.getAskSideLevels().length);
		assertNotNull(response.toString());
	}

	@Test
	public void screenerToleratesMissingFieldsAndUsesOneTimestamp() {
		Map<String, Object> data = new HashMap<>();
		data.put("0", "$SPX");
		data.put("4", List.of(Map.of("symbol", "AAPL")));
		ScreenerResponse response = new ScreenerResponse(data, 5L);
		assertEquals(1, response.getItems().length);
		assertEquals("AAPL", response.getItems()[0].symbol);
		assertEquals(5L, response.getTimestamp());

		data.put("1", 99L);
		response = new ScreenerResponse(data, 5L);
		assertEquals(99L, response.getTimestamp());
		assertEquals(99L, response.timestamp);
	}

	@Test
	public void displayNameLookupsWorkWithoutConfiguration() {
		assertNull(SchwabAPI.getAccountNumberFromDisplayName("missing"));
		assertNull(SchwabAPI.getAccountNumberForDisplayName("missing"));
	}

	@Test
	public void accountNumberForDisplayNameUsesConfiguredMappings() throws Exception {
		Field field = SchwabAPI.class.getDeclaredField("displaynames");
		field.setAccessible(true);
		Object original = field.get(null);
		try {
			field.set(null, Map.of("Brokerage", "12345678", "IRA", "87654321"));
			assertEquals("12345678", SchwabAPI.getAccountNumberForDisplayName("Brokerage"));
			assertEquals("87654321", SchwabAPI.getAccountNumberForDisplayName("IRA"));
			assertNull(SchwabAPI.getAccountNumberForDisplayName("missing"));
			assertNull(SchwabAPI.getAccountNumberForDisplayName("brokerage"));
			assertEquals(SchwabAPI.getAccountNumberFromDisplayName("Brokerage"),
					SchwabAPI.getAccountNumberForDisplayName("Brokerage"));
		} finally {
			field.set(null, original);
		}
	}

	@Test
	public void lenientDateParsingAcceptsDateOnly() throws Exception {
		Transaction transaction = MAPPER.readValue("{\"time\":\"2024-03-28\"}", Transaction.class);
		assertEquals(LocalDate.of(2024, 3, 28).atStartOfDay(), transaction.time);
	}

	@Test
	public void clientClassesInitialize() throws Exception {
		ClassLoader loader = getClass().getClassLoader();
		for(String name : new String[] {
				"com.hm.schwab.clientinterface.Connection",
				"com.hm.schwab.clientinterface.Account",
				"com.hm.schwab.clientinterface.MarketData",
				"com.hm.schwab.clientinterface.SchwabAPI"}) {
			Class.forName(name, true, loader);
		}
		assertNotNull(Connection.getConnection());
	}
}
