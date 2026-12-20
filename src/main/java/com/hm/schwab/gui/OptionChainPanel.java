package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;

import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.datastructs.query.marketdata.ContractType;
import com.hm.schwab.datastructs.query.marketdata.Entitlement;
import com.hm.schwab.datastructs.query.marketdata.ExpirationMonth;
import com.hm.schwab.datastructs.query.marketdata.OptionStrategy;
import com.hm.schwab.datastructs.query.marketdata.OptionsChainQuery;
import com.hm.schwab.datastructs.query.marketdata.RangeType;
import com.hm.schwab.datastructs.schwab.Expiration;
import com.hm.schwab.datastructs.schwab.ExpirationChain;
import com.hm.schwab.datastructs.schwab.OptionChain;
import com.hm.schwab.datastructs.schwab.OptionContract;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Option chain viewer: calls and puts side by side per expiration, plus the expiration list endpoint.
 */
final class OptionChainPanel extends JPanel {
	private static final Color ITM = new Color(255, 248, 214);
	private static final Color STRIKE = new Color(232, 236, 242);
	private static final Color ATM = new Color(196, 214, 240);
	private static final String ANY = "(any)";

	record StrikeRow(double strike, String callKey, OptionContract call, String putKey, OptionContract put) { }

	private record ExpItem(String key, String date, int dte, int calls, int puts) {
		@Override
		public String toString() {
			return date + "   " + dte + "d   (" + Math.max(calls, puts) + " strikes)";
		}
	}

	private final AppContext ctx;
	private final JTextField symbol = Forms.field(8, "SPY", "Underlying symbol, e.g. SPY, AAPL, $SPX");
	private final JComboBox<ContractType> contractType = new JComboBox<>(ContractType.values());
	private final JTextField strikeCount = Forms.field(4, "20");
	private final JComboBox<Object> range = combo(RangeType.values());
	private final DateField fromDate = new DateField(10, "from yyyy-MM-dd", "Only expirations on or after this date", false);
	private final DateField toDate = new DateField(10, "to yyyy-MM-dd", "Only expirations on or before this date", false);
	private final JCheckBox underlyingQuote = new JCheckBox("Underlying quote", true);
	private final JComboBox<OptionStrategy> strategy = new JComboBox<>(OptionStrategy.values());
	private final JTextField interval = Forms.field(4, "", "Strike interval for spread strategies");
	private final JTextField strike = Forms.field(5, "", "Only this strike (whole number)");
	private final JTextField volatility = Forms.field(5, "", "Volatility for ANALYTICAL calculations");
	private final JTextField underlyingPrice = Forms.field(6, "", "Underlying price for ANALYTICAL calculations");
	private final JTextField interestRate = Forms.field(5, "", "Interest rate for ANALYTICAL calculations");
	private final JTextField daysToExpiration = Forms.field(4, "", "Days to expiration for ANALYTICAL calculations");
	private final JComboBox<Object> expMonth = combo(ExpirationMonth.values());
	private final JTextField optionType = Forms.field(4, "", "Option type, e.g. S (standard), NS (non-standard), ALL");
	private final JComboBox<Object> entitlement = combo(Entitlement.values());

	private final JLabel summary = new JLabel(" ");
	private final DefaultListModel<ExpItem> expListModel = new DefaultListModel<>();
	private final JList<ExpItem> expList = new JList<>(expListModel);
	private final ObjectTableModel<StrikeRow> model = new ObjectTableModel<>();
	private final JTable table;
	private final ObjectTableModel<Expiration> expirations = new ObjectTableModel<>();
	private final ResponseInspector inspector = new ResponseInspector();
	private final JTabbedPane tabs = new JTabbedPane();
	private int strikeColumn;
	private OptionChain chain;
	private double atmStrike = Double.NaN;

	OptionChainPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		symbol.setText("SPY");
		strikeCount.setText("20");
		strikeCount.setToolTipText("Number of strikes around the money (blank or 0 = all)");
		symbol.addActionListener(e -> load());
		strategy.setSelectedItem(OptionStrategy.SINGLE);
		contractType.setSelectedItem(ContractType.ALL);
		strategy.setToolTipText("SINGLE = individual contracts. ANALYTICAL lets you supply volatility, price, rate and days.");
		range.setToolTipText("ITM, NTM (near) or OTM contracts only");

		buildChainColumns();
		table = Tables.create(model);
		table.setCellSelectionEnabled(true);
		table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		table.setRowSorter(null);
		table.getTableHeader().setReorderingAllowed(false);
		Tables.setCellBackground(table, this::cellColor);
		DefaultTableCellRenderer strikeRenderer = new DefaultTableCellRenderer() {
			@Override
			public java.awt.Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
				super.getTableCellRendererComponent(t, v == null ? "" : Formats.price(((Number) v).doubleValue()), sel, focus, row, col);
				setHorizontalAlignment(SwingConstants.CENTER);
				setFont(getFont().deriveFont(Font.BOLD));
				if (!sel) {
					StrikeRow r = model.row(row);
					setBackground(r != null && r.strike() == atmStrike ? ATM : STRIKE);
					setForeground(Color.BLACK);
				}
				return this;
			}
		};
		table.getColumnModel().getColumn(strikeColumn).setCellRenderer(strikeRenderer);
		for (int i = 0; i < table.getColumnCount(); i++) {
			table.getColumnModel().getColumn(i).setPreferredWidth(i == strikeColumn ? 80 : 64);
		}
		table.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2) {
					revealCell(table.rowAtPoint(e.getPoint()), table.columnAtPoint(e.getPoint()));
				}
			}
		});

		expList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		expList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				showExpiration(expList.getSelectedValue());
			}
		});

		expirations.col("Expiration", Style.TEXT, x -> x.expirationDate)
				.col("Days", Style.INTEGER, x -> x.daysToExpiration)
				.col("Type", Style.TEXT, x -> x.expirationType)
				.col("Settlement", Style.TEXT, x -> x.settlementType)
				.col("Standard", Style.BOOL, x -> x.standard)
				.col("Roots", Style.TEXT, x -> x.optionRoots)
				.col("Description", Style.TEXT, x -> x.description);
		JTable expTable = Tables.create(expirations);
		Tables.onDoubleClick(expTable, row -> {
			Expiration x = expirations.row(row);
			if (x != null && x.expirationDate != null) {
				String d = x.expirationDate.length() >= 10 ? x.expirationDate.substring(0, 10) : x.expirationDate;
				fromDate.setText(d);
				toDate.setText(d);
				load();
			}
		});

		JPanel advanced = Forms.stack(
				Forms.row("Strategy:", strategy, "Interval:", interval, "Strike:", strike, "Exp. month:", expMonth,
						"Option type:", optionType, "Entitlement:", entitlement),
				Forms.row("Analytical \u2014 volatility:", volatility, "underlying price:", underlyingPrice,
						"interest rate:", interestRate, "days to exp.:", daysToExpiration));
		advanced.setBorder(BorderFactory.createTitledBorder("Advanced parameters"));
		advanced.setVisible(false);
		JToggleButton advancedToggle = new JToggleButton("Advanced \u25BE");
		advancedToggle.addActionListener(e -> {
			advanced.setVisible(advancedToggle.isSelected());
			revalidate();
		});

		JPanel form = Forms.stack(
				Forms.row("Symbol:", symbol, "Contracts:", contractType, "Strikes:", strikeCount, "Range:", range,
						"Expirations:", fromDate, toDate, underlyingQuote,
						Forms.button("Load Chain", "GET /chains (Enter)", this::load),
						Forms.button("Expirations", "GET /expirationchain for this symbol", this::loadExpirations), advancedToggle),
				advanced);

		JPanel actions = Forms.row(
				Forms.button("Quote selected", "Open the selected contracts in the Quotes tab", () -> withSelection(s -> ctx.nav().showQuotes(s))),
				Forms.button("Stream selected", "Subscribe to LEVELONE_OPTIONS for the selected contracts",
						() -> withSelection(s -> ctx.nav().showStreaming(Service.LEVELONE_OPTIONS, s))),
				Forms.button("Copy symbols", "Copy the selected contract symbols", () -> withSelection(JsonTreeView::copy)),
				Forms.button("Chart underlying", null, () -> ctx.nav().showChart(currentSymbol())),
				Forms.hint("  Select cells (calls left, puts right; strike = both). Double-click a cell to see the contract's JSON."));

		JPanel chainTab = new JPanel(new BorderLayout());
		JSplitPane chainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, Forms.titled("Expirations in response", new JScrollPane(expList)),
				Tables.fitOrScroll(table));
		chainSplit.setDividerLocation(230);
		chainTab.add(summary, BorderLayout.NORTH);
		chainTab.add(chainSplit, BorderLayout.CENTER);
		chainTab.add(actions, BorderLayout.SOUTH);
		summary.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		tabs.addTab("Chain", chainTab);
		tabs.addTab("Expiration list", new JScrollPane(expTable));
		tabs.setToolTipTextAt(1, "Results of the Expirations button. Double-click one to load its chain.");

		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabs, inspector);
		split.setResizeWeight(0.62);
		add(form, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	void show(String sym) {
		symbol.setText(sym);
		load();
	}

	private void buildChainColumns() {
		call("Vega", Style.GREEK, c -> c.vega);
		call("Theta", Style.GREEK, c -> c.theta);
		call("Gamma", Style.GREEK, c -> c.gamma);
		call("Delta", Style.GREEK, c -> c.delta);
		call("IV %", Style.PERCENT, c -> c.volatility);
		call("Open Int", Style.INTEGER, c -> c.openInterest);
		call("Volume", Style.INTEGER, c -> c.totalVolume);
		call("Change", Style.SIGNED, c -> c.netChange);
		call("Last", Style.PRICE, c -> c.lastPrice);
		call("Mark", Style.PRICE, c -> c.markPrice);
		call("Bid", Style.PRICE, c -> c.bidPrice);
		call("Ask", Style.PRICE, c -> c.askPrice);
		strikeColumn = model.getColumnCount();
		model.col("Strike", Style.PRICE, StrikeRow::strike, "Strike price (blue = closest to the underlying price)");
		put("Bid", Style.PRICE, c -> c.bidPrice);
		put("Ask", Style.PRICE, c -> c.askPrice);
		put("Mark", Style.PRICE, c -> c.markPrice);
		put("Last", Style.PRICE, c -> c.lastPrice);
		put("Change", Style.SIGNED, c -> c.netChange);
		put("Volume", Style.INTEGER, c -> c.totalVolume);
		put("Open Int", Style.INTEGER, c -> c.openInterest);
		put("IV %", Style.PERCENT, c -> c.volatility);
		put("Delta", Style.GREEK, c -> c.delta);
		put("Gamma", Style.GREEK, c -> c.gamma);
		put("Theta", Style.GREEK, c -> c.theta);
		put("Vega", Style.GREEK, c -> c.vega);
	}

	private void call(String name, Style style, Function<OptionContract, Object> f) {
		model.col(name, style, r -> r.call() == null ? null : f.apply(r.call()), "Call " + name);
	}

	private void put(String name, Style style, Function<OptionContract, Object> f) {
		model.col(name, style, r -> r.put() == null ? null : f.apply(r.put()), "Put " + name);
	}

	private Color cellColor(int row, int col) {
		StrikeRow r = model.row(row);
		if (r == null) {
			return null;
		}
		if (col < strikeColumn && r.call() != null && r.call().isInTheMoney) {
			return ITM;
		}
		if (col > strikeColumn && r.put() != null && r.put().isInTheMoney) {
			return ITM;
		}
		return null;
	}

	private String currentSymbol() {
		return chain != null && chain.symbol != null ? chain.symbol : symbol.getText().strip().toUpperCase();
	}

	private void load() {
		String sym = symbol.getText().strip().toUpperCase();
		if (sym.isEmpty()) {
			ctx.inputError("Enter an underlying symbol.");
			return;
		}
		OptionsChainQuery q = new OptionsChainQuery(sym);
		try {
			q.setContracttype((ContractType) contractType.getSelectedItem());
			Integer sc = Formats.parseInt(strikeCount.getText(), "Strikes");
			q.setStrikeCount(sc == null ? 0 : sc);
			q.setUnderlyingquote(underlyingQuote.isSelected());
			if (range.getSelectedItem() instanceof RangeType r) {
				q.setRange(r);
			}
			LocalDate from = Formats.parseDate(fromDate.getText(), "From date");
			LocalDate to = Formats.parseDate(toDate.getText(), "To date");
			if (from != null) {
				q.setFromDate(from);
			}
			if (to != null) {
				q.setToDate(to);
			}
			OptionStrategy st = (OptionStrategy) strategy.getSelectedItem();
			if (st != null && st != OptionStrategy.SINGLE) {
				q.setOptionstrategy(st);
			}
			setIfPresent(Formats.parseDouble(interval.getText(), "Interval"), q::setInterval);
			setIfPresent(Formats.parseDouble(strike.getText(), "Strike"), q::setStrike);
			setIfPresent(Formats.parseDouble(volatility.getText(), "Volatility"), q::setVolatility);
			setIfPresent(Formats.parseDouble(underlyingPrice.getText(), "Underlying price"), q::setUnderlyingPrice);
			setIfPresent(Formats.parseDouble(interestRate.getText(), "Interest rate"), q::setInterestRate);
			setIfPresent(Formats.parseInt(daysToExpiration.getText(), "Days to expiration"), q::setDaysToExpiration);
			if (expMonth.getSelectedItem() instanceof ExpirationMonth m) {
				q.setExpMonth(m);
			}
			if (!optionType.getText().isBlank()) {
				q.setOptionType(optionType.getText().strip());
			}
			if (entitlement.getSelectedItem() instanceof Entitlement en) {
				q.setEntitlement(en);
			}
		} catch (IllegalArgumentException e) {
			ctx.inputError(e.getMessage());
			return;
		}
		tabs.setSelectedIndex(0);
		ctx.run("Option chain for " + sym, api -> api.getOptionsChains(q), this::showChain, inspector);
	}

	private void loadExpirations() {
		String sym = symbol.getText().strip().toUpperCase();
		if (sym.isEmpty()) {
			ctx.inputError("Enter an underlying symbol.");
			return;
		}
		ctx.run("Option expirations for " + sym, api -> api.getOptionExpirations(sym), (ExpirationChain ec) -> {
			expirations.setRows(ec == null || ec.expirationList == null ? List.of() : ec.expirationList);
			tabs.setSelectedIndex(1);
		}, inspector);
	}

	private void showChain(OptionChain oc) {
		String previouslySelected = expList.getSelectedValue() == null ? null : expList.getSelectedValue().date();
		chain = oc;
		expListModel.clear();
		if (oc == null) {
			model.setRows(List.of());
			summary.setText("No chain returned.");
			return;
		}
		Set<String> keys = new TreeSet<>();
		if (oc.callExpDateMap != null) {
			keys.addAll(oc.callExpDateMap.keySet());
		}
		if (oc.putExpDateMap != null) {
			keys.addAll(oc.putExpDateMap.keySet());
		}
		int contracts = 0;
		int select = 0;
		for (String key : keys) {
			int calls = size(oc.callExpDateMap, key);
			int puts = size(oc.putExpDateMap, key);
			contracts += countContracts(oc.callExpDateMap, key) + countContracts(oc.putExpDateMap, key);
			int colon = key.indexOf(':');
			String date = colon < 0 ? key : key.substring(0, colon);
			int dte = colon < 0 ? -1 : parseIntOr(key.substring(colon + 1), -1);
			if (date.equals(previouslySelected)) {
				select = expListModel.size();
			}
			expListModel.addElement(new ExpItem(key, date, dte, calls, puts));
		}
		double under = oc.underlyingPrice;
		if (under <= 0 && oc.underlying != null) {
			under = oc.underlying.last;
		}
		StringBuilder sb = new StringBuilder("<html><b>").append(esc(oc.symbol)).append("</b>");
		if (oc.underlying != null) {
			sb.append("  ").append(esc(oc.underlying.description == null ? "" : oc.underlying.description))
					.append("  &nbsp; last <b>").append(Formats.price(oc.underlying.last)).append("</b>")
					.append("  bid ").append(Formats.price(oc.underlying.bid)).append(" / ask ").append(Formats.price(oc.underlying.ask))
					.append("  chg ").append(Formats.signed(oc.underlying.change)).append(" (").append(Formats.percent(oc.underlying.percentChange)).append(')');
		} else {
			sb.append("  &nbsp; underlying price <b>").append(Formats.price(under)).append("</b>");
		}
		sb.append("  &nbsp; status ").append(esc(String.valueOf(oc.status)))
				.append("  &nbsp; strategy ").append(esc(String.valueOf(oc.strategy)))
				.append("  &nbsp; volatility ").append(Formats.price(oc.volatility))
				.append("  &nbsp; delayed ").append(oc.isDelayed)
				.append("  &nbsp; ").append(keys.size()).append(" expirations, ").append(contracts).append(" contracts</html>");
		summary.setText(sb.toString());
		final double underlyingLast = under;
		atmStrike = Double.NaN;
		if (!expListModel.isEmpty()) {
			expList.setSelectedIndex(select);
			expList.ensureIndexIsVisible(select);
		} else {
			model.setRows(List.of());
			ctx.status.error("The chain contains no contracts (status " + oc.status + "). Check the parameters.");
		}
		updateAtm(underlyingLast);
	}

	private void showExpiration(ExpItem item) {
		if (item == null || chain == null) {
			model.setRows(List.of());
			return;
		}
		Map<String, List<OptionContract>> calls = chain.callExpDateMap == null ? null : chain.callExpDateMap.get(item.key());
		Map<String, List<OptionContract>> puts = chain.putExpDateMap == null ? null : chain.putExpDateMap.get(item.key());
		TreeMap<Double, String[]> strikes = new TreeMap<>();
		if (calls != null) {
			calls.keySet().forEach(k -> strikes.computeIfAbsent(parseDoubleOr(k), x -> new String[2])[0] = k);
		}
		if (puts != null) {
			puts.keySet().forEach(k -> strikes.computeIfAbsent(parseDoubleOr(k), x -> new String[2])[1] = k);
		}
		List<StrikeRow> rows = new ArrayList<>();
		for (Map.Entry<Double, String[]> e : strikes.entrySet()) {
			String ck = e.getValue()[0];
			String pk = e.getValue()[1];
			rows.add(new StrikeRow(e.getKey(), ck, first(calls, ck), pk, first(puts, pk)));
		}
		model.setRows(rows);
		double under = chain.underlyingPrice > 0 ? chain.underlyingPrice : chain.underlying == null ? Double.NaN : chain.underlying.last;
		updateAtm(under);
		if (!Double.isNaN(atmStrike)) {
			for (int i = 0; i < rows.size(); i++) {
				if (rows.get(i).strike() == atmStrike) {
					table.scrollRectToVisible(table.getCellRect(Math.min(rows.size() - 1, i + 6), strikeColumn, true));
					table.scrollRectToVisible(table.getCellRect(Math.max(0, i - 6), strikeColumn, true));
					break;
				}
			}
		}
	}

	private void updateAtm(double underlying) {
		atmStrike = Double.NaN;
		if (Double.isNaN(underlying) || underlying <= 0) {
			return;
		}
		double best = Double.MAX_VALUE;
		for (StrikeRow r : model.rows()) {
			double d = Math.abs(r.strike() - underlying);
			if (d < best) {
				best = d;
				atmStrike = r.strike();
			}
		}
		table.repaint();
	}

	private void revealCell(int viewRow, int viewCol) {
		if (viewRow < 0 || viewCol < 0) {
			return;
		}
		StrikeRow r = model.row(viewRow);
		ExpItem exp = expList.getSelectedValue();
		if (r == null || exp == null) {
			return;
		}
		int col = table.convertColumnIndexToModel(viewCol);
		boolean put = col > strikeColumn || (col == strikeColumn && r.call() == null);
		String strikeKey = put ? r.putKey() : r.callKey();
		if (strikeKey == null) {
			return;
		}
		inspector.parsedView().reveal(put ? "putExpDateMap" : "callExpDateMap", exp.key(), strikeKey, "0");
	}

	/** Collects the contract symbols of the selected cells and passes them comma-separated. */
	private void withSelection(java.util.function.Consumer<String> action) {
		Set<String> symbols = new LinkedHashSet<>();
		for (int viewRow : table.getSelectedRows()) {
			StrikeRow r = model.row(viewRow);
			if (r == null) {
				continue;
			}
			for (int viewCol : table.getSelectedColumns()) {
				int col = table.convertColumnIndexToModel(viewCol);
				if (col <= strikeColumn && r.call() != null && r.call().symbol != null) {
					symbols.add(r.call().symbol);
				}
				if (col >= strikeColumn && r.put() != null && r.put().symbol != null) {
					symbols.add(r.put().symbol);
				}
			}
		}
		if (symbols.isEmpty()) {
			ctx.inputError("Select one or more cells in the chain first (calls on the left, puts on the right).");
			return;
		}
		action.accept(String.join(", ", symbols));
	}

	private static OptionContract first(Map<String, List<OptionContract>> map, String key) {
		if (map == null || key == null) {
			return null;
		}
		List<OptionContract> list = map.get(key);
		return list == null || list.isEmpty() ? null : list.get(0);
	}

	private static int size(Map<String, Map<String, List<OptionContract>>> map, String key) {
		if (map == null || map.get(key) == null) {
			return 0;
		}
		return map.get(key).size();
	}

	private static int countContracts(Map<String, Map<String, List<OptionContract>>> map, String key) {
		if (map == null || map.get(key) == null) {
			return 0;
		}
		return map.get(key).values().stream().mapToInt(l -> l == null ? 0 : l.size()).sum();
	}

	private static <T> void setIfPresent(T value, java.util.function.Consumer<T> setter) {
		if (value != null) {
			setter.accept(value);
		}
	}

	private static JComboBox<Object> combo(Object[] values) {
		JComboBox<Object> c = new JComboBox<>();
		c.addItem(ANY);
		for (Object v : values) {
			c.addItem(v);
		}
		return c;
	}

	private static double parseDoubleOr(String s) {
		try {
			return Double.parseDouble(s);
		} catch (NumberFormatException e) {
			return Double.NaN;
		}
	}

	private static int parseIntOr(String s, int def) {
		try {
			return Integer.parseInt(s.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static String esc(String s) {
		return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
