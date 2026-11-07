package com.hm.schwab.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JPanel;

import com.hm.schwab.datastructs.schwab.Candle;

/**
 * Candlestick / line chart with volume, moving averages and a crosshair.
 * Mouse wheel zooms, drag pans, double-click resets the view.
 */
final class CandleChartPanel extends JPanel {
	enum Mode { CANDLES, LINE }

	private static final Color UP = new Color(38, 166, 91);
	private static final Color DOWN = new Color(214, 54, 56);
	private static final Color GRID = new Color(0, 0, 0, 22);
	private static final Color AXIS_TEXT = new Color(90, 90, 90);
	private static final Color SMA20 = new Color(33, 113, 181);
	private static final Color SMA50 = new Color(230, 140, 20);
	private static final Color PREV_CLOSE = new Color(120, 120, 120);
	private static final Color CROSSHAIR = new Color(0, 0, 0, 90);
	private static final int AXIS_W = 72;
	private static final int TOP = 26;
	private static final int BOTTOM = 22;
	private static final int LEFT = 8;
	private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("yyyy-MM-dd");
	private static final DateTimeFormatter MD_HM = DateTimeFormatter.ofPattern("MM-dd HH:mm");
	private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

	private List<Candle> candles = List.of();
	private double[] sma20 = new double[0];
	private double[] sma50 = new double[0];
	private String title = "";
	private double previousClose = Double.NaN;
	private boolean intraday;
	private Mode mode = Mode.CANDLES;
	private boolean showVolume = true;
	private boolean showSma = true;
	private boolean showPreviousClose = true;
	private int first;
	private int last = -1;
	private int hover = -1;
	private int hoverY = -1;
	private int dragStartX;
	private int dragFirst;
	private int dragLast;

	CandleChartPanel() {
		setPreferredSize(new Dimension(800, 420));
		setBackground(Color.WHITE);
		setOpaque(true);
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mouseMoved(MouseEvent e) {
				hover = indexAt(e.getX());
				hoverY = e.getY();
				repaint();
			}

			@Override
			public void mouseExited(MouseEvent e) {
				hover = -1;
				repaint();
			}

			@Override
			public void mousePressed(MouseEvent e) {
				dragStartX = e.getX();
				dragFirst = first;
				dragLast = last;
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (candles.isEmpty()) {
					return;
				}
				double slot = slotWidth();
				int shift = (int) Math.round((dragStartX - e.getX()) / slot);
				int span = dragLast - dragFirst;
				int nf = Math.max(0, Math.min(candles.size() - 1 - span, dragFirst + shift));
				first = nf;
				last = nf + span;
				hover = indexAt(e.getX());
				hoverY = e.getY();
				repaint();
			}

			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2) {
					resetView();
				}
			}

			@Override
			public void mouseWheelMoved(MouseWheelEvent e) {
				zoom(e.getWheelRotation() > 0 ? 1.2 : 1 / 1.2, e.getX());
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
		addMouseWheelListener(mouse);
		setToolTipText(null);
	}

	void setData(String title, List<Candle> data, double previousClose) {
		this.title = title == null ? "" : title;
		this.candles = data == null ? List.of() : new ArrayList<>(data);
		this.previousClose = previousClose;
		this.sma20 = sma(this.candles, 20);
		this.sma50 = sma(this.candles, 50);
		this.intraday = detectIntraday(this.candles);
		resetView();
	}

	void setMode(Mode mode) {
		this.mode = mode;
		repaint();
	}

	void setShowVolume(boolean v) {
		showVolume = v;
		repaint();
	}

	void setShowSma(boolean v) {
		showSma = v;
		repaint();
	}

	void setShowPreviousClose(boolean v) {
		showPreviousClose = v;
		repaint();
	}

	void resetView() {
		first = 0;
		last = candles.size() - 1;
		repaint();
	}

	private void zoom(double factor, int anchorX) {
		if (candles.size() < 2) {
			return;
		}
		int span = last - first + 1;
		int newSpan = (int) Math.round(span * factor);
		if (newSpan == span) {
			newSpan += factor > 1 ? 1 : -1;
		}
		newSpan = Math.max(5, Math.min(candles.size(), newSpan));
		int anchor = indexAt(anchorX);
		if (anchor < 0) {
			anchor = (first + last) / 2;
		}
		double frac = span <= 1 ? 0.5 : (anchor - first) / (double) (span - 1);
		int nf = (int) Math.round(anchor - frac * (newSpan - 1));
		nf = Math.max(0, Math.min(candles.size() - newSpan, nf));
		first = nf;
		last = nf + newSpan - 1;
		repaint();
	}

	private double slotWidth() {
		int plotW = getWidth() - LEFT - AXIS_W;
		return plotW / (double) Math.max(1, last - first + 1);
	}

	private int indexAt(int x) {
		if (candles.isEmpty() || x < LEFT || x > getWidth() - AXIS_W) {
			return -1;
		}
		int idx = first + (int) ((x - LEFT) / slotWidth());
		return idx >= first && idx <= last ? idx : -1;
	}

	private double xCenter(int idx) {
		return LEFT + (idx - first + 0.5) * slotWidth();
	}

	@Override
	protected void paintComponent(Graphics g0) {
		super.paintComponent(g0);
		Graphics2D g = (Graphics2D) g0.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(getFont().deriveFont(11f));
		FontMetrics fm = g.getFontMetrics();
		int w = getWidth();
		int h = getHeight();

		if (candles.isEmpty()) {
			g.setColor(AXIS_TEXT);
			String msg = "No data. Enter a symbol and press Load.";
			g.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2);
			g.dispose();
			return;
		}

		int plotRight = w - AXIS_W;
		int plotBottom = h - BOTTOM;
		int priceBottom = showVolume ? TOP + (int) ((plotBottom - TOP) * 0.78) : plotBottom;
		int volTop = priceBottom + 6;

		double lo = Double.MAX_VALUE;
		double hi = -Double.MAX_VALUE;
		long maxVol = 1;
		for (int i = first; i <= last; i++) {
			Candle c = candles.get(i);
			lo = Math.min(lo, mode == Mode.LINE ? c.close : c.low);
			hi = Math.max(hi, mode == Mode.LINE ? c.close : c.high);
			maxVol = Math.max(maxVol, c.volume);
			if (showSma) {
				if (!Double.isNaN(sma20[i])) { lo = Math.min(lo, sma20[i]); hi = Math.max(hi, sma20[i]); }
				if (!Double.isNaN(sma50[i])) { lo = Math.min(lo, sma50[i]); hi = Math.max(hi, sma50[i]); }
			}
		}
		if (showPreviousClose && previousClose > 0 && previousClose >= lo * 0.97 && previousClose <= hi * 1.03) {
			lo = Math.min(lo, previousClose);
			hi = Math.max(hi, previousClose);
		}
		if (hi <= lo) {
			hi = lo + Math.max(0.01, Math.abs(lo) * 0.01);
		}
		double pad = (hi - lo) * 0.05;
		final double yLo = lo - pad;
		final double yHi = hi + pad;
		final int pTop = TOP;
		final int pBottom = priceBottom;
		java.util.function.DoubleUnaryOperator y = v -> pBottom - (v - yLo) / (yHi - yLo) * (pBottom - pTop);

		//price grid and axis
		double step = niceStep((yHi - yLo) / 6);
		g.setStroke(new BasicStroke(1f));
		for (double v = Math.ceil(yLo / step) * step; v <= yHi; v += step) {
			int yy = (int) y.applyAsDouble(v);
			g.setColor(GRID);
			g.drawLine(LEFT, yy, plotRight, yy);
			g.setColor(AXIS_TEXT);
			g.drawString(Formats.price(v), plotRight + 6, yy + fm.getAscent() / 2 - 1);
		}

		//time axis
		double slot = slotWidth();
		int labelEvery = Math.max(1, (int) Math.ceil(90 / slot));
		g.setColor(AXIS_TEXT);
		for (int i = first; i <= last; i += labelEvery) {
			int xx = (int) xCenter(i);
			g.setColor(GRID);
			g.drawLine(xx, TOP, xx, plotBottom);
			g.setColor(AXIS_TEXT);
			String label = axisLabel(candles.get(i));
			int lx = Math.max(LEFT, Math.min(plotRight - fm.stringWidth(label), xx - fm.stringWidth(label) / 2));
			g.drawString(label, lx, h - 6);
		}

		//previous close
		if (showPreviousClose && previousClose > 0 && previousClose > yLo && previousClose < yHi) {
			int yy = (int) y.applyAsDouble(previousClose);
			Stroke old = g.getStroke();
			g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] { 5f, 4f }, 0f));
			g.setColor(PREV_CLOSE);
			g.drawLine(LEFT, yy, plotRight, yy);
			g.setStroke(old);
			g.drawString("prev close " + Formats.price(previousClose), LEFT + 4, yy - 3);
		}

		//volume
		if (showVolume) {
			int volH = plotBottom - volTop;
			for (int i = first; i <= last; i++) {
				Candle c = candles.get(i);
				int bh = (int) Math.round(c.volume / (double) maxVol * volH);
				int bw = Math.max(1, (int) (slot * 0.7));
				g.setColor(c.close >= c.open ? new Color(38, 166, 91, 110) : new Color(214, 54, 56, 110));
				g.fillRect((int) (xCenter(i) - bw / 2.0), plotBottom - bh, bw, bh);
			}
			g.setColor(AXIS_TEXT);
			g.drawString("Vol " + Formats.compact(maxVol), plotRight + 6, volTop + fm.getAscent());
			g.setColor(GRID);
			g.drawLine(LEFT, volTop - 3, plotRight, volTop - 3);
		}

		//price series
		g.clipRect(LEFT, TOP, plotRight - LEFT, priceBottom - TOP + 1);
		if (mode == Mode.LINE) {
			Path2D path = new Path2D.Double();
			for (int i = first; i <= last; i++) {
				double xx = xCenter(i);
				double yy = y.applyAsDouble(candles.get(i).close);
				if (i == first) path.moveTo(xx, yy); else path.lineTo(xx, yy);
			}
			g.setColor(SMA20.darker());
			g.setStroke(new BasicStroke(1.6f));
			g.draw(path);
		} else {
			double bodyW = Math.max(1, slot * 0.7);
			for (int i = first; i <= last; i++) {
				Candle c = candles.get(i);
				double xx = xCenter(i);
				g.setColor(c.close >= c.open ? UP : DOWN);
				g.setStroke(new BasicStroke(1f));
				g.drawLine((int) xx, (int) y.applyAsDouble(c.high), (int) xx, (int) y.applyAsDouble(c.low));
				double top = y.applyAsDouble(Math.max(c.open, c.close));
				double bot = y.applyAsDouble(Math.min(c.open, c.close));
				int bh = Math.max(1, (int) Math.round(bot - top));
				g.fillRect((int) Math.round(xx - bodyW / 2), (int) Math.round(top), (int) Math.max(1, Math.round(bodyW)), bh);
			}
		}
		if (showSma) {
			drawSeries(g, sma20, y, SMA20);
			drawSeries(g, sma50, y, SMA50);
		}
		g.setClip(null);

		//title and legend
		g.setFont(getFont().deriveFont(Font.BOLD, 12f));
		g.setColor(Color.DARK_GRAY);
		g.drawString(title, LEFT + 2, 16);
		int lx = LEFT + 12 + g.getFontMetrics().stringWidth(title);
		g.setFont(getFont().deriveFont(11f));
		if (showSma) {
			g.setColor(SMA20);
			g.drawString("SMA 20", lx, 16);
			g.setColor(SMA50);
			g.drawString("SMA 50", lx + 52, 16);
		}

		//crosshair
		if (hover >= first && hover <= last) {
			Candle c = candles.get(hover);
			int xx = (int) xCenter(hover);
			g.setColor(CROSSHAIR);
			g.drawLine(xx, TOP, xx, plotBottom);
			if (hoverY >= TOP && hoverY <= priceBottom) {
				g.drawLine(LEFT, hoverY, plotRight, hoverY);
				double price = yLo + (pBottom - hoverY) / (double) (pBottom - pTop) * (yHi - yLo);
				String p = Formats.price(price);
				g.setColor(new Color(50, 50, 50));
				g.fillRect(plotRight + 2, hoverY - 8, AXIS_W - 4, 16);
				g.setColor(Color.WHITE);
				g.drawString(p, plotRight + 6, hoverY + 4);
			}
			String info = Formats.epochDateTime(c.datetime) + "   O " + Formats.price(c.open) + "  H " + Formats.price(c.high)
					+ "  L " + Formats.price(c.low) + "  C " + Formats.price(c.close) + "  V " + Formats.integer(c.volume);
			if (hover > 0) {
				double prev = candles.get(hover - 1).close;
				info += "   " + Formats.percent((c.close - prev) / prev * 100);
			}
			int iw = fm.stringWidth(info) + 12;
			int ix = Math.max(LEFT, plotRight - iw - 4);
			g.setColor(new Color(255, 255, 255, 225));
			g.fillRoundRect(ix, TOP + 2, iw, 18, 6, 6);
			g.setColor(Color.DARK_GRAY);
			g.drawRoundRect(ix, TOP + 2, iw, 18, 6, 6);
			g.drawString(info, ix + 6, TOP + 15);
		}
		g.dispose();
	}

	private void drawSeries(Graphics2D g, double[] series, java.util.function.DoubleUnaryOperator y, Color color) {
		Path2D path = new Path2D.Double();
		boolean started = false;
		for (int i = first; i <= last; i++) {
			if (Double.isNaN(series[i])) {
				continue;
			}
			double xx = xCenter(i);
			double yy = y.applyAsDouble(series[i]);
			if (!started) {
				path.moveTo(xx, yy);
				started = true;
			} else {
				path.lineTo(xx, yy);
			}
		}
		g.setColor(color);
		g.setStroke(new BasicStroke(1.3f));
		g.draw(path);
	}

	private String axisLabel(Candle c) {
		ZonedDateTime t = Instant.ofEpochMilli(c.datetime).atZone(Formats.MARKET_ZONE);
		if (!intraday) {
			return D.format(t);
		}
		boolean sameDay = Instant.ofEpochMilli(candles.get(first).datetime).atZone(Formats.MARKET_ZONE).toLocalDate()
				.equals(Instant.ofEpochMilli(candles.get(last).datetime).atZone(Formats.MARKET_ZONE).toLocalDate());
		return sameDay ? HM.format(t) : MD_HM.format(t);
	}

	private static boolean detectIntraday(List<Candle> list) {
		if (list.size() < 2) {
			return false;
		}
		long minGap = Long.MAX_VALUE;
		for (int i = 1; i < Math.min(list.size(), 50); i++) {
			minGap = Math.min(minGap, list.get(i).datetime - list.get(i - 1).datetime);
		}
		return minGap < 20L * 60 * 60 * 1000;
	}

	private static double[] sma(List<Candle> list, int n) {
		double[] out = new double[list.size()];
		double sum = 0;
		for (int i = 0; i < list.size(); i++) {
			sum += list.get(i).close;
			if (i >= n) {
				sum -= list.get(i - n).close;
			}
			out[i] = i >= n - 1 ? sum / n : Double.NaN;
		}
		return out;
	}

	private static double niceStep(double raw) {
		if (raw <= 0 || Double.isNaN(raw)) {
			return 1;
		}
		double exp = Math.pow(10, Math.floor(Math.log10(raw)));
		double f = raw / exp;
		double nice = f < 1.5 ? 1 : f < 3 ? 2 : f < 7 ? 5 : 10;
		return nice * exp;
	}
}
