package com.hm.schwab.gui;

import java.awt.BorderLayout;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;

import com.hm.schwab.datastructs.query.marketdata.Frequency;
import com.hm.schwab.datastructs.query.marketdata.MarketMoversQuery;
import com.hm.schwab.datastructs.query.marketdata.SortOrder;
import com.hm.schwab.datastructs.query.marketdata.SymbolID;
import com.hm.schwab.datastructs.schwab.Screener;
import com.hm.schwab.datastructs.schwab.Screeners;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Market movers (GET /movers/{index}).
 */
final class MarketMoversPanel extends JPanel {
	private static final String NONE = "(default)";

	private final AppContext ctx;
	private final JComboBox<SymbolID> index = new JComboBox<>(SymbolID.values());
	private final JComboBox<Object> sort = new JComboBox<>();
	private final JComboBox<Object> frequency = new JComboBox<>();
	private final ObjectTableModel<Screener> model = new ObjectTableModel<>();
	private final ResponseInspector inspector = new ResponseInspector();

	MarketMoversPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		index.setSelectedItem(SymbolID.SPX);
		index.setRenderer(labelRenderer());
		sort.addItem(NONE);
		for (SortOrder s : SortOrder.values()) {
			sort.addItem(s);
		}
		sort.setSelectedItem(SortOrder.VOLUME);
		frequency.addItem(NONE);
		for (Frequency f : Frequency.values()) {
			frequency.addItem(f);
		}
		frequency.setRenderer(labelRenderer());
		frequency.setToolTipText("Only movers whose change exceeds this frequency threshold (minutes)");

		model.col("Symbol", Style.TEXT, s -> s.symbol)
				.col("Description", Style.TEXT, s -> s.description)
				.col("Last", Style.PRICE, s -> s.last)
				.col("Change", Style.SIGNED, s -> s.change)
				.col("Direction", Style.TEXT, s -> s.direction)
				.col("Volume", Style.INTEGER, s -> s.totalVolume);
		JTable table = Tables.create(model);
		table.getColumnModel().getColumn(1).setPreferredWidth(260);
		Tables.onDoubleClick(table, row -> {
			Screener s = model.row(row);
			if (s != null && s.symbol != null) {
				ctx.nav().showQuotes(s.symbol);
			}
		});

		JPanel form = Forms.stack(Forms.row("Index:", index, "Sort:", sort, "Frequency:", frequency,
				Forms.button("Load Movers", "GET /movers", this::load),
				Forms.hint("  Double-click a row to quote it.")));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), inspector);
		split.setResizeWeight(0.5);
		add(form, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
	}

	private void load() {
		SymbolID id = (SymbolID) index.getSelectedItem();
		MarketMoversQuery q = new MarketMoversQuery(id);
		if (sort.getSelectedItem() instanceof SortOrder s) {
			q.setSort(s);
		}
		if (frequency.getSelectedItem() instanceof Frequency f) {
			q.setFrequency(f);
		}
		ctx.run("Movers for " + id.getLabel(), api -> api.getMarketMovers(q), (Screeners s) -> {
			model.setRows(s == null || s.screeners == null ? java.util.List.of() : s.screeners);
			if (model.getRowCount() == 0) {
				ctx.status.message("No movers returned (markets may be closed).");
			}
		}, inspector);
	}

	/** Shows enum label values (e.g. "$SPX", "5") next to their names. */
	private static javax.swing.ListCellRenderer<Object> labelRenderer() {
		javax.swing.DefaultListCellRenderer r = new javax.swing.DefaultListCellRenderer() {
			@Override
			public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int i, boolean sel, boolean focus) {
				String text = String.valueOf(value);
				if (value instanceof SymbolID s) {
					text = s.name() + "  (" + s.getLabel() + ")";
				} else if (value instanceof Frequency f) {
					text = f.getLabel();
				}
				return super.getListCellRendererComponent(list, text, i, sel, focus);
			}
		};
		return r;
	}
}
