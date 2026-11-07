package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Timer;

import com.fasterxml.jackson.databind.JsonNode;
import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.datastructs.query.marketdata.QuoteQuery;
import com.hm.schwab.datastructs.query.marketdata.SingleQuoteQuery;
import com.hm.schwab.datastructs.schwab.QuoteError;
import com.hm.schwab.datastructs.schwab.QuoteResponse;
import com.hm.schwab.datastructs.schwab.QuoteResponseObject;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Quotes for any mix of equities, ETFs, indexes ($SPX), options (OCC symbols), futures (/ES) and forex (EUR/USD).
 */
final class QuotesPanel extends JPanel {
	private static final String[] FIELD_GROUPS = { "quote", "fundamental", "extended", "reference", "regular" };

	record QuoteRow(String symbol, String type, QuoteResponseObject quote, JsonNode tree, String error) { }

	private final AppContext ctx;
	private final JTextField symbols = Forms.field(46, "AAPL, MSFT, $SPX, /ES, EUR/USD, SPY   251219C00600000",
			"Comma-separated symbols. Options use the 21-character OCC format (spaces are significant).");
	private final JCheckBox[] fieldBoxes = new JCheckBox[FIELD_GROUPS.length];
	private final JCheckBox indicative = new JCheckBox("Indicative");
	private final JCheckBox singleEndpoint = new JCheckBox("Single-symbol endpoint");
	private final JComboBox<String> refresh = new JComboBox<>(new String[] { "Off", "2 s", "5 s", "15 s", "60 s" });
	private final ObjectTableModel<QuoteRow> model = new ObjectTableModel<>();
	private final JTable table;
	private final ResponseInspector inspector = new ResponseInspector();
	private final Timer refreshTimer;
	private boolean inFlight;

	QuotesPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		symbols.setText("AAPL, MSFT, SPY, $SPX");
		symbols.addActionListener(e -> load());
		for (int i = 0; i < FIELD_GROUPS.length; i++) {
			fieldBoxes[i] = new JCheckBox(FIELD_GROUPS[i], i == 0 || i == 3);
			fieldBoxes[i].setToolTipText("Include the '" + FIELD_GROUPS[i] + "' block (fields parameter). None checked = server default.");
		}
		indicative.setToolTipText("Request indicative symbol quotes for ETFs (e.g. $ABC.IV)");
		singleEndpoint.setToolTipText("Use GET /{symbol}/quotes (only for a single symbol) instead of GET /quotes?symbols=");
		refresh.setToolTipText("Re-run the request periodically");

		model.col("Symbol", Style.TEXT, QuoteRow::symbol)
				.col("Type", Style.TEXT, QuoteRow::type)
				.col("Description", Style.TEXT, r -> Json.str(r.tree(), "/reference/description"))
				.col("Last", Style.PRICE, r -> safe(() -> r.quote().getLast()))
				.col("Bid", Style.PRICE, r -> safe(() -> r.quote().getBid()))
				.col("Ask", Style.PRICE, r -> safe(() -> r.quote().getAsk()))
				.col("Mark", Style.PRICE, r -> Json.num(r.tree(), "/quote/mark"))
				.col("Change", Style.SIGNED, r -> safe(() -> r.quote().getChange()))
				.col("% Change", Style.SIGNED_PERCENT, r -> Json.num(r.tree(), "/quote/netPercentChange"))
				.col("Volume", Style.INTEGER, r -> safe(() -> r.quote().getVolume()))
				.col("Open", Style.PRICE, r -> safe(() -> r.quote().getOpen()))
				.col("High", Style.PRICE, r -> safe(() -> r.quote().getHigh()))
				.col("Low", Style.PRICE, r -> safe(() -> r.quote().getLow()))
				.col("Prev Close", Style.PRICE, r -> safe(() -> r.quote().getClose()))
				.col("Quote Time", Style.TIME, r -> Json.num(r.tree(), "/quote/quoteTime"))
				.col("Error", Style.TEXT, QuoteRow::error);
		table = Tables.create(model);
		table.getColumnModel().getColumn(2).setPreferredWidth(200);
		Tables.onDoubleClick(table, row -> reveal(model.row(row)));
		table.setComponentPopupMenu(contextMenu());

		refreshTimer = new Timer(5000, e -> {
			if (!inFlight) {
				load();
			}
		});
		refresh.addActionListener(e -> updateRefresh());

		JPanel fieldsRow = Forms.row("Fields:");
		for (JCheckBox b : fieldBoxes) {
			fieldsRow.add(b);
		}
		fieldsRow.add(indicative);
		fieldsRow.add(singleEndpoint);
		JPanel form = Forms.stack(
				Forms.row("Symbols:", symbols, Forms.button("Get Quotes", "Request quotes (Enter)", this::load),
						Forms.button("Option Symbol\u2026", "Build an OCC option symbol and add it to the list", this::buildOptionSymbol),
						"Auto-refresh:", refresh),
				fieldsRow,
				Forms.row(Forms.hint("Double-click a row to find it in the parsed model. Right-click for chart, option chain and streaming.")));

		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), inspector);
		split.setResizeWeight(0.45);
		add(form, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	/** Called by other tabs. */
	void show(String symbolList) {
		symbols.setText(symbolList);
		load();
	}

	private void load() {
		List<String> list = parseSymbols(symbols.getText());
		if (list.isEmpty()) {
			ctx.inputError("Enter at least one symbol.");
			return;
		}
		String fields = selectedFields();
		boolean single = singleEndpoint.isSelected();
		if (single && list.size() != 1) {
			ctx.inputError("The single-symbol endpoint takes exactly one symbol (got " + list.size() + ").");
			return;
		}
		boolean ind = indicative.isSelected();
		inFlight = true;
		ctx.run("Quotes for " + String.join(",", list), api -> {
			if (single) {
				SingleQuoteQuery q = new SingleQuoteQuery(list.get(0));
				if (fields != null) {
					q.setFields(fields);
				}
				return api.getQuote(q);
			}
			QuoteQuery q = new QuoteQuery(String.join(",", list));
			if (fields != null) {
				q.setFields(fields);
			}
			q.setIndicative(ind);
			return api.getQuotes(q);
		}, this::showResponse, inspector, () -> inFlight = false);
	}

	private void showResponse(QuoteResponse response) {
		List<QuoteRow> rows = new ArrayList<>();
		if (response != null && response.quotes != null) {
			for (Map.Entry<String, QuoteResponseObject> e : response.quotes.entrySet()) {
				QuoteResponseObject q = e.getValue();
				if (q instanceof QuoteError err) {
					rows.add(new QuoteRow(e.getKey(), "ERROR", null, Json.toTree(q),
							"Invalid symbols: " + (err.invalidSymbols == null ? "?" : String.join(", ", err.invalidSymbols))));
				} else {
					rows.add(new QuoteRow(e.getKey(), q == null || q.assetMainType == null ? "" : q.assetMainType.toString(), q, Json.toTree(q), null));
				}
			}
		}
		model.setRows(rows);
		if (rows.isEmpty()) {
			ctx.status.error("The response contained no quotes. Check the symbols (and the Raw HTTP tab).");
		}
	}

	private void reveal(QuoteRow row) {
		if (row != null) {
			inspector.parsedView().reveal("quotes", row.symbol());
		}
	}

	private JPopupMenu contextMenu() {
		JPopupMenu menu = new JPopupMenu();
		menu.add(item("Price history chart", () -> withSelected(r -> ctx.nav().showChart(r.symbol()))));
		menu.add(item("Option chain", () -> withSelected(r -> ctx.nav().showOptionChain(underlying(r)))));
		menu.add(item("Stream level one", () -> withSelected(r -> ctx.nav().showStreaming(streamService(r), r.symbol()))));
		menu.addSeparator();
		menu.add(item("Find in parsed model", () -> withSelected(this::reveal)));
		menu.add(item("Copy symbol", () -> withSelected(r -> JsonTreeView.copy(r.symbol()))));
		return menu;
	}

	private void withSelected(java.util.function.Consumer<QuoteRow> action) {
		QuoteRow r = model.row(Tables.selectedModelRow(table));
		if (r != null) {
			action.accept(r);
		}
	}

	private static JMenuItem item(String label, Runnable action) {
		JMenuItem i = new JMenuItem(label);
		i.addActionListener(e -> action.run());
		return i;
	}

	private static String underlying(QuoteRow r) {
		String u = Json.str(r.tree(), "/reference/underlying");
		return "OPTION".equals(r.type()) && u != null ? u : r.symbol().trim();
	}

	private static Service streamService(QuoteRow r) {
		return switch (r.type()) {
			case "OPTION" -> Service.LEVELONE_OPTIONS;
			case "FUTURE" -> Service.LEVELONE_FUTURES;
			case "FUTURE_OPTION" -> Service.LEVELONE_FUTURES_OPTIONS;
			case "FOREX" -> Service.LEVELONE_FOREX;
			default -> Service.LEVELONE_EQUITIES;
		};
	}

	private void updateRefresh() {
		String sel = (String) refresh.getSelectedItem();
		if (sel == null || sel.equals("Off")) {
			refreshTimer.stop();
			return;
		}
		int seconds = Integer.parseInt(sel.replace(" s", ""));
		refreshTimer.setDelay(seconds * 1000);
		refreshTimer.setInitialDelay(seconds * 1000);
		refreshTimer.restart();
	}

	private String selectedFields() {
		List<String> f = new ArrayList<>();
		for (int i = 0; i < FIELD_GROUPS.length; i++) {
			if (fieldBoxes[i].isSelected()) {
				f.add(FIELD_GROUPS[i]);
			}
		}
		return f.isEmpty() ? null : String.join(",", f);
	}

	/**
	 * Splits on commas and newlines only: OCC option symbols contain significant spaces.
	 */
	static List<String> parseSymbols(String text) {
		Set<String> out = new LinkedHashSet<>();
		for (String s : text.split("[,\\n;]")) {
			String t = s.strip();
			if (!t.isEmpty()) {
				out.add(t.length() > 6 && t.matches("^[A-Za-z0-9.]{1,6}\\s+\\d{6}[CPcp]\\d{8}$") ? normalizeOcc(t) : t.toUpperCase());
			}
		}
		return new ArrayList<>(out);
	}

	/** Re-pads an OCC symbol whose spaces may have been collapsed when typed by hand. */
	private static String normalizeOcc(String t) {
		String[] parts = t.toUpperCase().split("\\s+");
		return String.format("%-6s%s", parts[0], parts[1]);
	}

	/** Builds an OCC option symbol: root padded to 6, yyMMdd, C/P, strike x1000 padded to 8 digits. */
	static String occSymbol(String underlying, LocalDate expiration, boolean call, double strike) {
		return String.format("%-6s%s%s%08d", underlying.trim().toUpperCase(), expiration.format(DateTimeFormatter.ofPattern("yyMMdd")),
				call ? "C" : "P", Math.round(strike * 1000));
	}

	private void buildOptionSymbol() {
		JTextField und = Forms.field(8, "SPY");
		JTextField exp = Forms.field(10, "yyyy-MM-dd", "Expiration date");
		JComboBox<String> cp = new JComboBox<>(new String[] { "Call", "Put" });
		JTextField strike = Forms.field(8, "", "Strike price, e.g. 580 or 12.5");
		JPanel form = Forms.stack(Forms.row("Underlying:", und), Forms.row("Expiration:", exp), Forms.row("Type:", cp), Forms.row("Strike:", strike),
				Forms.row(Forms.hint("Tip: the Option Chain tab can quote or stream contracts directly.")));
		int r = JOptionPane.showConfirmDialog(this, form, "Build OCC option symbol", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		if (r != JOptionPane.OK_OPTION) {
			return;
		}
		try {
			if (und.getText().isBlank()) {
				throw new IllegalArgumentException("Underlying is required");
			}
			LocalDate d = Formats.parseDate(exp.getText(), "Expiration");
			Double k = Formats.parseDouble(strike.getText(), "Strike");
			if (d == null || k == null) {
				throw new IllegalArgumentException("Expiration and strike are required");
			}
			String occ = occSymbol(und.getText(), d, cp.getSelectedIndex() == 0, k);
			String cur = symbols.getText().strip();
			symbols.setText(cur.isEmpty() ? occ : cur + ", " + occ);
			ctx.status.message("Added option symbol \"" + occ + "\"");
		} catch (IllegalArgumentException e) {
			ctx.inputError(e.getMessage());
		}
	}

	private static Number safe(Supplier<Number> s) {
		try {
			return s.get();
		} catch (RuntimeException e) {
			return null;
		}
	}
}
