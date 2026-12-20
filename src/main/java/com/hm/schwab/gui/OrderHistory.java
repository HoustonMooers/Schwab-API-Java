package com.hm.schwab.gui;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

import com.fasterxml.jackson.databind.JsonNode;
import com.hm.schwab.clientinterface.SchwabAPIException;
import com.hm.schwab.datastructs.query.account.OrderQuery;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.util.SchwabDates;

/** Pages backward through Schwab's newest-first order history for each account. */
final class OrderHistory {
	static final int BATCH_SIZE = 5000;

	@FunctionalInterface
	interface AccountLoader {
		List<AccountNumberHash> load() throws IOException, InterruptedException;
	}

	@FunctionalInterface
	interface PageLoader {
		List<Order> load(OrderQuery query) throws IOException, InterruptedException;
	}

	record Result(List<Order> orders, boolean stopped, int percentVerified) { }

	private record OrderKey(Long accountNumber, Long orderId) { }
	private record EnteredOrder(Instant time, Order order) { }

	private final OrderQuery filters;
	private final String account;
	private final PageLoader loader;
	private final BooleanSupplier stopRequested;
	private final IntConsumer progress;
	private final long start;
	private final long end;
	private final ZoneId zone = ZoneId.systemDefault();
	private final List<EnteredOrder> orders = new ArrayList<>();
	private final Set<OrderKey> seen = new HashSet<>();
	private final Map<JsonNode, Integer> seenWithoutId = new HashMap<>();
	private int percentVerified;

	private OrderHistory(OrderQuery filters, String account, PageLoader loader, BooleanSupplier stopRequested,
			IntConsumer progress) {
		this.filters = filters;
		this.account = account;
		this.loader = loader;
		this.stopRequested = stopRequested;
		this.progress = progress;
		start = filters.getFromEnteredInstant().toEpochMilli();
		end = filters.getToEnteredInstant().toEpochMilli();
	}

	static Result load(OrderQuery query, AccountLoader accountLoader, PageLoader loader,
			BooleanSupplier stopRequested, IntConsumer progress) throws IOException, InterruptedException {
		if (query.getFromEnteredInstant().isAfter(query.getToEnteredInstant())) {
			throw new IOException("The orders start time must not be after the end time.");
		}
		if (stopRequested.getAsBoolean()) {
			return new Result(List.of(), true, 0);
		}
		List<String> accounts = targetAccounts(query, accountLoader);
		if (accounts.isEmpty()) {
			progress.accept(100);
			return new Result(List.of(), false, 100);
		}
		List<EnteredOrder> all = new ArrayList<>();
		int[] percentVerified = {0};
		boolean complete = true;
		for (int i = 0; i < accounts.size(); i++) {
			long priorProgress = 100L * i;
			OrderHistory history = new OrderHistory(query, accounts.get(i), loader, stopRequested, percent -> {
				int overall = (int) ((priorProgress + percent) / accounts.size());
				if (overall > percentVerified[0]) {
					percentVerified[0] = overall;
					progress.accept(overall);
				}
			});
			complete = history.loadRange();
			all.addAll(history.orders);
			if (!complete) {
				break;
			}
		}
		all.sort(Comparator.comparing(EnteredOrder::time).reversed());
		return new Result(all.stream().map(EnteredOrder::order).toList(), !complete, percentVerified[0]);
	}

	private static List<String> targetAccounts(OrderQuery query, AccountLoader accountLoader)
			throws IOException, InterruptedException {
		String selected = query.getAccountNumber();
		if (selected != null && !selected.isBlank()) {
			return List.of(selected);
		}
		List<AccountNumberHash> linked = accountLoader.load();
		if (linked == null) {
			throw new IOException("Schwab returned no linked account list.");
		}
		Set<String> hashes = new LinkedHashSet<>();
		for (AccountNumberHash account : linked) {
			if (account == null || account.getHashValue() == null || account.getHashValue().isBlank()) {
				throw new IOException("Schwab returned a linked account without an account hash.");
			}
			hashes.add(account.getHashValue());
		}
		return List.copyOf(hashes);
	}

	private boolean loadRange() throws IOException, InterruptedException {
		long to = end;
		while (!stopRequested.getAsBoolean()) {
			List<Order> batch;
			try {
				batch = loadPage(to);
			} catch (IOException | SchwabAPIException e) {
				if (stopRequested.getAsBoolean()) {
					return false;
				}
				throw e;
			}
			Long oldest = addBatch(batch, to);
			if (stopRequested.getAsBoolean()) {
				return false;
			}
			if (oldest == null) {
				if (!batch.isEmpty()) {
					throw new IOException("Schwab returned only out-of-range orders; order history paging cannot continue.");
				}
				reportProgress(100);
				return true;
			}

			// Retry through the entire oldest local day, even if Schwab returned fewer than 5,000 rows.
			long dayEnd = Instant.ofEpochMilli(oldest).atZone(zone).toLocalDate().plusDays(1)
					.atStartOfDay(zone).toInstant().toEpochMilli() - 1;
			if (dayEnd < to) {
				to = dayEnd;
			} else if (oldest < to) {
				// The day overlaps the current end. Overlap the timestamp instead so the cursor advances.
				to = oldest;
			} else {
				// Every in-range row on this page is at the cursor. A full page may hide more at that instant.
				if (batch.size() >= BATCH_SIZE) {
					throw new IOException("Schwab returned a full order page at " + Instant.ofEpochMilli(to)
							+ ". Complete results cannot be verified. Try filtering by account or status.");
				}
				if (to == start) {
					reportProgress(100);
					return true;
				}
				to--;
			}
			reportProgress(Math.min(99, (int) (100.0 * (end - to) / (end - start))));
		}
		return false;
	}

	private List<Order> loadPage(long to) throws IOException, InterruptedException {
		OrderQuery page = OrderQuery.forEnteredTimeRange(Instant.ofEpochMilli(start), Instant.ofEpochMilli(to));
		page.setAccountNumber(account);
		page.setOrdertype(filters.getOrdertype());
		page.setMaxResults(BATCH_SIZE);
		List<Order> batch = loader.load(page);
		if (batch == null) {
			throw new IOException("Schwab returned no order list for " + Instant.ofEpochMilli(start)
					+ " through " + Instant.ofEpochMilli(to) + ".");
		}
		return batch;
	}

	private void reportProgress(int percent) {
		if (percent > percentVerified) {
			percentVerified = percent;
			progress.accept(percent);
		}
	}

	private Long addBatch(List<Order> batch, long to) throws IOException {
		Long oldest = null;
		Map<JsonNode, Integer> batchWithoutId = new HashMap<>();
		for (Order order : batch) {
			Instant time = enteredTime(order);
			long millis = time.toEpochMilli();
			if (millis < start || millis > to) {
				continue;
			}
			oldest = oldest == null ? millis : Math.min(oldest, millis);
			if (order.orderId != null) {
				if (!seen.add(new OrderKey(order.accountNumber, order.orderId))) {
					continue;
				}
			} else {
				// Keep identical ID-less rows within a page, but don't recount them on overlapping pages.
				JsonNode fingerprint = Json.toTree(order);
				int count = batchWithoutId.merge(fingerprint, 1, Integer::sum);
				if (count <= seenWithoutId.getOrDefault(fingerprint, 0)) {
					continue;
				}
				seenWithoutId.put(fingerprint, count);
			}
			orders.add(new EnteredOrder(time, order));
		}
		return oldest;
	}

	private Instant enteredTime(Order order) throws IOException {
		if (order == null || order.enteredTime == null || order.enteredTime.isBlank()) {
			throw new IOException("An order is missing its entered time; the full date range cannot be verified.");
		}
		try {
			return SchwabDates.parseInstant(order.enteredTime, zone);
		} catch (DateTimeParseException e) {
			throw new IOException("An order has an invalid entered time: " + order.enteredTime, e);
		}
	}
}
