package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.table.TableCellRenderer;

import com.hm.schwab.datastructs.schwab.Enums.Status;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.gui.ObjectTableModel.Style;

/** Destination charts for a snapshot of the rows in the Orders table. */
final class OrderDestinationsPanel extends JPanel {
	record Destination(String name, int total, int filled) {
		double filledPercent() {
			return 100.0 * filled / total;
		}
	}

	static void show(Component owner, List<Order> orders) {
		JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), "Order Destinations", Dialog.ModalityType.DOCUMENT_MODAL);
		dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		dialog.add(new OrderDestinationsPanel(orders), BorderLayout.CENTER);
		JButton close = Forms.button("Close", null, dialog::dispose);
		JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 10));
		footer.add(close);
		dialog.add(footer, BorderLayout.SOUTH);
		dialog.getRootPane().setDefaultButton(close);
		dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		dialog.pack();
		dialog.setMinimumSize(new Dimension(580, 390));
		dialog.setLocationRelativeTo(owner);
		dialog.setVisible(true);
	}

	OrderDestinationsPanel(List<Order> orders) {
		super(new BorderLayout(0, 12));
		setBorder(BorderFactory.createEmptyBorder(18, 20, 0, 20));
		setPreferredSize(new Dimension(800, 502));

		JLabel title = new JLabel("Where your orders were routed");
		title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 9f));
		JLabel subtitle = new JLabel("Based on the Destination column of the loaded orders. Each row counts once.");
		add(Forms.stack(title, subtitle), BorderLayout.NORTH);

		JTabbedPane tabs = new JTabbedPane();
		List<Destination> destinations = summarize(orders);
		tabs.addTab("By Destination", totalsChart(destinations));
		tabs.addTab("Fills Over Time", new OrderDestinationTrendPanel(orders));
		add(tabs, BorderLayout.CENTER);
	}

	private static JPanel totalsChart(List<Destination> destinations) {
		JPanel panel = new JPanel(new BorderLayout(0, 8));
		panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		if (destinations.isEmpty()) {
			panel.add(new JLabel("No orders were returned by the last load.", SwingConstants.CENTER));
			return panel;
		}

		int total = destinations.stream().mapToInt(Destination::total).sum();
		int filled = destinations.stream().mapToInt(Destination::filled).sum();
		JLabel summary = new JLabel(String.format("%,d total  \u00b7  %,d filled  \u00b7  %,d %s", total, filled,
				destinations.size(), destinations.size() == 1 ? "destination" : "destinations"));
		summary.setFont(summary.getFont().deriveFont(Font.BOLD));
		summary.setToolTipText("Filled means Schwab status FILLED. Partial fills are not counted as filled orders.");
		panel.add(summary, BorderLayout.NORTH);

		ObjectTableModel<Destination> model = new ObjectTableModel<Destination>()
				.col("Destination", Style.TEXT, Destination::name)
				.col("Total orders", Style.INTEGER, Destination::total)
				.col("Filled orders (%)", Style.PERCENT, Destination::filledPercent,
						"Orders with status FILLED as a percentage of all orders for this destination.");
		model.setRows(destinations);
		JTable chart = Tables.create(model);
		chart.setRowSorter(null);
		chart.getTableHeader().setReorderingAllowed(false);
		chart.setRowHeight(Math.max(35, chart.getRowHeight() + 8));
		chart.setShowGrid(false);
		chart.getColumnModel().getColumn(0).setPreferredWidth(180);
		int max = destinations.get(0).total();
		chart.getColumnModel().getColumn(1).setPreferredWidth(280);
		chart.getColumnModel().getColumn(1).setCellRenderer(new ValueBar(max, Style.INTEGER, new Color(0x2563EB), new Color(0x60A5FA)));
		chart.getColumnModel().getColumn(2).setPreferredWidth(280);
		chart.getColumnModel().getColumn(2).setCellRenderer(new ValueBar(100, Style.PERCENT, new Color(0x0F766E), new Color(0x2DD4BF)));
		panel.add(new JScrollPane(chart), BorderLayout.CENTER);
		return panel;
	}

	static List<Destination> summarize(List<Order> orders) {
		Map<String, Destination> counts = new HashMap<>();
		for (Order order : orders) {
			if (order == null) {
				continue;
			}
			String name = destinationName(order);
			counts.compute(name, (key, previous) -> new Destination(key, previous == null ? 1 : previous.total() + 1,
					(previous == null ? 0 : previous.filled()) + (order.status == Status.FILLED ? 1 : 0)));
		}
		return counts.values().stream()
				.sorted(Comparator.comparingInt(Destination::total).reversed().thenComparing(Destination::name))
				.toList();
	}

	static String destinationName(Order order) {
		String name = order.destinationLinkName;
		return name == null || name.isBlank() ? "Not reported" : name.strip();
	}

	private static final class ValueBar extends JPanel implements TableCellRenderer {
		private final JLabel value = new JLabel("", SwingConstants.RIGHT);
		private final int max;
		private final Style style;
		private final Color start;
		private final Color end;
		private double fraction;

		ValueBar(int max, Style style, Color start, Color end) {
			super(new BorderLayout());
			this.max = max;
			this.style = style;
			this.start = start;
			this.end = end;
			value.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
			value.setText(Tables.format(style, max));
			value.setPreferredSize(value.getPreferredSize());
			add(value, BorderLayout.EAST);
		}

		@Override
		public Component getTableCellRendererComponent(JTable table, Object cellValue, boolean selected, boolean focused, int row, int column) {
			fraction = ((Number) cellValue).doubleValue() / max;
			value.setText(Tables.format(style, cellValue));
			Component standard = table.getDefaultRenderer(Number.class)
					.getTableCellRendererComponent(table, cellValue, selected, focused, row, column);
			value.setForeground(standard.getForeground());
			setBackground(standard.getBackground());
			return this;
		}

		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			int x = 8, height = 12, y = (getHeight() - height) / 2;
			int width = value.getX() - x;
			if (width <= 0) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				Color text = value.getForeground();
				g2.setColor(new Color(text.getRed(), text.getGreen(), text.getBlue(), 32));
				g2.fillRoundRect(x, y, width, height, height, height);
				if (fraction > 0) {
					int length = Math.max(1, (int) Math.round(width * fraction));
					g2.setPaint(new GradientPaint(x, y, start, x + length, y, end));
					g2.fillRoundRect(x, y, length, height, height, height);
				}
			} finally {
				g2.dispose();
			}
		}
	}
}
