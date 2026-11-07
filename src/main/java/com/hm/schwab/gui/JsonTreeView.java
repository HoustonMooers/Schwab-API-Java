package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/**
 * Explorer for arbitrary JSON: a lazily-populated tree (handles large option chains), search,
 * path display, and a pretty-printed text view.
 */
final class JsonTreeView extends JPanel {
	private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
	private static final int MAX_MATCHES = 5000;
	private static final int MAX_VISITS = 750_000;

	/** A node in the tree; children are created on first access and cached so tree paths stay stable. */
	static final class Entry {
		final String segment;
		final boolean arrayIndex;
		final JsonNode node;
		final Entry parent;
		private List<Entry> children;

		Entry(String segment, boolean arrayIndex, JsonNode node, Entry parent) {
			this.segment = segment;
			this.arrayIndex = arrayIndex;
			this.node = node;
			this.parent = parent;
		}

		List<Entry> children() {
			if (children == null) {
				if (node.isObject()) {
					children = new ArrayList<>(node.size());
					for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext();) {
						Map.Entry<String, JsonNode> f = it.next();
						children.add(new Entry(f.getKey(), false, f.getValue(), this));
					}
				} else if (node.isArray()) {
					children = new ArrayList<>(node.size());
					for (int i = 0; i < node.size(); i++) {
						children.add(new Entry(Integer.toString(i), true, node.get(i), this));
					}
				} else {
					children = List.of();
				}
			}
			return children;
		}

		String path() {
			if (parent == null) {
				return "$";
			}
			String p = parent.path();
			if (arrayIndex) {
				return p + "[" + segment + "]";
			}
			return IDENTIFIER.matcher(segment).matches() ? p + "." + segment : p + "[\"" + segment + "\"]";
		}

		TreePath treePath() {
			List<Entry> chain = new ArrayList<>();
			for (Entry e = this; e != null; e = e.parent) {
				chain.add(0, e);
			}
			return new TreePath(chain.toArray());
		}

		String label() {
			return arrayIndex ? "[" + segment + "]" : segment;
		}

		@Override
		public String toString() {
			return label() + (node.isValueNode() ? ": " + node.asText() : "");
		}
	}

	private static final class Model implements TreeModel {
		private final Entry root;

		Model(Entry root) {
			this.root = root;
		}

		@Override public Object getRoot() { return root; }
		@Override public Object getChild(Object parent, int index) { return ((Entry) parent).children().get(index); }
		@Override public int getChildCount(Object parent) { return ((Entry) parent).children().size(); }
		@Override public boolean isLeaf(Object node) { JsonNode n = ((Entry) node).node; return !n.isContainerNode() || n.size() == 0; }
		@Override public void valueForPathChanged(TreePath path, Object newValue) { }
		@Override public int getIndexOfChild(Object parent, Object child) { return ((Entry) parent).children().indexOf(child); }
		@Override public void addTreeModelListener(TreeModelListener l) { }
		@Override public void removeTreeModelListener(TreeModelListener l) { }
	}

	private final JTree tree = new JTree(new Model(new Entry("(empty)", false, JsonNodeFactory.instance.nullNode(), null)));
	private final JTextArea text = new JTextArea();
	private final CardLayout cards = new CardLayout();
	private final JPanel cardPanel = new JPanel(cards);
	private final JTextField search = Forms.field(16, "Search keys/values", "Search keys and values (Enter = next match)");
	private final JLabel matchLabel = new JLabel(" ");
	private final JLabel pathLabel = new JLabel(" ");
	private final JToggleButton treeButton = new JToggleButton("Tree", true);
	private final JToggleButton textButton = new JToggleButton("Text");
	private Entry root;
	private boolean textStale = true;
	private String matchQuery;
	private List<Entry> matches = List.of();
	private int matchIndex = -1;

	JsonTreeView() {
		super(new BorderLayout());
		tree.setRootVisible(true);
		tree.setShowsRootHandles(true);
		tree.setLargeModel(true);
		tree.setRowHeight(0);
		tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
		tree.setCellRenderer(new Renderer());
		tree.addTreeSelectionListener(e -> {
			Entry sel = selected();
			pathLabel.setText(sel == null ? " " : sel.path() + "    (" + sel.node.getNodeType().name().toLowerCase() + ")");
		});

		text.setEditable(false);
		text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

		cardPanel.add(new JScrollPane(tree), "tree");
		cardPanel.add(new JScrollPane(text), "text");

		ButtonGroup g = new ButtonGroup();
		g.add(treeButton);
		g.add(textButton);
		treeButton.addActionListener(e -> showTree());
		textButton.addActionListener(e -> showText());

		search.addActionListener(e -> findNext(1));
		JButton next = small("\u25BC", "Next match", () -> findNext(1));
		JButton prev = small("\u25B2", "Previous match", () -> findNext(-1));
		JButton expand = small("Expand", "Expand the first few levels", this::expandSome);
		JButton collapse = small("Collapse", "Collapse all", this::collapseAll);
		JButton copyJson = small("Copy JSON", "Copy the selected node (or everything) as JSON", this::copyJson);
		JButton copyPath = small("Copy path", "Copy the JSON path of the selected node", () -> {
			Entry sel = selected();
			if (sel != null) {
				copy(sel.path());
			}
		});

		JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		toolbar.add(treeButton);
		toolbar.add(textButton);
		toolbar.add(new JLabel("  Find:"));
		toolbar.add(search);
		toolbar.add(prev);
		toolbar.add(next);
		toolbar.add(matchLabel);
		toolbar.add(expand);
		toolbar.add(collapse);
		toolbar.add(copyJson);
		toolbar.add(copyPath);

		pathLabel.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		pathLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));

		add(toolbar, BorderLayout.NORTH);
		add(cardPanel, BorderLayout.CENTER);
		add(pathLabel, BorderLayout.SOUTH);
	}

	/** Displays a JSON tree. */
	void setJson(JsonNode node, String rootName) {
		root = new Entry(rootName, false, node == null ? JsonNodeFactory.instance.nullNode() : node, null);
		tree.setModel(new Model(root));
		textStale = true;
		matchQuery = null;
		matches = List.of();
		matchLabel.setText(" ");
		pathLabel.setText(" ");
		if (root.node.isContainerNode() && root.node.size() <= 50) {
			tree.expandRow(0);
		}
		if (textButton.isSelected()) {
			showText();
		}
	}

	/** Displays an HTTP body: JSON is shown as a tree, anything else as text. */
	void setBody(String body, String rootName) {
		JsonNode parsed = Json.parse(body);
		if (parsed != null) {
			setJson(parsed, rootName);
			return;
		}
		setJson(JsonNodeFactory.instance.textNode(body == null ? "" : body), rootName);
		text.setText(body == null ? "" : body);
		text.setCaretPosition(0);
		textStale = false;
		textButton.setSelected(true);
		cards.show(cardPanel, "text");
	}

	void clear(String message) {
		setJson(JsonNodeFactory.instance.textNode(message), "(none)");
	}

	JsonNode json() {
		return root == null ? null : root.node;
	}

	/**
	 * Selects the node at the given path of field names / array indexes, expanding as needed.
	 * Stops at the deepest segment that exists.
	 */
	void reveal(String... segments) {
		if (root == null) {
			return;
		}
		Entry cur = root;
		for (String seg : segments) {
			Entry found = null;
			for (Entry child : cur.children()) {
				if (child.segment.equals(seg)) {
					found = child;
					break;
				}
			}
			if (found == null) {
				break;
			}
			cur = found;
		}
		select(cur);
		if (cur.node.isContainerNode()) {
			tree.expandPath(cur.treePath());
		}
	}

	private void select(Entry e) {
		TreePath path = e.treePath();
		if (path.getParentPath() != null) {
			tree.expandPath(path.getParentPath());
		}
		tree.setSelectionPath(path);
		tree.scrollPathToVisible(path);
	}

	private Entry selected() {
		TreePath p = tree.getSelectionPath();
		return p == null ? null : (Entry) p.getLastPathComponent();
	}

	private void showTree() {
		treeButton.setSelected(true);
		cards.show(cardPanel, "tree");
	}

	private void showText() {
		if (textStale && root != null) {
			text.setText(root.node.isTextual() ? root.node.asText() : Json.pretty(root.node));
			text.setCaretPosition(0);
			textStale = false;
		}
		textButton.setSelected(true);
		cards.show(cardPanel, "text");
	}

	private void findNext(int direction) {
		String q = search.getText().trim().toLowerCase();
		if (q.isEmpty() || root == null) {
			matchLabel.setText(" ");
			return;
		}
		if (!q.equals(matchQuery)) {
			matchQuery = q;
			matches = new ArrayList<>();
			collect(root, q, new int[] { 0 });
			matchIndex = -1;
		}
		if (matches.isEmpty()) {
			matchLabel.setText("no matches");
			return;
		}
		matchIndex = Math.floorMod(matchIndex + direction, matches.size());
		matchLabel.setText((matchIndex + 1) + "/" + matches.size() + (matches.size() >= MAX_MATCHES ? "+" : ""));
		showTree();
		select(matches.get(matchIndex));
	}

	private void collect(Entry e, String q, int[] visits) {
		if (matches.size() >= MAX_MATCHES || ++visits[0] > MAX_VISITS) {
			return;
		}
		if (e.parent != null && (e.segment.toLowerCase().contains(q) || (e.node.isValueNode() && e.node.asText().toLowerCase().contains(q)))) {
			matches.add(e);
		}
		for (Entry c : e.children()) {
			collect(c, q, visits);
		}
	}

	private void expandSome() {
		showTree();
		for (int i = 0; i < tree.getRowCount() && i < 3000; i++) {
			TreePath p = tree.getPathForRow(i);
			if (p.getPathCount() <= 3) {
				tree.expandRow(i);
			}
		}
	}

	private void collapseAll() {
		for (int i = tree.getRowCount() - 1; i > 0; i--) {
			tree.collapseRow(i);
		}
	}

	private void copyJson() {
		Entry sel = selected();
		JsonNode n = sel != null ? sel.node : root == null ? null : root.node;
		if (n != null) {
			copy(n.isValueNode() ? n.asText() : Json.pretty(n));
		}
	}

	static void copy(String s) {
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
	}

	private static JButton small(String label, String tip, Runnable action) {
		JButton b = new JButton(label);
		b.setToolTipText(tip);
		b.setMargin(new java.awt.Insets(1, 6, 1, 6));
		b.addActionListener(e -> action.run());
		return b;
	}

	/** Colors values by JSON type and annotates epoch-millisecond timestamps. */
	private static final class Renderer extends DefaultTreeCellRenderer {
		@Override
		public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean hasFocus) {
			super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
			if (value instanceof Entry e) {
				setText("<html><b>" + esc(e.label()) + "</b>" + describe(e) + "</html>");
			}
			return this;
		}

		private static String describe(Entry e) {
			JsonNode n = e.node;
			if (n.isObject()) {
				return " <font color='#808080'>{" + n.size() + "}" + preview(n) + "</font>";
			}
			if (n.isArray()) {
				return " <font color='#808080'>[" + n.size() + "]</font>";
			}
			if (n.isNull()) {
				return ": <font color='#808080'>null</font>";
			}
			if (n.isTextual()) {
				return ": <font color='#067d17'>\"" + esc(Errors.abbreviate(n.asText(), 200)) + "\"</font>";
			}
			if (n.isBoolean()) {
				return ": <font color='#871094'>" + n.asText() + "</font>";
			}
			if (n.isNumber()) {
				String s = ": <font color='#1750eb'>" + n.asText() + "</font>";
				String key = e.segment.toLowerCase();
				long v = n.asLong();
				if ((key.contains("time") || key.contains("date") || key.equals("timestamp")) && v > 100_000_000_000L && v < 10_000_000_000_000L) {
					s += " <font color='#808080'>(" + Formats.epochDateTime(v) + " ET)</font>";
				}
				return s;
			}
			return ": " + esc(n.asText());
		}

		private static String preview(JsonNode obj) {
			StringBuilder sb = new StringBuilder();
			int count = 0;
			for (Iterator<Map.Entry<String, JsonNode>> it = obj.fields(); it.hasNext() && count < 4;) {
				Map.Entry<String, JsonNode> f = it.next();
				if (f.getValue().isValueNode() && !f.getValue().isNull()) {
					sb.append(count == 0 ? "  " : ", ").append(f.getKey()).append('=').append(Errors.abbreviate(f.getValue().asText(), 24));
					count++;
				}
			}
			return esc(Errors.abbreviate(sb.toString(), 110));
		}

		private static String esc(String s) {
			return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
		}
	}
}
