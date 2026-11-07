package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

import com.hm.schwab.gui.HttpTrafficLog.Exchange;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Every HTTP request the library made, with full request and response details.
 */
final class HttpLogPanel extends JPanel {
	private static final int MAX_ROWS = 500;
	private static final Color ERROR_BG = new Color(255, 225, 225);

	private final HttpTrafficLog log;
	private final ConcurrentLinkedQueue<Exchange> incoming = new ConcurrentLinkedQueue<>();
	private final ObjectTableModel<Exchange> model = new ObjectTableModel<>();
	private final JTable table;
	private final JTextField filter = Forms.field(24, "filter: path, status, method\u2026", "Case-insensitive text filter");
	private final JCheckBox errorsOnly = new JCheckBox("Errors only");
	private final JCheckBox autoscroll = new JCheckBox("Autoscroll", true);
	private final ExchangeView detail = new ExchangeView();

	HttpLogPanel(HttpTrafficLog log) {
		super(new BorderLayout());
		this.log = log;
		model.col("#", Style.INTEGER, Exchange::seq)
				.col("Time", Style.TEXT, e -> Formats.localTime(e.startEpochMs()))
				.col("Method", Style.TEXT, Exchange::method)
				.col("Path", Style.TEXT, Exchange::path)
				.col("Status", Style.TEXT, e -> e.error() != null && e.status() == 0 ? "error" : Integer.toString(e.status()))
				.col("ms", Style.INTEGER, Exchange::durationMs, "Round-trip time in milliseconds")
				.col("Size", Style.TEXT, e -> Formats.bytes(e.responseSize()), "Response body size")
				.col("Query", Style.TEXT, e -> {
					int q = e.url().indexOf('?');
					return q < 0 ? "" : e.url().substring(q + 1);
				});
		table = Tables.create(model);
		table.getColumnModel().getColumn(0).setPreferredWidth(40);
		table.getColumnModel().getColumn(3).setPreferredWidth(260);
		table.getColumnModel().getColumn(7).setPreferredWidth(360);
		Tables.setRowBackground(table, row -> {
			Exchange e = model.row(row);
			return e != null && !e.ok() ? ERROR_BG : null;
		});
		table.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				Exchange ex = model.row(Tables.selectedModelRow(table));
				if (ex != null) {
					detail.show(ex);
				}
			}
		});
		filter.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				applyFilter();
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				applyFilter();
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				applyFilter();
			}
		});
		errorsOnly.addActionListener(e -> applyFilter());

		JPanel top = Forms.row("Filter:", filter, errorsOnly, autoscroll, Forms.button("Clear", "Clear the log", this::clear),
				Forms.hint("  Every request made by the library is recorded here, including ones made by other tabs. The Authorization header is redacted."));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), detail);
		split.setResizeWeight(0.45);
		add(top, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);

		log.addListener(incoming::add);
		model.setRows(log.snapshot());
		new Timer(250, e -> drain()).start();
	}

	private void drain() {
		if (incoming.isEmpty()) {
			return;
		}
		List<Exchange> batch = new ArrayList<>();
		Exchange e;
		while ((e = incoming.poll()) != null) {
			batch.add(e);
		}
		List<Exchange> rows = model.rows();
		long lastSeq = rows.isEmpty() ? 0 : rows.get(rows.size() - 1).seq();
		batch.removeIf(x -> x.seq() <= lastSeq);
		if (batch.isEmpty()) {
			return;
		}
		int start = rows.size();
		rows.addAll(batch);
		model.fireTableRowsInserted(start, rows.size() - 1);
		int excess = rows.size() - MAX_ROWS;
		if (excess > 0) {
			rows.subList(0, excess).clear();
			model.fireTableRowsDeleted(0, excess - 1);
		}
		if (autoscroll.isSelected() && table.getRowCount() > 0) {
			table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true));
		}
	}

	private void applyFilter() {
		String text = filter.getText().strip().toLowerCase(Locale.ROOT);
		boolean errors = errorsOnly.isSelected();
		@SuppressWarnings("unchecked")
		TableRowSorter<TableModel> sorter = (TableRowSorter<TableModel>) table.getRowSorter();
		if (text.isEmpty() && !errors) {
			sorter.setRowFilter(null);
			return;
		}
		sorter.setRowFilter(new RowFilter<TableModel, Integer>() {
			@Override
			public boolean include(Entry<? extends TableModel, ? extends Integer> entry) {
				Exchange e = model.row(entry.getIdentifier());
				if (e == null || (errors && e.ok())) {
					return false;
				}
				return text.isEmpty() || (e.method() + " " + e.url() + " " + e.status() + " " + (e.error() == null ? "" : e.error()))
						.toLowerCase(Locale.ROOT).contains(text);
			}
		});
	}

	private void clear() {
		log.clear();
		incoming.clear();
		model.setRows(List.of());
		detail.show(null);
	}

	/** Selects the most recent exchange. */
	void selectLatest() {
		int n = table.getRowCount();
		if (n > 0) {
			table.setRowSelectionInterval(n - 1, n - 1);
			table.scrollRectToVisible(table.getCellRect(n - 1, 0, true));
		}
	}
}
