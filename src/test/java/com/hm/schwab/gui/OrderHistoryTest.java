package com.hm.schwab.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

import org.junit.Test;

import com.hm.schwab.datastructs.query.account.OrderQuery;
import com.hm.schwab.datastructs.query.account.OrderType;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.util.SchwabDates;

public class OrderHistoryTest {
	private static final String BASE_URL = "https://api.schwabapi.com/trader/v1/accounts/";
	private static final Instant START = Instant.parse("2025-06-02T00:00:00Z");
	private static final Instant END = Instant.parse("2025-06-19T23:59:59.999Z");
	private static final Instant MIDDLE = Instant.parse("2025-06-11T12:00:00Z");

	@Test
	public void coversJune2ThroughJune19WhenSingleRequestsPlateau() throws Exception {
		List<Order> data = new ArrayList<>();
		for (int day = 17; day >= 0; day--) {
			Instant noon = START.plus(day, ChronoUnit.DAYS).plus(12, ChronoUnit.HOURS);
			for (int i = 0; i < (day >= 9 ? 260 : 100); i++) {
				data.add(order(1L, (long) data.size(), noon.minusSeconds(i)));
			}
		}
		OrderHistory.PageLoader server = page -> inRange(data, page, page.getMaxResults() == 2000 ? 1507 : 2273);
		OrderQuery query = query(START, END);
		query.setOrdertype(OrderType.FILLED);
		for (int max : new int[] {2000, 3000, 4000}) {
			query.setMaxResults(max);
			List<Order> singleResponse = server.load(query);
			assertEquals(max == 2000 ? 1507 : 2273, singleResponse.size());
			if (max >= 3000) {
				assertTrue(singleResponse.get(singleResponse.size() - 1).enteredTime.startsWith("2025-06-11"));
			}
		}

		query.setMaxResults(0);
		List<Instant> ends = new ArrayList<>();
		List<Integer> progress = new ArrayList<>();
		OrderHistory.Result history = loadSelected(query, page -> {
			URI uri = URI.create(page.getURI(BASE_URL));
			assertEquals("/trader/v1/accounts/accountHash/orders", uri.getPath());
			assertTrue(uri.getQuery().contains("status=FILLED"));
			assertTrue(uri.getQuery().contains("maxResults=5000"));
			assertEquals(START, bound(uri, "fromEnteredTime"));
			ends.add(bound(uri, "toEnteredTime"));
			return server.load(page);
		}, () -> false, progress::add);

		assertEquals(END, ends.get(0));
		assertEquals(endOfDay(entered(data.get(2272))), ends.get(1));
		assertEquals(ends.stream().distinct().sorted(Collections.reverseOrder()).toList(), ends);
		assertEquals(progress.stream().distinct().sorted().toList(), progress);
		assertFalse(history.stopped());
		assertEquals(100, history.percentVerified());
		assertEquals(data, history.orders());
		assertTrue(history.orders().get(data.size() - 1).enteredTime.startsWith("2025-06-02"));
	}

	@Test
	public void overlapsOldestDayOfFullPageAndDeduplicatesRows() throws Exception {
		List<Order> data = new ArrayList<>();
		for (long id = 0; id < OrderHistory.BATCH_SIZE - 3; id++) {
			data.add(order(1L, id, END));
		}
		Order otherAccount = order(2L, 6000L, MIDDLE);
		otherAccount.enteredTime = "2025-06-11T08:00:00-0400";
		data.add(order(1L, 6000L, MIDDLE));
		data.add(otherAccount);
		data.add(order(1L, null, MIDDLE));
		data.add(order(1L, null, MIDDLE));
		data.add(order(1L, 6001L, START));
		List<Instant> ends = new ArrayList<>();
		OrderHistory.Result history = loadSelected(query(START, END), page -> {
			ends.add(page.getToEnteredInstant());
			return inRange(data, page, page.getMaxResults());
		}, () -> false, percent -> { });
		assertEquals(List.of(END, endOfDay(MIDDLE)), ends.subList(0, 2));
		assertEquals(data, history.orders());
	}

	@Test
	public void fallsBackToTimestampOverlapWhenOldestDayDoesNotMoveCursor() throws Exception {
		Instant oldest = END.minusSeconds(60);
		Order recent = order(1L, 1L, END);
		Order boundary = order(1L, 2L, oldest);
		Order tied = order(1L, 3L, oldest);
		Order older = order(1L, 4L, START);
		List<Order> data = List.of(recent, boundary, tied, older);
		List<Instant> ends = new ArrayList<>();
		OrderHistory.Result history = loadSelected(query(START, END), page -> {
			ends.add(page.getToEnteredInstant());
			return inRange(data, page, 2);
		}, () -> false, percent -> { });
		assertEquals(List.of(END, oldest, oldest.minusMillis(1)), ends.subList(0, 3));
		assertEquals(data, history.orders());
		assertEquals(100, history.percentVerified());
	}

	@Test
	public void failsRatherThanSkippingAFullPageAtOneTimestamp() {
		IOException error = assertThrows(IOException.class, () -> loadSelected(query(START, END),
				page -> Collections.nCopies(OrderHistory.BATCH_SIZE, order(1L, 1L, END)),
				() -> false, percent -> { }));
		assertTrue(error.getMessage().contains("Complete results cannot be verified"));
	}

	@Test
	public void searchesAllLinkedAccountsAndHandlesEmptyHistory() throws Exception {
		List<String> accounts = new ArrayList<>();
		List<Integer> progress = new ArrayList<>();
		OrderHistory.Result result = OrderHistory.load(OrderQuery.forEnteredTimeRange(START, END),
				() -> List.of(new AccountNumberHash("1", "hash1"), new AccountNumberHash("2", "hash2")), page -> {
					accounts.add(page.getAccountNumber());
					assertEquals(START, page.getFromEnteredInstant());
					assertEquals(END, page.getToEnteredInstant());
					assertEquals(5000, page.getMaxResults());
					return List.of();
				}, () -> false, progress::add);
		assertEquals(List.of("hash1", "hash2"), accounts);
		assertEquals(List.of(50, 100), progress);
		assertFalse(result.stopped());
		assertTrue(result.orders().isEmpty());
	}

	@Test
	public void ignoresOutOfRangeRowsWhenChoosingCursor() throws Exception {
		OrderQuery query = query(START, END);
		Order expected = order(1L, 1L, MIDDLE);
		List<Instant> ends = new ArrayList<>();
		OrderHistory.Result result = loadSelected(query, page -> {
			Instant to = page.getToEnteredInstant();
			ends.add(to);
			return to.equals(END) ? List.of(order(1L, 2L, START.minusMillis(1)), expected,
					order(1L, 3L, END.plusMillis(1))) : inRange(List.of(expected), page, page.getMaxResults());
		}, () -> false, percent -> { });
		assertEquals(List.of(expected), result.orders());
		assertEquals(endOfDay(MIDDLE), ends.get(1));
	}

	@Test
	public void stoppingAfterOneLinkedAccountDoesNotClaimFullCoverage() throws Exception {
		AtomicBoolean stop = new AtomicBoolean();
		OrderHistory.Result history = OrderHistory.load(OrderQuery.forEnteredTimeRange(START, END),
				() -> List.of(new AccountNumberHash("1", "hash1"), new AccountNumberHash("2", "hash2")),
				page -> {
					assertEquals("hash1", page.getAccountNumber());
					return List.of();
				}, stop::get, percent -> stop.set(true));
		assertTrue(history.stopped());
		assertEquals(50, history.percentVerified());
	}

	@Test
	public void stopDuringRequestKeepsTheReturnedOrdersWithoutClaimingCoverage() throws Exception {
		AtomicBoolean stop = new AtomicBoolean();
		Order recent = order(1L, 1L, END);
		Order boundary = order(1L, 2L, MIDDLE);
		Order oldest = order(1L, 3L, START);
		List<Instant> ends = new ArrayList<>();
		List<Integer> progress = new ArrayList<>();
		OrderHistory.Result result = loadSelected(query(START, END), page -> {
			Instant to = page.getToEnteredInstant();
			ends.add(to);
			if (to.equals(END)) {
				return List.of(recent, boundary);
			}
			stop.set(true);
			return List.of(boundary, oldest);
		}, stop::get, progress::add);
		assertEquals(List.of(END, endOfDay(MIDDLE)), ends);
		assertTrue(result.stopped());
		assertTrue(result.percentVerified() > 0 && result.percentVerified() < 100);
		assertEquals(List.of(result.percentVerified()), progress);
		assertEquals(List.of(recent, boundary, oldest), result.orders());
	}

	private static OrderHistory.Result loadSelected(OrderQuery query, OrderHistory.PageLoader loader,
			BooleanSupplier stop, IntConsumer progress) throws Exception {
		return OrderHistory.load(query, () -> {
			throw new AssertionError("Selected account should not need account discovery");
		}, loader, stop, progress);
	}

	private static OrderQuery query(Instant from, Instant to) {
		OrderQuery query = OrderQuery.forEnteredTimeRange(from, to);
		query.setAccountNumber("accountHash");
		return query;
	}

	private static List<Order> inRange(List<Order> data, OrderQuery page, int limit) {
		return data.stream().filter(o -> {
			Instant time = entered(o);
			return !time.isBefore(page.getFromEnteredInstant()) && !time.isAfter(page.getToEnteredInstant());
		}).limit(limit).toList();
	}

	private static Instant entered(Order order) {
		return SchwabDates.parseInstant(order.enteredTime, ZoneId.systemDefault());
	}

	private static Instant endOfDay(Instant time) {
		ZoneId zone = ZoneId.systemDefault();
		return time.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1);
	}

	private static Instant bound(URI uri, String name) {
		for (String param : uri.getQuery().split("&")) {
			if (param.startsWith(name + "=")) {
				return Instant.parse(param.substring(name.length() + 1));
			}
		}
		throw new AssertionError("Missing query param: " + name);
	}

	private static Order order(Long account, Long id, Instant entered) {
		Order order = new Order();
		order.accountNumber = account;
		order.orderId = id;
		order.enteredTime = entered.toString();
		return order;
	}
}
