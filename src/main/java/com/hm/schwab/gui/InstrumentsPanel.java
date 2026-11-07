package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;

import com.hm.schwab.datastructs.query.marketdata.InstrumentSearchQuery;
import com.hm.schwab.datastructs.query.marketdata.Projection;
import com.hm.schwab.datastructs.schwab.FundamentalInst;
import com.hm.schwab.datastructs.schwab.Instrument;
import com.hm.schwab.datastructs.schwab.InstrumentResponse;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Instrument search (GET /instruments) and CUSIP lookup (GET /instruments/{cusip}).
 */
final class InstrumentsPanel extends JPanel {
	private final AppContext ctx;
	private final JTextField search = Forms.field(24, "AAPL,MSFT  or  AA.*  or  Apple", "Symbols, regex or description depending on the projection");
	private final JComboBox<Projection> projection = new JComboBox<>(Projection.values());
	private final JTextField cusip = Forms.field(11, "037833100", "9-character CUSIP");
	private final ObjectTableModel<Instrument> model = new ObjectTableModel<>();
	private final ResponseInspector inspector = new ResponseInspector();

	InstrumentsPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		search.setText("AAPL,MSFT");
		search.addActionListener(e -> searchInstruments());
		cusip.addActionListener(e -> lookupCusip());
		projection.setSelectedItem(Projection.Fundamental);
		projection.setRenderer(new javax.swing.DefaultListCellRenderer() {
			@Override
			public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int i, boolean sel, boolean focus) {
				Object text = value instanceof Projection p ? p.getLabel() : value;
				return super.getListCellRendererComponent(list, text, i, sel, focus);
			}
		});

		model.col("Symbol", Style.TEXT, i -> i.symbol)
				.col("Description", Style.TEXT, i -> i.description)
				.col("Exchange", Style.TEXT, i -> i.exchange)
				.col("Asset Type", Style.TEXT, i -> i.assetType)
				.col("CUSIP", Style.TEXT, i -> i.cusip)
				.col("P/E", Style.PRICE, i -> f(i, x -> x.peRatio))
				.col("EPS", Style.PRICE, i -> f(i, x -> x.eps))
				.col("Div Yield %", Style.PRICE, i -> f(i, x -> x.dividendYield))
				.col("52w High", Style.PRICE, i -> f(i, x -> x.high52))
				.col("52w Low", Style.PRICE, i -> f(i, x -> x.low52))
				.col("Market Cap (M)", Style.COMPACT, i -> f(i, x -> x.marketCap))
				.col("Beta", Style.GREEK, i -> f(i, x -> x.beta))
				.col("Avg 10d Vol", Style.INTEGER, i -> f(i, x -> x.avg10DaysVolume));
		JTable table = Tables.create(model);
		table.getColumnModel().getColumn(1).setPreferredWidth(240);
		Tables.onDoubleClick(table, row -> {
			Instrument i = model.row(row);
			if (i != null) {
				inspector.parsedView().reveal("instruments", Integer.toString(row), "fundamental");
			}
		});

		JPanel form = Forms.stack(
				Forms.row("Search:", search, "Projection:", projection, Forms.button("Search", "GET /instruments (Enter)", this::searchInstruments),
						"   CUSIP:", cusip, Forms.button("Lookup", "GET /instruments/{cusip}", this::lookupCusip)),
				Forms.row(Forms.hint("symbol-search: exact symbols \u2022 symbol-regex: e.g. AA.* \u2022 desc-search / desc-regex: by description "
						+ "\u2022 fundamental: symbol plus fundamentals. Double-click a row to see its fundamentals.")));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), inspector);
		split.setResizeWeight(0.45);
		add(form, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	private void searchInstruments() {
		String text = search.getText().strip();
		if (text.isEmpty()) {
			ctx.inputError("Enter a symbol, pattern or description.");
			return;
		}
		Projection p = (Projection) projection.getSelectedItem();
		ctx.run("Instrument search (" + p.getLabel() + ")", api -> api.getInstruments(new InstrumentSearchQuery(text, p)),
				(InstrumentResponse r) -> model.setRows(r == null || r.instruments == null ? List.of() : r.instruments), inspector);
	}

	private void lookupCusip() {
		String c = cusip.getText().strip();
		if (c.isEmpty()) {
			ctx.inputError("Enter a CUSIP.");
			return;
		}
		ctx.run("CUSIP " + c, api -> api.getInstrumentByCUSIP(c), (Instrument i) -> model.setRows(i == null ? List.of() : List.of(i)), inspector);
	}

	private static Object f(Instrument i, java.util.function.Function<FundamentalInst, Object> getter) {
		return i.fundamental == null ? null : getter.apply(i.fundamental);
	}
}
