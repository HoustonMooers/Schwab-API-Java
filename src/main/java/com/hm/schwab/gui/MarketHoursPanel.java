package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;

import com.hm.schwab.datastructs.query.marketdata.Market;
import com.hm.schwab.datastructs.query.marketdata.MarketHoursQuery;
import com.hm.schwab.datastructs.schwab.Hours;
import com.hm.schwab.datastructs.schwab.Interval;
import com.hm.schwab.datastructs.schwab.MarketHours;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Market hours (GET /markets/{market}). "All markets" issues one request per market.
 */
final class MarketHoursPanel extends JPanel {
	private static final String ALL = "All markets";

	record HoursRow(String market, String product, Hours hours) { }

	private final AppContext ctx;
	private final JComboBox<Object> market = new JComboBox<>();
	private final JTextField date = Forms.field(10, "today", "Date (yyyy-MM-dd); blank = today");
	private final ObjectTableModel<HoursRow> model = new ObjectTableModel<>();
	private final ResponseInspector inspector = new ResponseInspector();

	MarketHoursPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		market.addItem(ALL);
		for (Market m : Market.values()) {
			market.addItem(m);
		}
		model.col("Market", Style.TEXT, HoursRow::market)
				.col("Product", Style.TEXT, HoursRow::product)
				.col("Name", Style.TEXT, r -> r.hours().productName)
				.col("Date", Style.TEXT, r -> r.hours().date)
				.col("Open", Style.BOOL, r -> r.hours().isOpen)
				.col("Pre-market", Style.TEXT, r -> session(r.hours(), "preMarket"))
				.col("Regular", Style.TEXT, r -> session(r.hours(), "regularMarket"))
				.col("Post-market", Style.TEXT, r -> session(r.hours(), "postMarket"))
				.col("Exchange", Style.TEXT, r -> r.hours().exchange)
				.col("Category", Style.TEXT, r -> r.hours().category);
		JTable table = Tables.create(model);
		Tables.onDoubleClick(table, row -> {
			HoursRow r = model.row(row);
			if (r != null) {
				inspector.parsedView().reveal(r.market(), r.product());
			}
		});
		JPanel form = Forms.stack(Forms.row("Market:", market, "Date:", date,
				Forms.button("Load Hours", "GET /markets", this::load),
				Forms.hint("  Times are shown in the exchange's local time as returned by Schwab.")));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), inspector);
		split.setResizeWeight(0.45);
		add(form, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	private void load() {
		LocalDate d;
		try {
			d = Formats.parseDate(date.getText(), "Date");
		} catch (IllegalArgumentException e) {
			ctx.inputError(e.getMessage());
			return;
		}
		Object sel = market.getSelectedItem();
		List<Market> markets = sel instanceof Market m ? List.of(m) : List.of(Market.values());
		ctx.run("Market hours (" + sel + ")", api -> {
			MarketHours merged = new MarketHours();
			for (Market m : markets) {
				MarketHours h = api.getMarketHours(d == null ? new MarketHoursQuery(m) : new MarketHoursQuery(m, d));
				if (h == null) {
					continue;
				}
				merged.equity = h.equity != null ? h.equity : merged.equity;
				merged.option = h.option != null ? h.option : merged.option;
				merged.bond = h.bond != null ? h.bond : merged.bond;
				merged.future = h.future != null ? h.future : merged.future;
				merged.forex = h.forex != null ? h.forex : merged.forex;
			}
			return merged;
		}, this::showHours, inspector);
	}

	private void showHours(MarketHours mh) {
		List<HoursRow> rows = new ArrayList<>();
		add(rows, "equity", mh.equity);
		add(rows, "option", mh.option);
		add(rows, "bond", mh.bond);
		add(rows, "future", mh.future);
		add(rows, "forex", mh.forex);
		model.setRows(rows);
	}

	private static void add(List<HoursRow> rows, String market, Map<String, Hours> map) {
		if (map != null) {
			map.forEach((k, v) -> {
				if (v != null) {
					rows.add(new HoursRow(market, k, v));
				}
			});
		}
	}

	private static String session(Hours h, String key) {
		if (h.sessionHours == null || h.sessionHours.get(key) == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (Interval i : h.sessionHours.get(key)) {
			if (sb.length() > 0) {
				sb.append(", ");
			}
			sb.append(time(i.start)).append('\u2013').append(time(i.end));
		}
		return sb.toString();
	}

	private static String time(String iso) {
		//e.g. 2025-01-17T09:30:00-05:00 -> 09:30
		return iso != null && iso.length() >= 16 && iso.charAt(10) == 'T' ? iso.substring(11, 16) : String.valueOf(iso);
	}
}
