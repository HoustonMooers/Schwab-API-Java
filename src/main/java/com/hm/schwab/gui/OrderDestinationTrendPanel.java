package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.MouseEvent;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

import com.hm.schwab.datastructs.schwab.Enums.Status;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.util.SchwabDates;

/** Ranks destinations by their share of fully filled orders in each period. */
final class OrderDestinationTrendPanel extends JPanel {
	enum Interval {
		DAY("Daily", "uuuu-MM-dd"),
		WEEK("Weekly (Monday start)", "uuuu-MM-dd"),
		MONTH("Monthly", "uuuu-MM");

		final String label;
		final DateTimeFormatter format;

		Interval(String label, String pattern) {
			this.label = label;
			this.format = DateTimeFormatter.ofPattern(pattern);
		}

		LocalDate start(LocalDate date) {
			return switch (this) {
				case DAY -> date;
				case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
				case MONTH -> date.withDayOfMonth(1);
			};
		}
	}

	record RankedFill(String destination, int count, int total) {
		String percentage() {
			return Math.round(100.0 * count / total) + "%";
		}
	}

	record Period(LocalDate start, List<RankedFill> ranks) { }

	record History(Map<Interval, List<Period>> periods, List<String> destinations, int dated, int undated) {
		Interval intervalFor(int width, int dayWidth, int monthWidth) {
			for (Interval interval : Interval.values()) {
				int columnWidth = interval == Interval.MONTH ? monthWidth : dayWidth;
				if (periods.get(interval).size() <= width / columnWidth) {
					return interval;
				}
			}
			return Interval.MONTH;
		}
	}

	private final History history;
	private final JLabel summary = new JLabel();
	private final RankModel model = new RankModel();
	private final JTable table = new JTable(model) {
		@Override
		public String getToolTipText(MouseEvent e) {
			int row = rowAtPoint(e.getPoint()), column = columnAtPoint(e.getPoint());
			if (row >= 0 && column > 0 && getValueAt(row, column) instanceof RankedFill fill) {
				return String.format("Destination: %s (%,d of %,d fills)", fill.destination(), fill.count(), fill.total());
			}
			return null;
		}
	};
	private final JScrollPane scroll = new JScrollPane(table);
	private final GridLayout legendLayout = new GridLayout(0, 1, 8, 4);
	private final JPanel legend = new JPanel(legendLayout);
	private int legendEntryWidth;

	OrderDestinationTrendPanel(List<Order> orders) {
		super(new BorderLayout(0, 7));
		setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		history = summarize(orders);
		if (history.dated() == 0) {
			String message = history.undated() == 0 ? "No orders with status FILLED in the loaded results."
					: "The filled orders don't have usable close times.";
			add(new JLabel(message, SwingConstants.CENTER));
			return;
		}

		add(Forms.stack(summary, new JLabel("Share of filled orders by rank. Only periods with fills are shown.")), BorderLayout.NORTH);
		table.setRowSelectionAllowed(false);
		table.setFocusable(false);
		table.setRowHeight(Math.max(table.getRowHeight(), table.getFontMetrics(table.getFont()).getHeight() + 4));
		table.getTableHeader().setReorderingAllowed(false);
		table.getTableHeader().setResizingAllowed(false);
		table.setFillsViewportHeight(true);
		table.setToolTipText("");
		scroll.setBorder(null);
		add(scroll, BorderLayout.CENTER);

		Map<String, Color> colors = new HashMap<>();
		for (String destination : history.destinations()) {
			Color color = destinationColor(colors.size());
			colors.put(destination, color);
			JLabel entry = new JLabel("", SwingConstants.CENTER);
			entry.putClientProperty("html.disable", Boolean.TRUE);
			entry.setText(destination);
			entry.setOpaque(true);
			entry.setBackground(color);
			entry.setForeground(Color.BLACK);
			entry.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
			legend.add(entry);
			legendEntryWidth = Math.max(legendEntryWidth, entry.getPreferredSize().width);
		}
		add(Forms.stack(legend, new JLabel("Bucketed by close time in " + ZoneId.systemDefault() + ".")), BorderLayout.SOUTH);

		DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
					int row, int column) {
				RankedFill fill = value instanceof RankedFill ranked ? ranked : null;
				super.getTableCellRendererComponent(table, fill == null ? value : fill.percentage(), false, false, row, column);
				setBackground(fill == null ? table.getBackground() : colors.get(fill.destination()));
				setForeground(fill == null ? table.getForeground() : Color.BLACK);
				return this;
			}
		};
		renderer.setHorizontalAlignment(SwingConstants.CENTER);
		table.setDefaultRenderer(Object.class, renderer);
	}

	@Override
	public void doLayout() {
		if (history.dated() > 0) {
			int width = getWidth() - getInsets().left - getInsets().right;
			legendLayout.setColumns(Math.max(1, (width + legendLayout.getHgap()) / (legendEntryWidth + legendLayout.getHgap())));

			var metrics = table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
			int rankWidth = metrics.stringWidth("Rank") + 16;
			int dayWidth = metrics.stringWidth("0000-00-00") + 12;
			int monthWidth = metrics.stringWidth("0000-00") + 12;
			// Leave room for a scrollbar if there are more ranks than fit vertically.
			int periodSpace = width - rankWidth - scroll.getVerticalScrollBar().getPreferredSize().width;
			Interval interval = history.intervalFor(periodSpace, dayWidth, monthWidth);
			if (model.interval != interval) {
				model.setPeriods(interval, history.periods().get(interval));
				summary.setText(String.format("%s  \u00b7  %,d %s%s", interval.label, history.dated(),
						history.dated() == 1 ? "fill" : "fills", history.undated() == 0 ? ""
								: String.format("  \u00b7  %,d without a usable close time", history.undated())));
			}
			int periodWidth = interval == Interval.MONTH ? monthWidth : dayWidth;
			int resizeMode = model.periods.size() <= periodSpace / periodWidth
					? JTable.AUTO_RESIZE_ALL_COLUMNS : JTable.AUTO_RESIZE_OFF;
			if (table.getAutoResizeMode() != resizeMode) {
				table.setAutoResizeMode(resizeMode);
			}
			for (int i = 0; i < table.getColumnCount(); i++) {
				var column = table.getColumnModel().getColumn(i);
				int minWidth = i == 0 ? rankWidth : periodWidth;
				column.setMinWidth(minWidth);
				column.setPreferredWidth(minWidth);
				if (i == 0) {
					column.setMaxWidth(rankWidth);
				}
				if (resizeMode == JTable.AUTO_RESIZE_OFF) {
					column.setWidth(minWidth);
				}
			}
		}
		super.doLayout();
	}

	static History summarize(List<Order> orders) {
		Map<Interval, Map<LocalDate, Map<String, Integer>>> counts = new EnumMap<>(Interval.class);
		for (Interval interval : Interval.values()) {
			counts.put(interval, new TreeMap<>());
		}
		Map<String, Integer> overallFills = new HashMap<>();
		var chartedDestinations = new HashSet<String>();
		int dated = 0, undated = 0;
		for (Order order : orders) {
			if (order == null || order.status != Status.FILLED) {
				continue;
			}
			String name = OrderDestinationsPanel.destinationName(order);
			overallFills.merge(name, 1, Integer::sum);
			LocalDate date = closeDate(order.closeTime);
			if (date == null) {
				undated++;
				continue;
			}
			chartedDestinations.add(name);
			for (Interval interval : Interval.values()) {
				counts.get(interval).computeIfAbsent(interval.start(date), key -> new HashMap<>()).merge(name, 1, Integer::sum);
			}
			dated++;
		}

		Map<Interval, List<Period>> periods = new EnumMap<>(Interval.class);
		counts.forEach((interval, buckets) -> periods.put(interval, buckets.entrySet().stream().map(bucket -> {
			int total = bucket.getValue().values().stream().mapToInt(Integer::intValue).sum();
			List<RankedFill> ranks = bucket.getValue().entrySet().stream()
					.map(entry -> new RankedFill(entry.getKey(), entry.getValue(), total))
					.sorted(Comparator.comparingInt(RankedFill::count).reversed().thenComparing(RankedFill::destination))
					.toList();
			return new Period(bucket.getKey(), ranks);
		}).toList()));
		// Keep the legend limited to charted destinations, but rank by all loaded fills.
		List<String> destinations = chartedDestinations.stream()
				.sorted(Comparator.<String>comparingInt(overallFills::get).reversed().thenComparing(Comparator.naturalOrder()))
				.toList();
		return new History(Map.copyOf(periods), destinations, dated, undated);
	}

	private static LocalDate closeDate(String closeTime) {
		if (closeTime != null && !closeTime.isBlank()) {
			try {
				return SchwabDates.parseLocalDateTime(closeTime).toLocalDate();
			} catch (DateTimeException ignored) {
				// Don't use the entry date as a proxy for when the order filled.
			}
		}
		return null;
	}

	private static final Color[] COLORS = {new Color(0x7EB6F4), new Color(0xF8B476), new Color(0x75D8BD),
			new Color(0xC8A2F2), new Color(0xF68DA4), new Color(0xC5D77F), new Color(0x80DBEB)};

	private static Color destinationColor(int index) {
		return index < COLORS.length ? COLORS[index] : Color.getHSBColor((float) ((index * 0.618) % 1), 0.40f, 0.94f);
	}

	private static final class RankModel extends AbstractTableModel {
		private Interval interval;
		private List<Period> periods = List.of();
		private int rows;

		void setPeriods(Interval interval, List<Period> periods) {
			this.interval = interval;
			this.periods = periods;
			rows = periods.stream().mapToInt(period -> period.ranks().size()).max().orElse(0);
			fireTableStructureChanged();
		}

		@Override public int getRowCount() { return rows; }
		@Override public int getColumnCount() { return periods.size() + 1; }
		@Override public String getColumnName(int column) {
			return column == 0 ? "Rank" : interval.format.format(periods.get(column - 1).start());
		}
		@Override public Object getValueAt(int row, int column) {
			if (column == 0) {
				return row + 1;
			}
			List<RankedFill> ranks = periods.get(column - 1).ranks();
			return row < ranks.size() ? ranks.get(row) : null;
		}
	}
}
