package com.hm.schwab.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Comparator;
import java.util.function.IntFunction;

import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableRowSorter;

import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Factory for sortable, styled tables backed by {@link ObjectTableModel}.
 */
final class Tables {
	static final Color POSITIVE = new Color(0, 128, 60);
	static final Color NEGATIVE = new Color(190, 20, 40);
	private static final String ROW_BACKGROUND = "schwab.rowBackground";

	private static final Comparator<Object> NUMERIC = (a, b) -> {
		double x = a instanceof Number n ? n.doubleValue() : Double.NEGATIVE_INFINITY;
		double y = b instanceof Number n ? n.doubleValue() : Double.NEGATIVE_INFINITY;
		return Double.compare(x, y);
	};

	private Tables() { }

	static <T> JTable create(ObjectTableModel<T> model) {
		JTable table = new JTable(model) {
			@Override
			protected JTableHeader createDefaultTableHeader() {
				return new JTableHeader(columnModel) {
					@Override
					public String getToolTipText(MouseEvent e) {
						int col = columnAtPoint(e.getPoint());
						if (col < 0) {
							return null;
						}
						var c = model.column(convertColumnIndexToModel(col));
						return c.tooltip() != null ? c.tooltip() : c.name();
					}
				};
			}
		};
		table.setAutoCreateRowSorter(false);
		TableRowSorter<ObjectTableModel<T>> sorter = new TableRowSorter<>(model);
		for (int i = 0; i < model.getColumnCount(); i++) {
			if (model.column(i).style().numeric()) {
				sorter.setComparator(i, NUMERIC);
			}
		}
		table.setRowSorter(sorter);
		table.setFillsViewportHeight(true);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
		Renderer renderer = new Renderer(model);
		table.setDefaultRenderer(Number.class, renderer);
		table.setDefaultRenderer(String.class, renderer);
		table.setDefaultRenderer(Object.class, renderer);
		return table;
	}

	/** Provides a background color for a cell (model indexes); null means the default. */
	@FunctionalInterface
	interface CellColor {
		Color at(int modelRow, int modelColumn);
	}

	/** Sets a per-row background color provider (by model row index); return null for the default. */
	static void setRowBackground(JTable table, IntFunction<Color> background) {
		setCellBackground(table, (r, c) -> background.apply(r));
	}

	static void setCellBackground(JTable table, CellColor background) {
		table.putClientProperty(ROW_BACKGROUND, background);
	}

	/** Invokes the action with the model row index on double-click. */
	static void onDoubleClick(JTable table, java.util.function.IntConsumer action) {
		table.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1) {
					int viewRow = table.rowAtPoint(e.getPoint());
					if (viewRow >= 0) {
						action.accept(table.convertRowIndexToModel(viewRow));
					}
				}
			}
		});
	}

	/**
	 * Wraps the table in a scroll pane that stretches columns to fill the viewport when there is room and
	 * scrolls horizontally (keeping preferred widths) when there is not.
	 */
	static JScrollPane fitOrScroll(JTable table) {
		JScrollPane scroll = new JScrollPane(table);
		scroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
			@Override
			public void componentResized(java.awt.event.ComponentEvent e) {
				int preferred = 0;
				for (int i = 0; i < table.getColumnCount(); i++) {
					preferred += table.getColumnModel().getColumn(i).getPreferredWidth();
				}
				table.setAutoResizeMode(preferred > scroll.getViewport().getWidth() ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
			}
		});
		return scroll;
	}

	/** Returns the model index of the selected row, or -1. */
	static int selectedModelRow(JTable table) {
		int v = table.getSelectedRow();
		return v < 0 ? -1 : table.convertRowIndexToModel(v);
	}

	static String format(Style style, Object value) {
		if (value == null) {
			return "";
		}
		if (!(value instanceof Number n)) {
			return String.valueOf(value);
		}
		double d = n.doubleValue();
		return switch (style) {
			case PRICE -> Formats.price(d);
			case GREEK -> Formats.greek(d);
			case PERCENT -> Double.isNaN(d) ? "" : Formats.price(d) + "%";
			case SIGNED -> Formats.signed(d);
			case SIGNED_PERCENT -> Formats.percent(d);
			case INTEGER -> Formats.integer(d);
			case COMPACT -> Formats.compact(d);
			case TIME -> Formats.epochDateTime(n.longValue());
			case DATE -> Formats.epochDate(n.longValue());
			default -> String.valueOf(value);
		};
	}

	private static final class Renderer extends DefaultTableCellRenderer {
		private final ObjectTableModel<?> model;

		Renderer(ObjectTableModel<?> model) {
			this.model = model;
		}

		@Override
		@SuppressWarnings("unchecked")
		public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
			int modelCol = table.convertColumnIndexToModel(column);
			Style style = model.column(modelCol).style();
			super.getTableCellRendererComponent(table, format(style, value), isSelected, hasFocus, row, column);
			setHorizontalAlignment(style.numeric() ? SwingConstants.RIGHT : SwingConstants.LEFT);
			setToolTipText(value == null ? null : String.valueOf(value));
			if (!isSelected) {
				Color fg = table.getForeground();
				if ((style == Style.SIGNED || style == Style.SIGNED_PERCENT) && value instanceof Number n) {
					double d = n.doubleValue();
					fg = d > 0 ? POSITIVE : d < 0 ? NEGATIVE : fg;
				}
				setForeground(fg);
				Color bg = null;
				Object provider = table.getClientProperty(ROW_BACKGROUND);
				if (provider instanceof CellColor f) {
					bg = f.at(table.convertRowIndexToModel(row), modelCol);
				}
				//plain Color (not a UIResource) so Nimbus does not substitute its own alternating colors
				Color base = new Color(table.getBackground().getRGB());
				setBackground(bg != null ? bg : row % 2 == 0 ? base : alternate(base));
			}
			return this;
		}

		private static Color alternate(Color c) {
			return new Color(Math.max(0, c.getRed() - 10), Math.max(0, c.getGreen() - 8), Math.max(0, c.getBlue() - 4));
		}
	}
}
