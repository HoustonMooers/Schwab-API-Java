package com.hm.schwab.gui;

import java.awt.Component;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.hm.schwab.clientinterface.SchwabAPIException;

/**
 * Turns exceptions from the API into readable one-line descriptions.
 */
final class Errors {
	private Errors() { }

	static Throwable unwrap(Throwable t) {
		while ((t instanceof ExecutionException || t instanceof CompletionException) && t.getCause() != null) {
			t = t.getCause();
		}
		return t;
	}

	static String describe(Throwable t) {
		t = unwrap(t);
		if (t instanceof SchwabAPIException api && api.getResponse() != null) {
			String body = api.getResponse().body();
			return "HTTP " + api.getResponse().statusCode() + ": " + abbreviate(body == null ? "" : body.strip(), 300);
		}
		//the library wraps Jackson failures as "Failed to parse X response"; the cause is the interesting part
		if (t.getCause() instanceof JsonProcessingException jpe) {
			return t.getMessage() + " -> " + abbreviate(jpe.getOriginalMessage(), 300);
		}
		String msg = t.getMessage();
		return t.getClass().getSimpleName() + (msg == null ? "" : ": " + abbreviate(msg, 300));
	}

	static String abbreviate(String s, int max) {
		if (s == null) {
			return "";
		}
		s = s.replaceAll("\\s+", " ");
		return s.length() <= max ? s : s.substring(0, max) + "...";
	}

	static void showDialog(Component parent, String title, Throwable t) {
		t = unwrap(t);
		StringBuilder sb = new StringBuilder(describe(t)).append("\n\n");
		for (Throwable cur = t; cur != null; cur = cur.getCause()) {
			sb.append(cur).append('\n');
			StackTraceElement[] st = cur.getStackTrace();
			for (int i = 0; i < Math.min(st.length, 12); i++) {
				sb.append("    at ").append(st[i]).append('\n');
			}
			if (cur.getCause() == cur) {
				break;
			}
		}
		JTextArea area = new JTextArea(sb.toString(), 18, 90);
		area.setEditable(false);
		area.setCaretPosition(0);
		JOptionPane.showMessageDialog(parent, new JScrollPane(area), title, JOptionPane.ERROR_MESSAGE);
	}
}
