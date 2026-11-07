package com.hm.schwab.oauth;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

public class ResponsePopup {

    /**
     * Shows the login URL and waits for the user to paste the URL Schwab redirected to.
     *
     * @return the pasted URL, or null if the dialog was closed without submitting
     */
    public static String getResponse(String url) {
        if (SwingUtilities.isEventDispatchThread()) {
            return showDialog(url);
        }
        AtomicReference<String> result = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> result.set(showDialog(url)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(cause);
        }
        return result.get();
    }

    private static String showDialog(String url) {
        // Create the frame
        JFrame frame = new JFrame("URL Popup Example");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setSize(800, 150);
        frame.setLayout(new BorderLayout());

        // Create the clickable URL
        JLabel urlLabel = new JLabel("<html><a href=''>" + url + "</a></html>");
        urlLabel.setCursor(new Cursor(Cursor.HAND_CURSOR));
        urlLabel.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
			public void mouseClicked(java.awt.event.MouseEvent evt) {
                try {
                    Desktop.getDesktop().browse(new URI(url));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });

        // Create the label
        JLabel label = new JLabel("Paste response URL here: ");

        // Create the text field
        JTextField textField = new JTextField(40);

        // Create the submit button
        JButton submitButton = new JButton("Submit");

        // Create a panel to hold the components
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.add(urlLabel);

        JPanel inputPanel = new JPanel();
        inputPanel.setLayout(new FlowLayout());
        inputPanel.add(label);
        inputPanel.add(textField);
        inputPanel.add(submitButton);

        panel.add(inputPanel);

        // Create a JOptionPane to block the execution
        JOptionPane optionPane = new JOptionPane(panel, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION, null, new Object[]{}, null);

        // Add action listener to the submit button
        submitButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String responseUrl = textField.getText();
                if (!responseUrl.isBlank()) {
                    optionPane.setValue(responseUrl);
                    frame.dispose();
                }
            }
        });

        try {
            // Create a dialog to display the JOptionPane
            JDialog dialog = optionPane.createDialog(frame, "URL Popup Example");
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dialog.setVisible(true);

            // Closing the dialog leaves null (or the uninitialized marker) instead of a URL
            Object value = optionPane.getValue();
            return value instanceof String responseUrl && value != JOptionPane.UNINITIALIZED_VALUE ? responseUrl : null;
        } finally {
            // The hidden owner frame would otherwise keep the AWT thread (and the JVM) alive
            frame.dispose();
        }
    }
}