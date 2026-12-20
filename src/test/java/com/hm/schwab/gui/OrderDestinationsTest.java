package com.hm.schwab.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.Test;

import com.hm.schwab.datastructs.schwab.Enums.Status;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.gui.ObjectTableModel.Style;
import com.hm.schwab.gui.OrderDestinationTrendPanel.Interval;
import com.hm.schwab.gui.OrderDestinationTrendPanel.RankedFill;
import com.hm.schwab.gui.OrderDestinationsPanel.Destination;

public class OrderDestinationsTest {
	@Test
	public void ranksByTotalEvenWhenFilledRankingDiffers() {
		Order partial = order("BATS", Status.CANCELED, "2025-01-08");
		partial.filledQuantity = 1.0;
		List<Order> orders = List.of(partial, order("NYSE", Status.FILLED, null), order("BATS", Status.FILLED, null),
				order("NYSE", Status.FILLED, null), order(" BATS ", null, null), order("ARCA", Status.WORKING, null));
		assertEquals(List.of(new Destination("BATS", 3, 1), new Destination("NYSE", 2, 2),
				new Destination("ARCA", 1, 0)), OrderDestinationsPanel.summarize(orders));
	}

	@Test
	public void includesMissingDestinationsAndSortsTiesByName() {
		List<Order> orders = List.of(order(null, Status.FILLED, null), order(" \t", Status.FILLED, null),
				order("BATS", Status.FILLED, null), order("BATS", Status.WORKING, null));
		assertEquals(List.of(new Destination("BATS", 2, 1), new Destination("Not reported", 2, 2)),
				OrderDestinationsPanel.summarize(orders));
		assertTrue(OrderDestinationsPanel.summarize(List.of()).isEmpty());
	}

	@Test
	public void dailyBucketsUseOnlyDatedFillsAndPerBucketDenominators() {
		Order unusableClose = order("NYSE", Status.FILLED, "bad timestamp");
		unusableClose.enteredTime = "2025-01-06";
		var trend = OrderDestinationTrendPanel.summarize(List.of(order("BATS", Status.FILLED, "2025-01-06T10:00:00"),
				order(null, Status.FILLED, "2025-01-06"), order("BATS", Status.FILLED, "2025-01-06"),
				order("NYSE", Status.FILLED, "2025-01-08"), order("BATS", Status.CANCELED, "2025-01-07"),
				unusableClose, order("BATS", Status.FILLED, null)));
		assertEquals(4, trend.dated());
		assertEquals(2, trend.undated());
		assertEquals(List.of("BATS", "NYSE", "Not reported"), trend.destinations());
		var daily = trend.periods().get(Interval.DAY);
		assertEquals(List.of(LocalDate.parse("2025-01-06"), LocalDate.parse("2025-01-08")),
				daily.stream().map(OrderDestinationTrendPanel.Period::start).toList());
		assertEquals(List.of(new RankedFill("BATS", 2, 3), new RankedFill("Not reported", 1, 3)), daily.get(0).ranks());
		assertEquals(List.of("67%", "33%"), daily.get(0).ranks().stream().map(RankedFill::percentage).toList());
		assertEquals(List.of(new RankedFill("NYSE", 1, 1)), daily.get(1).ranks());
	}

	@Test
	public void legendRanksChartedDestinationsByOverallFilledCount() {
		var history = OrderDestinationTrendPanel.summarize(List.of(order("BATS", Status.FILLED, "2025-01-06"),
				order("ARCA", Status.FILLED, "2025-01-06"), order("ARCA", Status.WORKING, null),
				order("NYSE", Status.FILLED, "2025-01-08"), order("NYSE", Status.FILLED, null),
				order("IEX", Status.FILLED, null)));
		assertEquals(List.of("NYSE", "ARCA", "BATS"), history.destinations());
	}

	@Test
	public void usesMondayAndFirstOfMonthAndSortsTiesByDestination() {
		var history = OrderDestinationTrendPanel.summarize(List.of(order("NYSE", Status.FILLED, "2025-01-08"),
				order("BATS", Status.FILLED, "2025-01-12"), order("NYSE", Status.FILLED, "2025-02-12")));
		assertEquals(Interval.DAY, history.intervalFor(240, 80, 55));
		assertEquals(Interval.WEEK, history.intervalFor(160, 80, 55));
		assertEquals(Interval.MONTH, history.intervalFor(110, 80, 55));
		var week = history.periods().get(Interval.WEEK).get(0);
		assertEquals(LocalDate.parse("2025-01-06"), week.start());
		assertEquals(List.of(new RankedFill("BATS", 1, 2), new RankedFill("NYSE", 1, 2)), week.ranks());
		assertEquals(List.of(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-02-01")),
				history.periods().get(Interval.MONTH).stream().map(OrderDestinationTrendPanel.Period::start).toList());
		assertEquals(0, OrderDestinationTrendPanel.summarize(List.of(order("BATS", Status.WORKING, "2025-01-01"))).dated());
	}

	@Test
	public void tableUsesMostDetailedIntervalThatFitsAfterResizing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			List<Order> orders = new ArrayList<>();
			for (int i = 0; i < 35; i++) {
				orders.add(order("BATS", Status.FILLED, LocalDate.parse("2025-01-06").plusDays(i).toString()));
			}
			var panel = new OrderDestinationTrendPanel(orders);
			JTable table = find(panel, JTable.class);
			panel.setSize(800, 400);
			layout(panel);
			assertEquals(6, table.getColumnCount()); // Rank plus five weeks.
			assertEquals("2025-01-06", table.getColumnName(1));
			panel.setSize(400, 400);
			layout(panel);
			assertEquals(3, table.getColumnCount()); // Rank plus two months.
			assertEquals("2025-01", table.getColumnName(1));
		});
	}

	@Test
	public void showsDestinationFillRatesAndRendersRankedPercentagesInTheirOwnTab() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var panel = new OrderDestinationsPanel(List.of(order("BATS", Status.FILLED, "2025-01-06"),
					order("BATS", Status.FILLED, "2025-01-06"), order("NYSE", Status.FILLED, "2025-01-06"),
					order("NYSE", Status.FILLED, "2025-01-07"), order("BATS", Status.WORKING, null),
					order("ARCA", Status.CANCELED, null)));
			JTabbedPane tabs = find(panel, JTabbedPane.class);
			assertEquals("By Destination", tabs.getTitleAt(0));
			JTable chart = find(tabs.getComponentAt(0), JTable.class);
			assertEquals(3, chart.getValueAt(0, 1));
			assertEquals("Filled orders (%)", chart.getColumnName(2));
			assertEquals(200.0 / 3, (Double) chart.getValueAt(0, 2), 0.0001);
			assertEquals(100.0, (Double) chart.getValueAt(1, 2), 0.0);
			assertEquals(0.0, (Double) chart.getValueAt(2, 2), 0.0);
			JLabel fillRate = find(chart.prepareRenderer(chart.getCellRenderer(0, 2), 0, 2), JLabel.class);
			assertEquals(Tables.format(Style.PERCENT, 200.0 / 3), fillRate.getText());
			assertEquals("Fills Over Time", tabs.getTitleAt(1));
			panel.setSize(panel.getPreferredSize());
			var graphics = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB).createGraphics();
			try {
				layout(panel);
				panel.paint(graphics);
				tabs.setSelectedIndex(1);
				layout(panel);
				panel.paint(graphics);
				JTable table = find(tabs.getSelectedComponent(), JTable.class);
				assertEquals("2025-01-06", table.getColumnName(1));
				assertEquals("2025-01-07", table.getColumnName(2));
				assertEquals(1, table.getValueAt(0, 0));
				assertNull(table.getValueAt(1, 2));
				JLabel leader = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);
				assertEquals("67%", leader.getText());
				var batsColor = leader.getBackground();
				var nyseColor = table.prepareRenderer(table.getCellRenderer(1, 1), 1, 1).getBackground();
				assertNotEquals(batsColor, nyseColor);
				assertEquals(nyseColor, table.prepareRenderer(table.getCellRenderer(0, 2), 0, 2).getBackground());
			} finally {
				graphics.dispose();
			}
		});
	}

	private static void layout(Container container) {
		container.doLayout();
		for (Component child : container.getComponents()) {
			if (child instanceof Container nested) {
				layout(nested);
			}
		}
	}

	private static <T extends Component> T find(Component component, Class<T> type) {
		if (type.isInstance(component)) {
			return type.cast(component);
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				T match = find(child, type);
				if (match != null) {
					return match;
				}
			}
		}
		return null;
	}

	private static Order order(String destination, Status status, String closeTime) {
		Order order = new Order();
		order.destinationLinkName = destination;
		order.status = status;
		order.closeTime = closeTime;
		return order;
	}
}
