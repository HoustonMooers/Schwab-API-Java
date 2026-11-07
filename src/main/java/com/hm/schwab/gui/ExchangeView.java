package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;

/**
 * Shows one HTTP exchange: response body (as a JSON explorer), request details, and response headers.
 */
final class ExchangeView extends JPanel {
	private final JLabel summary = new JLabel(" ");
	private final JsonTreeView body = new JsonTreeView();
	private final JTextArea request = monospace();
	private final JTextArea responseHeaders = monospace();
	private final JButton copyCurl = new JButton("Copy cURL");
	private final JButton copyUrl = new JButton("Copy URL");
	private HttpTrafficLog.Exchange current;

	ExchangeView() {
		super(new BorderLayout());
		summary.setFont(summary.getFont().deriveFont(Font.BOLD));
		summary.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		copyCurl.setToolTipText("Copy as a curl command (token as $SCHWAB_TOKEN)");
		copyCurl.addActionListener(e -> {
			if (current != null) {
				JsonTreeView.copy(current.curl());
			}
		});
		copyUrl.addActionListener(e -> {
			if (current != null) {
				JsonTreeView.copy(current.url());
			}
		});
		JPanel top = new JPanel(new BorderLayout());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
		buttons.add(copyUrl);
		buttons.add(copyCurl);
		top.add(summary, BorderLayout.CENTER);
		top.add(buttons, BorderLayout.EAST);

		JTabbedPane tabs = new JTabbedPane();
		tabs.addTab("Response body", body);
		tabs.addTab("Request", new JScrollPane(request));
		tabs.addTab("Response headers", new JScrollPane(responseHeaders));
		add(top, BorderLayout.NORTH);
		add(tabs, BorderLayout.CENTER);
		show(null);
	}

	void show(HttpTrafficLog.Exchange ex) {
		current = ex;
		copyCurl.setEnabled(ex != null);
		copyUrl.setEnabled(ex != null);
		if (ex == null) {
			summary.setText("No HTTP exchange selected");
			body.clear("No exchange");
			request.setText("");
			responseHeaders.setText("");
			return;
		}
		summary.setText("<html>" + (ex.ok() ? "" : "<font color='#b00020'>") + escape(ex.summary()) + "</html>");
		if (ex.error() != null && ex.responseBody() == null) {
			body.setBody("Request failed before a response was received:\n\n" + ex.error(), "error");
		} else {
			body.setBody(ex.responseBody(), "response");
		}
		StringBuilder sb = new StringBuilder();
		sb.append(ex.method()).append(' ').append(ex.url()).append("\n\n");
		sb.append("Started:  ").append(Formats.localTime(ex.startEpochMs())).append(" (local)\n");
		sb.append("Duration: ").append(ex.durationMs()).append(" ms\n");
		sb.append("Status:   ").append(ex.status() < 0 ? "(none)" : ex.status()).append('\n');
		if (ex.error() != null) {
			sb.append("Error:    ").append(ex.error()).append('\n');
		}
		var params = ex.queryParameters();
		if (!params.isEmpty()) {
			sb.append("\nQuery parameters (decoded):\n");
			int width = params.stream().mapToInt(p -> p[0].length()).max().orElse(0);
			for (String[] p : params) {
				sb.append("  ").append(String.format("%-" + width + "s", p[0])).append(" = ").append(p[1]).append('\n');
			}
		}
		sb.append("\nRequest headers:\n").append(ex.requestHeaders().isEmpty() ? "  (none)\n" : indent(ex.requestHeaders()));
		if (ex.requestBody() != null && !ex.requestBody().isEmpty()) {
			var parsed = Json.parse(ex.requestBody());
			sb.append("\nRequest body:\n").append(parsed == null ? ex.requestBody() : Json.pretty(parsed)).append('\n');
		}
		sb.append("\ncURL:\n").append(ex.curl()).append('\n');
		request.setText(sb.toString());
		request.setCaretPosition(0);
		responseHeaders.setText(ex.responseHeaders());
		responseHeaders.setCaretPosition(0);
	}

	private static String indent(String s) {
		return "  " + s.strip().replace("\n", "\n  ") + "\n";
	}

	private static String escape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static JTextArea monospace() {
		JTextArea a = new JTextArea();
		a.setEditable(false);
		a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		return a;
	}
}
