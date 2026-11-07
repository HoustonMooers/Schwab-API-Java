package com.hm.schwab.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * Small helpers for building compact forms.
 */
final class Forms {
	private Forms() { }

	/** A left-aligned row of components with labels. Strings become labels. */
	static JPanel row(Object... items) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3));
		for (Object o : items) {
			p.add(o instanceof String s ? new JLabel(s) : (Component) o);
		}
		return p;
	}

	/** Stacks rows vertically. */
	static JPanel stack(JComponent... rows) {
		JPanel p = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.anchor = GridBagConstraints.WEST;
		c.insets = new Insets(0, 0, 0, 0);
		for (JComponent r : rows) {
			p.add(r, c);
		}
		return p;
	}

	static JPanel titled(String title, JComponent content) {
		JPanel p = new JPanel(new java.awt.BorderLayout());
		p.setBorder(BorderFactory.createTitledBorder(title));
		p.add(content);
		return p;
	}

	/** A text field that shows grey placeholder text while empty. */
	static JTextField field(int columns, String placeholder, String tooltip) {
		JTextField f = new JTextField(columns) {
			@Override
			protected void paintComponent(java.awt.Graphics g) {
				super.paintComponent(g);
				if (getText().isEmpty() && placeholder != null && !placeholder.isEmpty()) {
					java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
					g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
					g2.setColor(new java.awt.Color(150, 150, 150));
					Insets in = getInsets();
					java.awt.FontMetrics fm = g2.getFontMetrics();
					int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
					g2.drawString(placeholder, in.left + 2, y);
					g2.dispose();
				}
			}
		};
		f.setToolTipText(tooltip == null ? placeholder : tooltip);
		return f;
	}

	static JTextField field(int columns, String initial) {
		JTextField f = new JTextField(initial, columns);
		return f;
	}

	static JButton button(String label, String tooltip, Runnable action) {
		JButton b = new JButton(label);
		if (tooltip != null) {
			b.setToolTipText(tooltip);
		}
		b.addActionListener(e -> action.run());
		return b;
	}

	static JLabel hint(String text) {
		JLabel l = new JLabel(text);
		l.setForeground(new java.awt.Color(110, 110, 110));
		l.setFont(l.getFont().deriveFont(l.getFont().getSize2D() - 1f));
		return l;
	}
}
