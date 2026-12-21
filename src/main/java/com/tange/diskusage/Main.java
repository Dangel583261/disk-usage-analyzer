package com.tange.diskusage;

import com.formdev.flatlaf.FlatDarkLaf;
import com.tange.diskusage.ui.MainFrame;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Application entry point. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(new FlatDarkLaf());
        } catch (Exception e) {
            // Fall back to the cross-platform look and feel.
        }
        SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
