package com.hm.schwab.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.swing.table.AbstractTableModel;

/**
 * Table model over a list of objects with declaratively defined, styled columns.
 */
final class ObjectTableModel<T> extends AbstractTableModel {
	enum Style {
		TEXT, PRICE, GREEK, PERCENT, SIGNED, SIGNED_PERCENT, INTEGER, COMPACT, TIME, DATE, BOOL;

		boolean numeric() {
			return this != TEXT && this != BOOL;
		}
	}

	record Column<T>(String name, Style style, Function<T, ?> getter, String tooltip) { }

	private final List<Column<T>> columns = new ArrayList<>();
	private List<T> rows = new ArrayList<>();

	ObjectTableModel<T> col(String name, Style style, Function<T, ?> getter) {
		return col(name, style, getter, null);
	}

	ObjectTableModel<T> col(String name, Style style, Function<T, ?> getter, String tooltip) {
		columns.add(new Column<>(name, style, getter, tooltip));
		return this;
	}

	void setRows(List<? extends T> newRows) {
		rows = new ArrayList<>(newRows);
		fireTableDataChanged();
	}

	List<T> rows() {
		return rows;
	}

	T row(int modelRow) {
		return modelRow >= 0 && modelRow < rows.size() ? rows.get(modelRow) : null;
	}

	Column<T> column(int index) {
		return columns.get(index);
	}

	@Override
	public int getRowCount() {
		return rows.size();
	}

	@Override
	public int getColumnCount() {
		return columns.size();
	}

	@Override
	public String getColumnName(int column) {
		return columns.get(column).name();
	}

	@Override
	public Class<?> getColumnClass(int column) {
		Style s = columns.get(column).style();
		if (s == Style.BOOL) {
			return Boolean.class;
		}
		return s.numeric() ? Number.class : String.class;
	}

	@Override
	public Object getValueAt(int rowIndex, int columnIndex) {
		try {
			Object v = columns.get(columnIndex).getter().apply(rows.get(rowIndex));
			if (columns.get(columnIndex).style() == Style.TEXT && v != null && !(v instanceof String)) {
				return String.valueOf(v);
			}
			return v;
		} catch (RuntimeException e) {
			//a model getter that throws (e.g. unboxing a null) should not break rendering of the whole table
			return null;
		}
	}
}
