package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;

import com.hm.schwab.datastructs.query.account.OrderQuery;
import com.hm.schwab.datastructs.query.account.OrderType;
import com.hm.schwab.datastructs.query.account.TransactionQuery;
import com.hm.schwab.datastructs.query.account.TransactionType;
import com.hm.schwab.datastructs.schwab.Account;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.datastructs.schwab.OrderLegCollection;
import com.hm.schwab.datastructs.schwab.Position;
import com.hm.schwab.datastructs.schwab.Transaction;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Read-only account views: balances and positions, orders, transactions and user preferences.
 * Account numbers are masked in tables; the inspector shows responses exactly as returned.
 */
final class AccountsPanel extends JPanel {
	private static final String ALL_ACCOUNTS = "All accounts";
	private static final String ANY = "(any)";

	record PositionRow(String account, Position position) { }

	record AccountChoice(AccountNumberHash account) {
		@Override
		public String toString() {
			return "Account " + Formats.maskAccount(account.getAccountNumber());
		}
	}

	private final AppContext ctx;
	private final JComboBox<Object> account = new JComboBox<>();
	private final JLabel balances = new JLabel(" ");
	private final ObjectTableModel<PositionRow> positions = new ObjectTableModel<>();
	private final ObjectTableModel<Order> orders = new ObjectTableModel<>();
	private final ObjectTableModel<Transaction> transactions = new ObjectTableModel<>();
	private final JTextField orderFrom = Forms.field(10, "yyyy-MM-dd");
	private final JTextField orderTo = Forms.field(10, "yyyy-MM-dd");
	private final JComboBox<Object> orderStatus = new JComboBox<>();
	private final JTextField maxResults = Forms.field(4, "");
	private final JTextField txFrom = Forms.field(10, "yyyy-MM-dd");
	private final JTextField txTo = Forms.field(10, "yyyy-MM-dd");
	private final JComboBox<TransactionType> txType = new JComboBox<>(TransactionType.values());
	private final JTextField txSymbol = Forms.field(8, "symbol", "Optional symbol filter");
	private final JTabbedPane tabs = new JTabbedPane();
	private final ResponseInspector inspector = new ResponseInspector();

	AccountsPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		refreshAccounts();
		ctx.session.addListener(this::refreshAccounts);

		LocalDate today = LocalDate.now();
		orderFrom.setText(today.minusDays(7).toString());
		orderTo.setText(today.toString());
		orderStatus.addItem(ANY);
		for (OrderType t : OrderType.values()) {
			orderStatus.addItem(t);
		}
		maxResults.setText("100");
		txFrom.setText(today.minusDays(30).toString());
		txTo.setText(today.toString());
		txType.setSelectedItem(TransactionType.TRADE);

		positions.col("Account", Style.TEXT, PositionRow::account)
				.col("Symbol", Style.TEXT, r -> r.position().instrument == null ? null : r.position().instrument.getSymbol())
				.col("Description", Style.TEXT, r -> r.position().instrument == null ? null : r.position().instrument.getDescription())
				.col("Qty", Style.PRICE, r -> r.position().longQuantity - r.position().shortQuantity)
				.col("Avg Price", Style.PRICE, r -> r.position().averagePrice)
				.col("Market Value", Style.PRICE, r -> r.position().marketValue)
				.col("Day P/L", Style.SIGNED, r -> r.position().currentDayProfitLoss)
				.col("Day P/L %", Style.SIGNED_PERCENT, r -> r.position().currentDayProfitLossPercentage)
				.col("Open P/L", Style.SIGNED, r -> r.position().longOpenProfitLoss + r.position().shortOpenProfitLoss)
				.col("Maint. Req", Style.PRICE, r -> r.position().maintenanceRequirement);
		orders.col("Order ID", Style.TEXT, o -> o.orderId)
				.col("Account", Style.TEXT, o -> o.accountNumber == null ? null : Formats.maskAccount(o.accountNumber.toString()))
				.col("Entered", Style.TEXT, o -> o.enteredTime)
				.col("Status", Style.TEXT, o -> o.status)
				.col("Type", Style.TEXT, o -> o.orderType)
				.col("Legs", Style.TEXT, AccountsPanel::legs)
				.col("Qty", Style.PRICE, o -> o.quantity)
				.col("Filled", Style.PRICE, o -> o.filledQuantity)
				.col("Price", Style.TEXT, o -> o.price)
				.col("Duration", Style.TEXT, o -> o.duration)
				.col("Strategy", Style.TEXT, o -> o.orderStrategyType)
				.col("Status Description", Style.TEXT, o -> o.statusDescription);
		transactions.col("Time", Style.TEXT, t -> t.time)
				.col("Type", Style.TEXT, t -> t.type)
				.col("Description", Style.TEXT, t -> t.description)
				.col("Net Amount", Style.SIGNED, t -> t.netAmount)
				.col("Status", Style.TEXT, t -> t.status)
				.col("Order ID", Style.TEXT, t -> t.orderId == 0 ? null : t.orderId)
				.col("Account", Style.TEXT, t -> Formats.maskAccount(t.accountNumber))
				.col("Activity ID", Style.TEXT, t -> t.activityId);

		JTable posTable = Tables.create(positions);
		posTable.getColumnModel().getColumn(2).setPreferredWidth(220);
		Tables.onDoubleClick(posTable, row -> {
			PositionRow r = positions.row(row);
			if (r != null && r.position().instrument != null && r.position().instrument.getSymbol() != null) {
				ctx.nav().showQuotes(r.position().instrument.getSymbol());
			}
		});
		JTable orderTable = Tables.create(orders);
		Tables.onDoubleClick(orderTable, row -> inspector.parsedView().reveal(Integer.toString(row)));
		JTable txTable = Tables.create(transactions);
		txTable.getColumnModel().getColumn(2).setPreferredWidth(260);
		Tables.onDoubleClick(txTable, row -> inspector.parsedView().reveal(Integer.toString(row)));

		JPanel posTab = new JPanel(new BorderLayout());
		posTab.add(Forms.row(Forms.button("Load Balances & Positions", "GET /accounts?fields=positions", this::loadPositions),
				Forms.hint("  Double-click a position to quote it.")), BorderLayout.NORTH);
		JPanel posBody = new JPanel(new BorderLayout());
		balances.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 8, 4, 8));
		posBody.add(balances, BorderLayout.NORTH);
		posBody.add(new JScrollPane(posTable), BorderLayout.CENTER);
		posTab.add(posBody, BorderLayout.CENTER);

		JPanel orderTab = new JPanel(new BorderLayout());
		orderTab.add(Forms.row("Entered from:", orderFrom, "to:", orderTo, "Status:", orderStatus, "Max results:", maxResults,
				Forms.button("Load Orders", "GET /orders or /accounts/{hash}/orders", this::loadOrders)), BorderLayout.NORTH);
		orderTab.add(new JScrollPane(orderTable), BorderLayout.CENTER);

		JPanel txTab = new JPanel(new BorderLayout());
		txTab.add(Forms.row("From:", txFrom, "to:", txTo, "Type:", txType, "Symbol:", txSymbol,
				Forms.button("Load Transactions", "GET /accounts/{hash}/transactions (one request per account)", this::loadTransactions)),
				BorderLayout.NORTH);
		txTab.add(new JScrollPane(txTable), BorderLayout.CENTER);

		JPanel prefTab = new JPanel(new BorderLayout());
		prefTab.add(Forms.row(Forms.button("Load User Preferences", "GET /userPreference", this::loadPreferences),
				Forms.hint("  Includes streamer connection info used by the Streaming tab. Results appear in the inspector below.")), BorderLayout.NORTH);

		tabs.addTab("Balances & Positions", posTab);
		tabs.addTab("Orders", orderTab);
		tabs.addTab("Transactions", txTab);
		tabs.addTab("User Preferences", prefTab);

		JPanel top = Forms.stack(Forms.row("Account:", account,
				Forms.button("Refresh list", "Reload linked account numbers", this::reloadAccountNumbers),
				Forms.hint("  Read-only: this tool never places, replaces or cancels orders.")));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabs, inspector);
		split.setResizeWeight(0.5);
		add(top, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	private void refreshAccounts() {
		Object selected = account.getSelectedItem();
		DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<>();
		m.addElement(ALL_ACCOUNTS);
		for (AccountNumberHash a : ctx.session.accounts()) {
			AccountChoice c = new AccountChoice(a);
			m.addElement(c);
			if (selected instanceof AccountChoice s && s.account().getAccountNumber().equals(a.getAccountNumber())) {
				m.setSelectedItem(c);
			}
		}
		account.setModel(m);
	}

	private AccountNumberHash selectedAccount() {
		return account.getSelectedItem() instanceof AccountChoice c ? c.account() : null;
	}

	private void reloadAccountNumbers() {
		ctx.run("Account numbers", api -> api.getAccountNumbers(), (List<AccountNumberHash> list) -> {
			DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<>();
			m.addElement(ALL_ACCOUNTS);
			list.forEach(a -> m.addElement(new AccountChoice(a)));
			account.setModel(m);
		}, inspector);
	}

	private void loadPositions() {
		AccountNumberHash acct = selectedAccount();
		ctx.run("Balances & positions", api -> api.getAccountPositions(), (List<Account> accounts) -> {
			List<PositionRow> rows = new ArrayList<>();
			StringBuilder sb = new StringBuilder("<html>");
			for (Account a : accounts) {
				String number = safeAccountNumber(a);
				if (acct != null && !acct.getAccountNumber().equals(number)) {
					continue;
				}
				String masked = Formats.maskAccount(number);
				sb.append("<b>").append(masked).append("</b> ")
						.append(a.securitiesAccount == null ? "" : a.securitiesAccount.type)
						.append(" &nbsp; net liq <b>").append(Formats.price(safe(a::getNetLiq))).append("</b>")
						.append(" &nbsp; buying power ").append(Formats.price(safe(a::getBuyingPower)))
						.append(" &nbsp; cash ").append(Formats.price(safe(a::getCash)))
						.append(" &nbsp; round trips ").append(a.securitiesAccount == null ? "" : a.securitiesAccount.getRoundTrips())
						.append("<br>");
				if (a.securitiesAccount != null && a.securitiesAccount.getPositions() != null) {
					for (Position p : a.securitiesAccount.getPositions()) {
						rows.add(new PositionRow(masked, p));
					}
				}
			}
			balances.setText(sb.append("</html>").toString());
			positions.setRows(rows);
		}, inspector);
	}

	private void loadOrders() {
		OrderQuery q;
		try {
			LocalDateTime from = Formats.parseDateTime(orderFrom.getText(), "From", LocalTime.MIDNIGHT);
			LocalDateTime to = Formats.parseDateTime(orderTo.getText(), "To", LocalTime.of(23, 59, 59));
			if (from == null || to == null) {
				throw new IllegalArgumentException("Both order dates are required.");
			}
			q = new OrderQuery(from, to);
			Integer max = Formats.parseInt(maxResults.getText(), "Max results");
			if (max != null) {
				q.setMaxResults(max);
			}
		} catch (IllegalArgumentException e) {
			ctx.inputError(e.getMessage());
			return;
		}
		if (orderStatus.getSelectedItem() instanceof OrderType t) {
			q.setOrdertype(t);
		}
		AccountNumberHash acct = selectedAccount();
		if (acct != null) {
			q.setAccountNumber(acct.getHashValue());
		}
		OrderQuery query = q;
		tabs.setSelectedIndex(1);
		ctx.run("Orders", api -> api.getOrders(query), (List<Order> list) -> orders.setRows(list == null ? List.of() : list), inspector);
	}

	private void loadTransactions() {
		LocalDateTime from;
		LocalDateTime to;
		try {
			from = Formats.parseDateTime(txFrom.getText(), "From", LocalTime.MIDNIGHT);
			to = Formats.parseDateTime(txTo.getText(), "To", LocalTime.of(23, 59, 59));
			if (from == null || to == null) {
				throw new IllegalArgumentException("Both transaction dates are required.");
			}
		} catch (IllegalArgumentException e) {
			ctx.inputError(e.getMessage());
			return;
		}
		TransactionType type = (TransactionType) txType.getSelectedItem();
		String sym = txSymbol.getText().strip().toUpperCase();
		AccountNumberHash acct = selectedAccount();
		tabs.setSelectedIndex(2);
		ctx.run("Transactions", api -> {
			List<AccountNumberHash> targets = acct != null ? List.of(acct) : api.getAccountNumbers();
			List<Transaction> all = new ArrayList<>();
			for (AccountNumberHash a : targets) {
				//the query is mutated with the account hash, so build a fresh one per account
				TransactionQuery q = new TransactionQuery();
				q.setStartDate(from);
				q.setEndDate(to);
				q.setOrdertype(type);
				if (!sym.isEmpty()) {
					q.setSymbol(sym);
				}
				all.addAll(api.getTransactions(q, a.getAccountNumber()));
			}
			return all;
		}, (List<Transaction> list) -> transactions.setRows(list), inspector);
	}

	private void loadPreferences() {
		tabs.setSelectedIndex(3);
		ctx.run("User preferences", api -> api.getUserPreferences(), null, inspector);
	}

	private static String legs(Order o) {
		if (o.orderLegCollection == null) {
			return "";
		}
		return o.orderLegCollection.stream().map(AccountsPanel::leg).collect(Collectors.joining("; "));
	}

	private static String leg(OrderLegCollection l) {
		String sym = l.instrument == null ? "?" : l.instrument.getSymbol();
		return l.instruction + " " + Formats.integer(l.quantity) + " " + sym;
	}

	private static String safeAccountNumber(Account a) {
		try {
			return a.getAccountNumber();
		} catch (RuntimeException e) {
			return "?";
		}
	}

	private static double safe(java.util.function.DoubleSupplier s) {
		try {
			return s.getAsDouble();
		} catch (RuntimeException e) {
			return Double.NaN;
		}
	}
}
