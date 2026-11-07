package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Debugging view attached to each tab. For the last request it shows:
 * <ul>
 * <li>the parsed Java model (as JSON, read from the model's fields),</li>
 * <li>the raw HTTP response(s) and request details,</li>
 * <li>fields present in the raw JSON that did not make it into the model (missing or ignored mappings).</li>
 * </ul>
 */
final class ResponseInspector extends JPanel {
	private static final Color ERROR_BG = new Color(253, 226, 226);
	private static final Color ERROR_FG = new Color(140, 0, 20);

	private final JLabel banner = new JLabel();
	private final JTabbedPane tabs = new JTabbedPane();
	private final JsonTreeView parsed = new JsonTreeView();
	private final ExchangeView exchangeView = new ExchangeView();
	private final JComboBox<ExchangeItem> exchangeCombo = new JComboBox<>();
	private final JLabel exchangeLabel = new JLabel();
	private final JTextArea unmapped = new JTextArea();
	private JsonNode parsedTree;

	private record ExchangeItem(int index, int total, HttpTrafficLog.Exchange exchange) {
		@Override
		public String toString() {
			return "#" + (index + 1) + "/" + total + "  " + exchange.summary();
		}
	}

	ResponseInspector() {
		super(new BorderLayout());
		banner.setOpaque(true);
		banner.setBackground(ERROR_BG);
		banner.setForeground(ERROR_FG);
		banner.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		banner.setVisible(false);

		unmapped.setEditable(false);
		unmapped.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

		JPanel http = new JPanel(new BorderLayout());
		JPanel pick = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		pick.add(exchangeLabel);
		pick.add(exchangeCombo);
		exchangeCombo.addActionListener(e -> onExchangeSelected());
		http.add(pick, BorderLayout.NORTH);
		http.add(exchangeView, BorderLayout.CENTER);

		tabs.addTab("Parsed model", parsed);
		tabs.addTab("Raw HTTP", http);
		tabs.addTab("Unmapped fields", new JScrollPane(unmapped));
		tabs.setToolTipTextAt(0, "The Java object returned by the library, serialized from its fields");
		tabs.setToolTipTextAt(1, "Exactly what Schwab returned");
		tabs.setToolTipTextAt(2, "JSON fields in the raw response that are absent from the parsed model");

		add(banner, BorderLayout.NORTH);
		add(tabs, BorderLayout.CENTER);
		parsed.clear("No request yet");
		setExchanges(List.of());
	}

	JsonTreeView parsedView() {
		return parsed;
	}

	void showLoading(String description) {
		banner.setVisible(false);
		parsed.clear(description + "...");
	}

	/** Shows a value that did not come from an HTTP request (e.g. streaming data). */
	void showValue(String rootName, Object value) {
		banner.setVisible(false);
		parsedTree = Json.toTree(value);
		parsed.setJson(parsedTree, rootName);
	}

	void show(String description, Object result, List<HttpTrafficLog.Exchange> exchanges, Throwable error) {
		if (error != null) {
			banner.setText("<html><b>" + escape(description) + " failed:</b> " + escape(Errors.describe(error)) + "</html>");
			banner.setToolTipText(Errors.describe(error));
			banner.setVisible(true);
		} else {
			banner.setVisible(false);
		}
		parsedTree = error == null ? Json.toTree(result) : null;
		if (parsedTree != null) {
			parsed.setJson(parsedTree, simpleName(result));
		} else {
			parsed.clear("No parsed result (" + Errors.describe(error) + ")");
		}
		setExchanges(exchanges);
		if (error != null && !exchanges.isEmpty()) {
			tabs.setSelectedIndex(1);
		} else if (tabs.getSelectedIndex() == 1 && error == null && exchanges.isEmpty()) {
			tabs.setSelectedIndex(0);
		}
	}

	private void setExchanges(List<HttpTrafficLog.Exchange> exchanges) {
		DefaultComboBoxModel<ExchangeItem> model = new DefaultComboBoxModel<>();
		for (int i = 0; i < exchanges.size(); i++) {
			model.addElement(new ExchangeItem(i, exchanges.size(), exchanges.get(i)));
		}
		exchangeCombo.setModel(model);
		exchangeCombo.setVisible(exchanges.size() > 1);
		exchangeLabel.setText(exchanges.isEmpty() ? "No HTTP requests were made (cached or local result)."
				: exchanges.size() == 1 ? "1 HTTP request" : exchanges.size() + " HTTP requests:");
		//prefer showing a failed exchange first, since that is usually what needs debugging
		int initial = 0;
		for (int i = 0; i < exchanges.size(); i++) {
			if (!exchanges.get(i).ok()) {
				initial = i;
				break;
			}
		}
		if (!exchanges.isEmpty()) {
			exchangeCombo.setSelectedIndex(initial);
		}
		onExchangeSelected();
	}

	private void onExchangeSelected() {
		ExchangeItem item = (ExchangeItem) exchangeCombo.getSelectedItem();
		exchangeView.show(item == null ? null : item.exchange());
		updateUnmapped(item);
	}

	private void updateUnmapped(ExchangeItem item) {
		if (item == null) {
			unmapped.setText("No HTTP response to compare.");
			return;
		}
		JsonNode raw = Json.parse(item.exchange().responseBody());
		if (raw == null) {
			unmapped.setText("The response body is not JSON; nothing to compare.");
			return;
		}
		if (parsedTree == null) {
			unmapped.setText("No parsed model to compare against (the request or parsing failed).");
			return;
		}
		unmapped.setText(FieldDiff.report(raw, parsedTree, item.total() > 1 ? "exchange #" + (item.index() + 1) + " of " + item.total() : null));
		unmapped.setCaretPosition(0);
	}

	private static String simpleName(Object o) {
		if (o == null) {
			return "null";
		}
		if (o instanceof List<?> l) {
			return "List[" + l.size() + "]" + (l.isEmpty() ? "" : "<" + l.get(0).getClass().getSimpleName() + ">");
		}
		if (o instanceof Map<?, ?> m) {
			return "Map[" + m.size() + "]";
		}
		return o.getClass().getSimpleName();
	}

	private static String escape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/**
	 * Compares the field paths of the raw JSON with those of the parsed model. Array indexes and
	 * map-like keys (symbols, dates, strikes, ...) are collapsed to {@code *} so each distinct field
	 * is reported once.
	 */
	static final class FieldDiff {
		private record Stats(int count, String example) { }

		private FieldDiff() { }

		static String report(JsonNode raw, JsonNode parsed, String note) {
			//the model may wrap the payload (e.g. QuoteResponse.quotes) or the payload may wrap the model
			List<String> labels = new ArrayList<>();
			List<JsonNode[]> pairs = new ArrayList<>();
			labels.add("raw root \u2194 model root");
			pairs.add(new JsonNode[] { raw, parsed });
			if (parsed.isObject() && parsed.size() == 1) {
				labels.add("raw root \u2194 model." + parsed.fieldNames().next());
				pairs.add(new JsonNode[] { raw, parsed.elements().next() });
			}
			if (raw.isObject() && raw.size() == 1) {
				JsonNode only = raw.elements().next();
				labels.add("raw." + raw.fieldNames().next() + " \u2194 model root");
				pairs.add(new JsonNode[] { only, parsed });
				if (only.isArray() && only.size() > 0) {
					labels.add("raw." + raw.fieldNames().next() + "[0] \u2194 model root");
					pairs.add(new JsonNode[] { only.get(0), parsed });
				}
			}

			Map<String, Stats> best = null;
			int bestIdx = 0;
			int bestRawCount = 0;
			for (int i = 0; i < pairs.size(); i++) {
				Map<String, Stats> rawPaths = paths(pairs.get(i)[0]);
				Map<String, Stats> modelPaths = paths(pairs.get(i)[1]);
				Map<String, Stats> missing = new TreeMap<>();
				rawPaths.forEach((p, s) -> {
					if (!modelPaths.containsKey(p)) {
						missing.put(p, s);
					}
				});
				//a candidate is only meaningful if at least something lines up
				boolean overlaps = rawPaths.size() > missing.size() || rawPaths.isEmpty();
				if (best == null || (overlaps && missing.size() < best.size())) {
					best = missing;
					bestIdx = i;
					bestRawCount = rawPaths.size();
				}
			}

			StringBuilder sb = new StringBuilder();
			sb.append("Compared ").append(labels.get(bestIdx));
			if (note != null) {
				sb.append(" (").append(note).append(')');
			}
			sb.append(".\n");
			sb.append(bestRawCount).append(" distinct non-null field path(s) in the raw response; ");
			if (best.isEmpty()) {
				sb.append("all of them are present in the parsed model.\n");
				return sb.toString();
			}
			sb.append(best.size()).append(" are missing from the parsed model.\n");
			sb.append("Missing fields usually mean the model class lacks a field, the name differs, or the field is transient/@JsonIgnore'd.\n");
			sb.append("Paths use * for array elements and map keys such as symbols, dates and strikes.\n\n");
			int width = Math.min(70, best.keySet().stream().mapToInt(String::length).max().orElse(10));
			sb.append(String.format("%-" + width + "s  %8s  %s%n", "PATH", "COUNT", "EXAMPLE VALUE"));
			for (Map.Entry<String, Stats> e : best.entrySet()) {
				sb.append(String.format("%-" + width + "s  %8d  %s%n", e.getKey(), e.getValue().count(), e.getValue().example()));
			}
			return sb.toString();
		}

		private static Map<String, Stats> paths(JsonNode node) {
			Map<String, Stats> out = new LinkedHashMap<>();
			walk(node, "$", out);
			return out;
		}

		private static void walk(JsonNode node, String path, Map<String, Stats> out) {
			if (node.isObject()) {
				for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext();) {
					Map.Entry<String, JsonNode> f = it.next();
					JsonNode v = f.getValue();
					if (v == null || v.isNull()) {
						continue;
					}
					String p = path + "." + normalize(f.getKey());
					Stats prev = out.get(p);
					out.put(p, new Stats(prev == null ? 1 : prev.count() + 1, prev != null ? prev.example() : example(v)));
					walk(v, p, out);
				}
			} else if (node.isArray()) {
				for (JsonNode element : node) {
					walk(element, path + "[*]", out);
				}
			}
		}

		private static String normalize(String key) {
			if (key.isEmpty()) {
				return "\"\"";
			}
			char c = key.charAt(0);
			return Character.isUpperCase(c) || Character.isDigit(c) || c == '$' || c == '/' ? "*" : key;
		}

		private static String example(JsonNode v) {
			if (v.isObject()) {
				return "{" + v.size() + " fields}";
			}
			if (v.isArray()) {
				return "[" + v.size() + " items]";
			}
			return Errors.abbreviate(v.toString(), 60);
		}
	}
}
