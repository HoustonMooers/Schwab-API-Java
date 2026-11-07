package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Bottom status bar: last message, busy indicator, and HTTP counters.
 */
final class StatusBar extends JPanel {
	private static final Color ERROR = new Color(176, 0, 32);

	private final JLabel message = new JLabel("Ready");
	private final JProgressBar busy = new JProgressBar();
	private final JLabel traffic = new JLabel();
	private int running;

	StatusBar() {
		super(new BorderLayout(8, 0));
		setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
		busy.setIndeterminate(true);
		busy.setVisible(false);
		busy.setPreferredSize(new java.awt.Dimension(120, 14));
		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		right.add(busy);
		right.add(traffic);
		add(message, BorderLayout.CENTER);
		add(right, BorderLayout.EAST);
	}

	void bindTraffic(HttpTrafficLog log) {
		Runnable refresh = () -> traffic.setText("HTTP requests: " + log.lastSeq() + "   errors: " + log.errorCount());
		refresh.run();
		//coalesce updates; streaming-heavy sessions can produce many requests
		Timer timer = new Timer(500, e -> refresh.run());
		timer.start();
	}

	void begin(String what) {
		onEdt(() -> {
			running++;
			busy.setVisible(true);
			busy.setString(what);
			message.setForeground(null);
			message.setText(what + "...");
		});
	}

	void end() {
		onEdt(() -> {
			running = Math.max(0, running - 1);
			busy.setVisible(running > 0);
		});
	}

	void message(String text) {
		onEdt(() -> {
			message.setForeground(null);
			message.setText(text);
			message.setToolTipText(text);
		});
	}

	void error(String text) {
		onEdt(() -> {
			message.setForeground(ERROR);
			message.setText(text);
			message.setToolTipText(text);
		});
	}

	private static void onEdt(Runnable r) {
		if (SwingUtilities.isEventDispatchThread()) {
			r.run();
		} else {
			SwingUtilities.invokeLater(r);
		}
	}
}
