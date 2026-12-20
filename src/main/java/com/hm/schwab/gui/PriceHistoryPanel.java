package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;

import com.hm.schwab.datastructs.query.marketdata.FrequencyType;
import com.hm.schwab.datastructs.query.marketdata.HistoricalDataQuery;
import com.hm.schwab.datastructs.query.marketdata.PeriodType;
import com.hm.schwab.datastructs.schwab.Candle;
import com.hm.schwab.datastructs.schwab.CandleList;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Price history (candles) with a chart, a candle table and the response inspector.
 */
final class PriceHistoryPanel extends JPanel {
	private record Preset(String label, PeriodType periodType, Integer period, FrequencyType frequencyType, int frequency) {
		@Override
		public String toString() {
			return label;
		}
	}

	private static final Preset CUSTOM = new Preset("Custom", null, null, null, 0);
	private static final Preset[] PRESETS = {
			new Preset("1 day, 1 min", PeriodType.day, 1, FrequencyType.minute, 1),
			new Preset("1 day, 5 min", PeriodType.day, 1, FrequencyType.minute, 5),
			new Preset("5 days, 5 min", PeriodType.day, 5, FrequencyType.minute, 5),
			new Preset("10 days, 30 min", PeriodType.day, 10, FrequencyType.minute, 30),
			new Preset("1 month, daily", PeriodType.month, 1, FrequencyType.daily, 1),
			new Preset("3 months, daily", PeriodType.month, 3, FrequencyType.daily, 1),
			new Preset("6 months, daily", PeriodType.month, 6, FrequencyType.daily, 1),
			new Preset("YTD, daily", PeriodType.ytd, 1, FrequencyType.daily, 1),
			new Preset("1 year, daily", PeriodType.year, 1, FrequencyType.daily, 1),
			new Preset("5 years, weekly", PeriodType.year, 5, FrequencyType.weekly, 1),
			new Preset("20 years, monthly", PeriodType.year, 20, FrequencyType.monthly, 1),
			CUSTOM };

	private final AppContext ctx;
	private final JTextField symbol = Forms.field(10, "AAPL", "Symbol: equity, ETF, index ($SPX) or future (/ES)");
	private final JComboBox<Preset> preset = new JComboBox<>(PRESETS);
	private final JComboBox<PeriodType> periodType = new JComboBox<>(PeriodType.values());
	private final JTextField period = Forms.field(3, "", "Number of periods; leave blank to omit (useful with start/end dates)");
	private final JComboBox<FrequencyType> frequencyType = new JComboBox<>(FrequencyType.values());
	private final JTextField frequency = Forms.field(3, "", "Frequency: minute = 1, 5, 10, 15, 30; otherwise 1");
	private final DateField start = new DateField(14, "start yyyy-MM-dd [HH:mm]", "Optional start date (overrides the period)", true);
	private final DateField end = new DateField(14, "end yyyy-MM-dd [HH:mm]", "Optional end date", true);
	private final JCheckBox extended = new JCheckBox("Extended hours");
	private final JCheckBox previousClose = new JCheckBox("Previous close", true);
	private final CandleChartPanel chart = new CandleChartPanel();
	private final ObjectTableModel<Candle> candles = new ObjectTableModel<>();
	private final ResponseInspector inspector = new ResponseInspector();
	private final JLabel summary = new JLabel(" ");
	private final JTabbedPane tabs = new JTabbedPane();
	private boolean applyingPreset;

	PriceHistoryPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		symbol.setText("AAPL");
		symbol.addActionListener(e -> load());
		preset.setSelectedIndex(6);
		preset.addActionListener(e -> applyPreset());
		java.awt.event.ActionListener toCustom = e -> {
			if (!applyingPreset) {
				preset.setSelectedItem(CUSTOM);
			}
		};
		periodType.addActionListener(toCustom);
		frequencyType.addActionListener(toCustom);
		applyPreset();
		javax.swing.event.DocumentListener docToCustom = new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { toCustom.actionPerformed(null); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { toCustom.actionPerformed(null); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
		};
		period.getDocument().addDocumentListener(docToCustom);
		frequency.getDocument().addDocumentListener(docToCustom);
		extended.setToolTipText("needExtendedHoursData");
		previousClose.setToolTipText("needPreviousClose");

		candles.col("Time (ET)", Style.TIME, c -> c.datetime)
				.col("Open", Style.PRICE, c -> c.open)
				.col("High", Style.PRICE, c -> c.high)
				.col("Low", Style.PRICE, c -> c.low)
				.col("Close", Style.PRICE, c -> c.close)
				.col("Volume", Style.INTEGER, c -> c.volume)
				.col("Range", Style.PRICE, c -> c.high - c.low)
				.col("Change", Style.SIGNED, c -> c.close - c.open);
		JTable table = Tables.create(candles);

		JToggleButton line = new JToggleButton("Line");
		line.setToolTipText("Toggle between candles and a close-price line");
		line.addActionListener(e -> chart.setMode(line.isSelected() ? CandleChartPanel.Mode.LINE : CandleChartPanel.Mode.CANDLES));
		JCheckBox vol = new JCheckBox("Volume", true);
		vol.addActionListener(e -> chart.setShowVolume(vol.isSelected()));
		JCheckBox sma = new JCheckBox("SMA 20/50", true);
		sma.addActionListener(e -> chart.setShowSma(sma.isSelected()));
		JCheckBox prev = new JCheckBox("Prev close line", true);
		prev.addActionListener(e -> chart.setShowPreviousClose(prev.isSelected()));

		JPanel chartTab = new JPanel(new BorderLayout());
		chartTab.add(Forms.row(line, vol, sma, prev, Forms.button("Reset zoom", "Show all candles (or double-click the chart)", chart::resetView),
				Forms.hint("  Wheel = zoom, drag = pan, double-click = reset")), BorderLayout.NORTH);
		chartTab.add(chart, BorderLayout.CENTER);
		chartTab.add(summary, BorderLayout.SOUTH);
		summary.setBorder(javax.swing.BorderFactory.createEmptyBorder(3, 8, 3, 8));

		tabs.addTab("Chart", chartTab);
		tabs.addTab("Candles", new JScrollPane(table));
		tabs.addTab("Inspector", inspector);

		JPanel form = Forms.stack(
				Forms.row("Symbol:", symbol, "Preset:", preset, Forms.button("Load", "Request price history (Enter)", this::load)),
				Forms.row("Period type:", periodType, "Period:", period, "Frequency type:", frequencyType, "Frequency:", frequency,
						start, end, extended, previousClose),
				Forms.row(Forms.hint("Valid combinations: day \u2192 minute; month \u2192 daily/weekly; year \u2192 daily/weekly/monthly; ytd \u2192 daily/weekly. "
						+ "Invalid ones return HTTP 400 (see the Inspector tab).")));
		add(form, BorderLayout.NORTH);
		add(tabs, BorderLayout.CENTER);
	}

	void show(String sym) {
		symbol.setText(sym);
		load();
	}

	private void applyPreset() {
		Preset p = (Preset) preset.getSelectedItem();
		if (p == null || p == CUSTOM) {
			return;
		}
		applyingPreset = true;
		try {
			periodType.setSelectedItem(p.periodType());
			period.setText(p.period() == null ? "" : p.period().toString());
			frequencyType.setSelectedItem(p.frequencyType());
			frequency.setText(Integer.toString(p.frequency()));
		} finally {
			applyingPreset = false;
		}
	}

	private void load() {
		String sym = symbol.getText().strip().toUpperCase();
		if (sym.isEmpty()) {
			ctx.inputError("Enter a symbol.");
			return;
		}
		HistoricalDataQuery query;
		try {
			Integer per = Formats.parseInt(period.getText(), "Period");
			Integer freq = Formats.parseInt(frequency.getText(), "Frequency");
			if (freq == null) {
				throw new IllegalArgumentException("Frequency is required");
			}
			PeriodType pt = (PeriodType) periodType.getSelectedItem();
			FrequencyType ft = (FrequencyType) frequencyType.getSelectedItem();
			query = per == null ? new HistoricalDataQuery(sym, pt, ft, freq) : new HistoricalDataQuery(sym, pt, per, ft, freq);
			LocalDateTime s = Formats.parseDateTime(start.getText(), "Start", LocalTime.MIDNIGHT);
			LocalDateTime e = Formats.parseDateTime(end.getText(), "End", LocalTime.of(23, 59, 59));
			if (s != null) {
				query.setStartDate(s);
			}
			if (e != null) {
				query.setEndDate(e);
			}
			query.setExtended(extended.isSelected());
			query.setIncludepreviousclose(previousClose.isSelected());
		} catch (IllegalArgumentException ex) {
			ctx.inputError(ex.getMessage());
			return;
		}
		HistoricalDataQuery q = query;
		ctx.run("Price history for " + sym, api -> api.getHistoricalData(q), this::showData, inspector);
	}

	private void showData(CandleList list) {
		List<Candle> data = list == null || list.candles == null ? List.of() : list.candles;
		String sym = list == null || list.symbol == null ? symbol.getText().strip().toUpperCase() : list.symbol;
		double prevClose = list == null ? Double.NaN : list.previousClose;
		chart.setData(sym + "  \u2022  " + preset.getSelectedItem(), data, prevClose);
		candles.setRows(data);
		if (data.isEmpty()) {
			summary.setText("No candles returned" + (list != null && list.empty ? " (response flagged empty=true)" : "") + ".");
			tabs.setSelectedIndex(2);
			return;
		}
		Candle first = data.get(0);
		Candle last = data.get(data.size() - 1);
		double hi = data.stream().mapToDouble(c -> c.high).max().orElse(Double.NaN);
		double lo = data.stream().mapToDouble(c -> c.low).min().orElse(Double.NaN);
		double base = prevClose > 0 ? prevClose : first.open;
		summary.setText(String.format("%d candles   %s \u2192 %s   last %s   change %s (%s)   high %s   low %s%s",
				data.size(), Formats.epochDateTime(first.datetime), Formats.epochDateTime(last.datetime), Formats.price(last.close),
				Formats.signed(last.close - base), Formats.percent((last.close - base) / base * 100),
				Formats.price(hi), Formats.price(lo), prevClose > 0 ? "   prev close " + Formats.price(prevClose) : ""));
		if (tabs.getSelectedIndex() == 2) {
			tabs.setSelectedIndex(0);
		}
	}
}
