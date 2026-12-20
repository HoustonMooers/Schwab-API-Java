package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Locale;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingConstants;

/** An editable date field with a small, dependency-free calendar. */
final class DateField extends JPanel {
	private final JTextField field;
	private final boolean allowsTime;

	DateField(int columns, String placeholder, String tooltip, boolean allowsTime) {
		super(new BorderLayout(3, 0));
		this.allowsTime = allowsTime;
		field = Forms.field(columns, placeholder, tooltip);
		JButton picker = Forms.button("Pick", "Pick a date: " + tooltip, this::showCalendar);
		picker.getAccessibleContext().setAccessibleName(picker.getToolTipText());
		add(field, BorderLayout.CENTER);
		add(picker, BorderLayout.EAST);
	}

	String getText() {
		return field.getText();
	}

	void setText(String text) {
		field.setText(text);
	}

	private void showCalendar() {
		String text = getText().trim();
		LocalDate selected = null;
		String timeSuffix = "";
		try {
			if (!text.isEmpty()) {
				selected = allowsTime ? Formats.parseDateTime(text, "Date", LocalTime.MIDNIGHT).toLocalDate()
						: Formats.parseDate(text, "Date");
				if (allowsTime) {
					int separator = Math.max(text.indexOf(' '), text.indexOf('T'));
					if (separator >= 0) {
						timeSuffix = text.substring(separator);
					}
				}
			}
		} catch (IllegalArgumentException ignored) {
			// Blank or invalid input opens on the current month without changing the field.
		}
		new CalendarPopup(selected, timeSuffix).show(this, 0, getHeight());
	}

	private final class CalendarPopup extends JPopupMenu {
		private final Locale locale = Locale.getDefault(Locale.Category.FORMAT);
		private final JLabel heading = new JLabel("", SwingConstants.CENTER);
		private final JPanel days = new JPanel(new GridLayout(7, 7));
		private final LocalDate selected;
		private final String timeSuffix;
		private YearMonth month;

		CalendarPopup(LocalDate selected, String timeSuffix) {
			this.selected = selected;
			this.timeSuffix = timeSuffix;
			month = YearMonth.from(selected == null ? LocalDate.now() : selected);
			JPanel content = new JPanel(new BorderLayout());
			JPanel header = new JPanel(new BorderLayout());
			header.add(Forms.button("<", "Previous month", () -> move(-1)), BorderLayout.WEST);
			header.add(heading, BorderLayout.CENTER);
			header.add(Forms.button(">", "Next month", () -> move(1)), BorderLayout.EAST);
			content.add(header, BorderLayout.NORTH);
			content.add(days, BorderLayout.CENTER);
			content.add(Forms.button("Today", "Select today's date", () -> choose(LocalDate.now())), BorderLayout.SOUTH);
			add(content);
			render();
		}

		private void move(int months) {
			month = month.plusMonths(months);
			render();
			pack();
		}

		private void render() {
			heading.setText(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)));
			days.removeAll();
			DayOfWeek first = WeekFields.of(locale).getFirstDayOfWeek();
			for (int i = 0; i < 7; i++) {
				days.add(new JLabel(first.plus(i).getDisplayName(TextStyle.SHORT, locale), SwingConstants.CENTER));
			}
			int offset = Math.floorMod(month.atDay(1).getDayOfWeek().getValue() - first.getValue(), 7);
			for (int i = 0; i < 42; i++) {
				int day = i - offset + 1;
				if (day < 1 || day > month.lengthOfMonth()) {
					days.add(new JLabel());
				} else {
					LocalDate date = month.atDay(day);
					JButton button = Forms.button(Integer.toString(day), date.toString(), () -> choose(date));
					button.setSelected(date.equals(selected));
					days.add(button);
				}
			}
			days.revalidate();
			days.repaint();
		}

		private void choose(LocalDate date) {
			setText(date + timeSuffix);
			setVisible(false);
			field.requestFocusInWindow();
		}
	}
}
